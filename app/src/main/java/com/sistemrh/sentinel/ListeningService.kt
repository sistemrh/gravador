package com.sistemrh.sentinel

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
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.content.Intent as SpeechIntent
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.sqrt

class ListeningService : Service() {

    private var audioRecord: AudioRecord? = null
    private var captureThread: Thread? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var running = false

    @Volatile
    private var capturing = false

    @Volatile
    private var analyzing = false

    private var screamMs = 0L
    private var peakRms = 0
    private var lastTrigger = 0L

    override fun onCreate() {
        super.onCreate()
        createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (running) return START_STICKY
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO)
            != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()
        acquireWakeLock()
        running = true
        isRunning = true
        EventLog.add("Sentinel de olho no ambiente (limiar ${loadThreshold(this)})")
        startCapture()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        isRunning = false
        capturing = false
        mainHandler.removeCallbacksAndMessages(null)
        val capture = captureThread
        if (capture != null && capture !== Thread.currentThread()) capture.join(2000)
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
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield)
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
                ALERT_CHANNEL_ID,
                getString(R.string.alert_channel),
                NotificationManager.IMPORTANCE_HIGH
            )
        )
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sentinel:escuta").apply {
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
        if (!running || capturing || analyzing) return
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
        val screamThreshold = maxOf(loadThreshold(this) * 3, 1200)
        if (rms >= screamThreshold) {
            screamMs += chunkMs
            peakRms = maxOf(peakRms, rms)
        } else if (rms < screamThreshold / 2) {
            screamMs = 0L
        }

        val cooledDown = System.currentTimeMillis() - lastTrigger >= TRIGGER_COOLDOWN_MS
        if (!analyzing && cooledDown && screamMs >= SCREAM_MS) {
            onScreamDetected()
        }
    }

    private fun onScreamDetected() {
        lastTrigger = System.currentTimeMillis()
        capturing = false
        analyzing = true
        val screamScore = if (peakRms >= 3000) 50 else 35
        EventLog.add("Grito detectado (RMS $peakRms) — analisando palavras")
        peakRms = 0
        screamMs = 0L
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            listenForKeywords(screamScore)
        } else {
            mainHandler.post {
                analyzing = false
                ThreatAnalyzer.escalate(this, screamScore, "grito alto")
                if (running) startCapture()
            }
        }
    }

    private fun listenForKeywords(screamScore: Int) {
        mainHandler.post {
            val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onResults(results: Bundle?) {
                    recognizer.destroy()
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    val keywordScore = ThreatAnalyzer.scoreFromText(text)
                    analyzing = false
                    val score = screamScore + keywordScore
                    val reason = buildString {
                        append("grito")
                        if (!text.isNullOrBlank()) append(" + \"${text.take(60)}\"")
                    }
                    ThreatAnalyzer.escalate(this@ListeningService, score, reason)
                    if (running) startCapture()
                }

                override fun onError(error: Int) {
                    recognizer.destroy()
                    analyzing = false
                    ThreatAnalyzer.escalate(this@ListeningService, screamScore, "grito alto")
                    if (running) startCapture()
                }
            })
            val intent = SpeechIntent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            try {
                recognizer.startListening(intent)
                EventLog.add("Escuta focada em ameaças por 8 s")
            } catch (_: Exception) {
                recognizer.destroy()
                analyzing = false
                ThreatAnalyzer.escalate(this@ListeningService, screamScore, "grito alto")
                if (running) startCapture()
            }
            mainHandler.postDelayed({
                if (analyzing) {
                    runCatching { recognizer.stopListening() }
                }
            }, KEYWORD_WINDOW_MS)
        }
    }

    companion object {
        private const val CHANNEL_ID = "sentinel_escuta"
        private const val ALERT_CHANNEL_ID = "sentinel_alerta"
        private const val NOTIFICATION_ID = 1
        private const val SAMPLE_RATE = 16000
        private const val CHUNK_SIZE = 2048
        private const val SCREAM_MS = 600L
        private const val KEYWORD_WINDOW_MS = 8000L
        private const val POLL_MS = 2000L
        private const val TRIGGER_COOLDOWN_MS = 20000L
        const val MIN_THRESHOLD = 100
        const val MAX_THRESHOLD = 10000
        private const val DEFAULT_THRESHOLD = 800
        private const val PREFS = "sentinel_prefs"
        private const val PREF_THRESHOLD = "threshold"

        @Volatile
        var isRunning = false

        const val ACTION_STOP = "com.sistemrh.sentinel.STOP_LISTENING"

        val levelFlow = MutableStateFlow(0)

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

        fun loadThreshold(context: Context): Int =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(PREF_THRESHOLD, DEFAULT_THRESHOLD)
                .coerceIn(MIN_THRESHOLD, MAX_THRESHOLD)

        fun saveThreshold(context: Context, value: Int) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt(PREF_THRESHOLD, value.coerceIn(MIN_THRESHOLD, MAX_THRESHOLD)).apply()
        }
    }
}
