package com.sistemrh.gravador

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var btnToggle: Button
    private lateinit var btnOverlay: Button
    private lateinit var btnFsi: Button
    private lateinit var btnTest: Button
    private lateinit var btnForce: Button
    private lateinit var tvStatus: TextView
    private lateinit var tvLevel: TextView
    private lateinit var tvThreshold: TextView
    private lateinit var tvMode: TextView
    private lateinit var tvRecordings: TextView
    private lateinit var tvLog: TextView
    private lateinit var seekThreshold: SeekBar

    private val uiTick = object : Runnable {
        override fun run() {
            updateUi()
            tvLevel.postDelayed(this, 250)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        btnToggle = findViewById(R.id.btnToggle)
        btnOverlay = findViewById(R.id.btnOverlay)
        btnFsi = findViewById(R.id.btnFsi)
        btnTest = findViewById(R.id.btnTest)
        btnForce = findViewById(R.id.btnForce)
        tvStatus = findViewById(R.id.tvStatus)
        tvLevel = findViewById(R.id.tvLevel)
        tvThreshold = findViewById(R.id.tvThreshold)
        tvMode = findViewById(R.id.tvMode)
        tvRecordings = findViewById(R.id.tvRecordings)
        tvLog = findViewById(R.id.tvLog)
        seekThreshold = findViewById(R.id.seekThreshold)

        seekThreshold.max = RecordingService.MAX_THRESHOLD - RecordingService.MIN_THRESHOLD
        seekThreshold.progress = RecordingService.loadThreshold(this) - RecordingService.MIN_THRESHOLD

        seekThreshold.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                val value = RecordingService.MIN_THRESHOLD + progress
                RecordingService.saveThreshold(this@MainActivity, value)
                RecordingService.thresholdFlow.value = value
                tvThreshold.text = getString(R.string.threshold_label, value)
            }

            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })

        tvThreshold.text = getString(
            R.string.threshold_label,
            RecordingService.loadThreshold(this)
        )

        btnToggle.setOnClickListener { toggleService() }
        btnOverlay.setOnClickListener {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }
        btnFsi.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT))
        }
        btnTest.setOnClickListener { testNativeRecorder() }
        btnForce.setOnClickListener {
            val intent = Intent(this, RecordingService::class.java)
                .setAction(RecordingService.ACTION_FORCE_TRIGGER)
            startService(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        if (!hasMicPermission()) {
            val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            ActivityCompat.requestPermissions(this, perms.toTypedArray(), 1)
        }
        tvLevel.post(uiTick)
        updateUi()
    }

    override fun onPause() {
        super.onPause()
        tvLevel.removeCallbacks(uiTick)
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun toggleService() {
        if (!hasMicPermission()) {
            Toast.makeText(this, R.string.permission_needed, Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(this, RecordingService::class.java)
        if (RecordingService.isRunning) {
            stopService(intent)
        } else {
            ContextCompat.startForegroundService(this, intent)
        }
    }

    private fun testNativeRecorder() {
        if (RecordingService.isRunning) {
            val pause = Intent(this, RecordingService::class.java)
                .setAction(RecordingService.ACTION_PAUSE_FOR_EXTERNAL)
            startService(pause)
        }
        try {
            startActivity(
                Intent(MediaStore.Audio.Media.RECORD_SOUND_ACTION)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            Toast.makeText(this, R.string.no_recorder_app, Toast.LENGTH_LONG).show()
        }
    }

    private fun canUseFsi(): Boolean =
        if (Build.VERSION.SDK_INT >= 34) {
            getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
        } else {
            true
        }

    private fun updateUi() {
        val running = RecordingService.isRunning
        btnToggle.setText(if (running) R.string.stop_service else R.string.start_service)
        tvStatus.text = getString(
            if (running) R.string.status_running else R.string.status_stopped
        )
        tvLevel.text = getString(
            R.string.level_label,
            if (running) RecordingService.levelFlow.value else 0
        )
        tvRecordings.text = RecordingService.recordingsSummary(this)
        tvLog.text = RecordingService.logFlow.value.joinToString("\n")
        btnForce.isEnabled = running && !RecordingService.externalActive && !RecordingService.recording

        val canOverlay = Settings.canDrawOverlays(this)
        val canFsi = canUseFsi()
        btnOverlay.setText(if (canOverlay) R.string.overlay_ok else R.string.overlay_grant)
        btnOverlay.isEnabled = !canOverlay

        if (Build.VERSION.SDK_INT >= 34) {
            btnFsi.visibility = View.VISIBLE
            btnFsi.setText(if (canFsi) R.string.fsi_ok else R.string.fsi_grant)
            btnFsi.isEnabled = !canFsi
        } else {
            btnFsi.visibility = View.GONE
        }

        tvMode.setText(
            if (canOverlay || canFsi) R.string.mode_external else R.string.mode_internal
        )
    }
}
