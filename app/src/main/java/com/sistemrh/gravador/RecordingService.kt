package com.sistemrh.gravador

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import kotlin.math.sqrt

class RecordingService : Service() {

    private var audioRecord: AudioRecord? = null
    private var captureThread: Thread? = null
    private var resumeThread: Thread? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var running = false

    @Volatile
    private var capturing = false

    @Volatile
    private var externalActive = false

    private var pendingAction: Runnable? = null
    private var soundMs = 0L
    private var lastTrigger = 0L

    private val threshold: Int
        get() = thresholdFlow.value

    override fun onCreate() {
        super.onCreate()
        thresholdFlow.value = loadThreshold(this)
        createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE_FOR_EXTERNAL) {
            if (running && !externalActive) {
                externalActive = true
                capturing = false
                pendingAction = Runnable { scheduleExternalResume() }
            }
            return START_STICKY
        }
        if (intent?.action == ACTION_FORCE_TRIGGER) {
            if (running && !externalActive) {
                lastTrigger = 0L
                triggerRecording()
            }
            return START_STICKY
        }
        if (running) return START_STICKY
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()
        acquireWakeLock()
        running = true
        isRunning = true
        logEvent("Escuta iniciada (limiar $threshold)")
        startCapture()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        isRunning = false
        externalActive = false
        capturing = false
        mainHandler.removeCallbacksAndMessages(null)
        val capture = captureThread
        if (capture != null && capture !== Thread.currentThread()) capture.join(2000)
        val resume = resumeThread
        if (resume != null && resume !== Thread.currentThread()) resume.join(2000)
        audioRecord = null
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null

    private fun startInForeground() {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            if (Build.VERSION.SDK_INT >= 30) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                0
            }
        )
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(openApp)
            .setOngoing(true)
            .build()
    }

    private fun createChannels() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel),
                NotificationManager.IMPORTANCE_LOW
            )
        )
        manager.createNotificationChannel(
            NotificationChannel(
                FSI_CHANNEL_ID,
                getString(R.string.fsi_channel),
                NotificationManager.IMPORTANCE_HIGH
            )
        )
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gravador:escuta").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun createAudioRecord(): AudioRecord? {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val record = AudioRecord(
            android.media.MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer, CHUNK_SIZE * 4)
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return null
        }
        return record
    }

    private fun startCapture() {
        if (!running || capturing) return
        val record = createAudioRecord()
        if (record == null) {
            mainHandler.postDelayed({ if (running) startCapture() }, POLL_MS)
            return
        }
        capturing = true
        captureThread = Thread { runCaptureLoop(record) }.also { it.start() }
    }

    private fun runCaptureLoop(record: AudioRecord) {
        try {
            record.startRecording()
            audioRecord = record
            val buffer = ShortArray(CHUNK_SIZE)
            while (running && capturing) {
                val read = record.read(buffer, 0, CHUNK_SIZE)
                if (read > 0) processChunk(buffer, read)
            }
        } finally {
            try {
                record.stop()
            } catch (_: Exception) {
            }
            record.release()
            if (audioRecord === record) audioRecord = null
        }
        pendingAction?.let { pendingAction = null; it.run() }
    }

    private fun processChunk(buffer: ShortArray, read: Int) {
        var sum = 0.0
        for (i in 0 until read) {
            val s = buffer[i].toDouble()
            sum += s * s
        }
        val rms = sqrt(sum / read).toInt()
        levelFlow.value = rms

        val chunkMs = (read * 1000L) / SAMPLE_RATE
        if (rms >= threshold) {
            soundMs += chunkMs
        } else {
            soundMs = 0L
        }

        val cooledDown = System.currentTimeMillis() - lastTrigger >= TRIGGER_COOLDOWN_MS
        if (!externalActive && cooledDown && soundMs >= SOUND_START_MS) {
            triggerRecording()
        }
    }

    private fun triggerRecording() {
        soundMs = 0L
        lastTrigger = System.currentTimeMillis()
        logEvent("Voz detectada (RMS ${levelFlow.value} ≥ $threshold) — acionando")
        capturing = false
        pendingAction = Runnable { startRecording() }
    }

    private fun startRecording() {
        if (!running) return
        if (tryLaunchNativeRecorder()) {
            externalActive = true
            scheduleExternalResume()
        } else {
            postManualOpenNotification()
        }
    }

    private fun canUseFullScreenIntent(): Boolean =
        if (Build.VERSION.SDK_INT >= 34) {
            getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
        } else {
            true
        }

    private fun tryLaunchNativeRecorder(): Boolean {
        if (Settings.canDrawOverlays(this)) {
            if (launchSystemRecorderDirectly()) {
                logEvent("Gravador nativo aberto (sobreposição)")
                return true
            }
            logEvent("Nenhum app de gravação encontrado no aparelho")
            return false
        }
        if (canUseFullScreenIntent()) {
            if (launchSystemRecorderViaFullScreenIntent()) {
                logEvent("Notificação em tela cheia enviada")
                return true
            }
            return false
        }
        logEvent("Sem sobreposição nem tela cheia — toque na notificação")
        return false
    }

    private fun launchSystemRecorderDirectly(): Boolean {
        val intent = findRecorderIntent(packageManager) ?: return false
        return try {
            startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun launchSystemRecorderViaFullScreenIntent(): Boolean {
        val trampoline = PendingIntent.getActivity(
            this,
            RECORDER_REQUEST_CODE,
            Intent(this, RecorderLaunchActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, FSI_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.fsi_title))
            .setContentText(getString(R.string.fsi_text))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(trampoline, true)
            .setContentIntent(trampoline)
            .setAutoCancel(true)
            .build()
        return try {
            NotificationManagerCompat.from(this).notify(FSI_NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private fun postManualOpenNotification() {
        val openRecorder = PendingIntent.getActivity(
            this,
            RECORDER_REQUEST_CODE + 1,
            Intent(this, RecorderLaunchActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, FSI_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.fsi_title))
            .setContentText(getString(R.string.manual_open_text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openRecorder)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(this).notify(MANUAL_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    private fun scheduleExternalResume() {
        resumeThread = Thread {
            try {
                Thread.sleep(EXTERNAL_RESUME_MIN_MS)
            } catch (_: InterruptedException) {
                return@Thread
            }
            var waited = EXTERNAL_RESUME_MIN_MS
            while (running && externalActive && waited < EXTERNAL_RESUME_MAX_MS) {
                val record = createAudioRecord()
                if (record != null) {
                    externalActive = false
                    capturing = true
                    runCaptureLoop(record)
                    return@Thread
                }
                try {
                    Thread.sleep(POLL_MS)
                } catch (_: InterruptedException) {
                    return@Thread
                }
                waited += POLL_MS
            }
            externalActive = false
            if (running) startCapture()
        }.also { it.start() }
    }

    companion object {
        private const val CHANNEL_ID = "gravador_escuta"
        private const val FSI_CHANNEL_ID = "gravador_acionamento"
        private const val NOTIFICATION_ID = 1
        private const val FSI_NOTIFICATION_ID = 2
        private const val MANUAL_NOTIFICATION_ID = 3
        private const val RECORDER_REQUEST_CODE = 10
        private const val SAMPLE_RATE = 16000
        private const val CHUNK_SIZE = 2048
        private const val SOUND_START_MS = 400L
        private const val POLL_MS = 2000L
        private const val EXTERNAL_RESUME_MIN_MS = 10000L
        private const val EXTERNAL_RESUME_MAX_MS = 300000L
        private const val TRIGGER_COOLDOWN_MS = 15000L
        const val MIN_THRESHOLD = 100
        const val MAX_THRESHOLD = 10000
        private const val DEFAULT_THRESHOLD = 800
        private const val PREFS = "gravador_prefs"
        private const val PREF_THRESHOLD = "threshold"

        @Volatile
        var isRunning = false

        @Volatile
        var externalActive = false

        const val ACTION_PAUSE_FOR_EXTERNAL = "com.sistemrh.gravador.PAUSE_FOR_EXTERNAL"
        const val ACTION_FORCE_TRIGGER = "com.sistemrh.gravador.FORCE_TRIGGER"

        val levelFlow = MutableStateFlow(0)
        val thresholdFlow = MutableStateFlow(DEFAULT_THRESHOLD)
        val logFlow = MutableStateFlow<List<String>>(emptyList())

        private val logLines = ArrayDeque<String>()
        private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

        private val RECORDER_PACKAGES = listOf(
            "com.google.android.apps.recorder",
            "com.sec.android.app.voicenote",
            "com.android.soundrecorder",
            "com.coloros.soundrecorder",
            "com.oppo.soundrecorder",
            "com.oneplus.soundrecorder",
            "com.miui.voicerecorder",
            "com.danielkim.soundrecorder",
            "com.andrwq.recorder"
        )

        fun findRecorderIntent(pm: android.content.pm.PackageManager): Intent? {
            val soundAction = Intent(android.provider.MediaStore.Audio.Media.RECORD_SOUND_ACTION)
            pm.queryIntentActivities(soundAction, 0).firstOrNull()?.let {
                return soundAction.setPackage(it.activityInfo.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            for (pkg in RECORDER_PACKAGES) {
                pm.getLaunchIntentForPackage(pkg)?.let {
                    return it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            return null
        }

        private fun logEvent(msg: String) {
            synchronized(logLines) {
                logLines.addFirst("${timeFmt.format(Date())}  $msg")
                while (logLines.size > 12) logLines.removeLast()
                logFlow.value = logLines.toList()
            }
        }

        fun loadThreshold(context: Context): Int =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(PREF_THRESHOLD, DEFAULT_THRESHOLD)
                .coerceIn(MIN_THRESHOLD, MAX_THRESHOLD)

        fun saveThreshold(context: Context, value: Int) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putInt(PREF_THRESHOLD, value.coerceIn(MIN_THRESHOLD, MAX_THRESHOLD))
                .apply()
            thresholdFlow.value = value.coerceIn(MIN_THRESHOLD, MAX_THRESHOLD)
        }
    }
}
