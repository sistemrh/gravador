package com.sistemrh.gravador

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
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
    private lateinit var tvStatus: TextView
    private lateinit var tvLevel: TextView
    private lateinit var tvThreshold: TextView
    private lateinit var tvMode: TextView
    private lateinit var tvRecordings: TextView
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
        tvStatus = findViewById(R.id.tvStatus)
        tvLevel = findViewById(R.id.tvLevel)
        tvThreshold = findViewById(R.id.tvThreshold)
        tvMode = findViewById(R.id.tvMode)
        tvRecordings = findViewById(R.id.tvRecordings)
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

        val canOverlay = Settings.canDrawOverlays(this)
        btnOverlay.setText(if (canOverlay) R.string.overlay_ok else R.string.overlay_grant)
        btnOverlay.isEnabled = !canOverlay
        tvMode.setText(
            if (canOverlay) R.string.mode_external else R.string.mode_internal
        )
    }
}
