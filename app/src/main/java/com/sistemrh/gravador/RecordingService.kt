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
import android.media.MediaRecorder
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sqrt

class RecordingService : Service() {

    private var audioRecord: AudioRecord? = null
    private var recorder: MediaRecorder? = null
    private var listenerThread: Thread? = null
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var running = false

    @Volatile
    private var recording = false

    private var currentFile: File? = null
    private var soundMs = 0L
    private var silenceMs = 0L

    private val threshold: Int
        get() = thresholdFlow.value

    override fun onCreate() {
        super.onCreate()
        thresholdFlow.value = loadThreshold(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running) return START_STICKY
        startInForeground()
        acquireWakeLock()
        running = true
        isRunning = true
        startListening()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        isRunning = false
        stopRecorder()
        listenerThread?.join(1000)
        audioRecord?.run {
            try {
                stop()
            } catch (_: Exception) {
            }
            release()
        }
        audioRecord = null
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null

    private fun startInForeground() {
        val notification = buildNotification()
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= 30) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                0
            }
        )
    }

    private fun buildNotification(): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel),
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gravador:escuta").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun startListening() {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferSize = maxOf(minBuffer, CHUNK_SIZE * 4)
        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            stopSelf()
            return
        }
        audioRecord = record
        record.startRecording()

        listenerThread = Thread({
            val buffer = ShortArray(CHUNK_SIZE)
            while (running) {
                val read = record.read(buffer, 0, CHUNK_SIZE)
                if (read <= 0) continue
                processChunk(buffer, read)
            }
        }, "EscutaRMS")
        listenerThread?.start()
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
            silenceMs = 0L
        } else {
            soundMs = 0L
            if (recording) silenceMs += chunkMs
        }

        if (!recording && soundMs >= SOUND_START_MS) {
            startRecorder()
        } else if (recording && silenceMs >= SILENCE_STOP_MS) {
            stopRecorder()
        }
    }

    private fun startRecorder() {
        val dir = File(filesDir, "recordings").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(dir, "gravacao_$stamp.m4a")
        try {
            val mr = if (Build.VERSION.SDK_INT >= 31) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioSamplingRate(44100)
            mr.setAudioEncodingBitRate(128000)
            mr.setAudioChannels(1)
            mr.setOutputFile(file.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            currentFile = file
            recording = true
            silenceMs = 0L
        } catch (e: Exception) {
            recorder?.release()
            recorder = null
            currentFile = null
            file.delete()
        }
    }

    private fun stopRecorder() {
        val mr = recorder ?: return
        try {
            mr.stop()
        } catch (_: Exception) {
            currentFile?.delete()
        } finally {
            mr.release()
            recorder = null
            recording = false
            currentFile = null
            silenceMs = 0L
            soundMs = 0L
        }
    }

    companion object {
        private const val CHANNEL_ID = "gravador_escuta"
        private const val NOTIFICATION_ID = 1
        private const val SAMPLE_RATE = 16000
        private const val CHUNK_SIZE = 2048
        private const val SOUND_START_MS = 400L
        private const val SILENCE_STOP_MS = 6000L
        const val MIN_THRESHOLD = 100
        const val MAX_THRESHOLD = 10000
        private const val DEFAULT_THRESHOLD = 800
        private const val PREFS = "gravador_prefs"
        private const val PREF_THRESHOLD = "threshold"

        @Volatile
        var isRunning = false
            private set

        val levelFlow = MutableStateFlow(0)
        val thresholdFlow = MutableStateFlow(DEFAULT_THRESHOLD)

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

        fun recordingsSummary(context: Context): String {
            val dir = File(context.filesDir, "recordings")
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".m4a") } ?: emptyArray()
            val totalMb = files.sumOf { it.length() } / (1024.0 * 1024.0)
            return "Gravações: ${files.size} arquivo(s), %.1f MB em files/recordings".format(totalMb)
        }
    }
}
