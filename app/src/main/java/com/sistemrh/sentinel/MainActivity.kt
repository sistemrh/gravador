package com.sistemrh.sentinel

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var listenButton: Button
    private lateinit var logView: TextView
    private lateinit var emergencyNumberInput: EditText
    private lateinit var contactsInput: EditText
    private lateinit var thresholdLabel: TextView

    private val neededPermissions by lazy {
        buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.SEND_SMS)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        listenButton = findViewById(R.id.button_listen)
        logView = findViewById(R.id.log_view)
        emergencyNumberInput = findViewById(R.id.input_emergency_number)
        contactsInput = findViewById(R.id.input_contacts)
        thresholdLabel = findViewById(R.id.label_threshold)
        val thresholdSeek = findViewById<SeekBar>(R.id.seek_threshold)

        emergencyNumberInput.setText(EmergencyManager.loadEmergencyNumber(this))
        contactsInput.setText(EmergencyManager.loadContacts(this))
        thresholdSeek.max = ListeningService.MAX_THRESHOLD - ListeningService.MIN_THRESHOLD
        thresholdSeek.progress =
            ListeningService.loadThreshold(this) - ListeningService.MIN_THRESHOLD
        updateThresholdLabel(ListeningService.loadThreshold(this))

        emergencyNumberInput.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) EmergencyManager.saveEmergencyNumber(
                this, emergencyNumberInput.text.toString()
            )
        }
        contactsInput.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) EmergencyManager.saveContacts(this, contactsInput.text.toString())
        }
        thresholdSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                updateThresholdLabel(progress + ListeningService.MIN_THRESHOLD)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                val value = (seekBar?.progress ?: 0) + ListeningService.MIN_THRESHOLD
                ListeningService.saveThreshold(this@MainActivity, value)
            }
        })

        listenButton.setOnClickListener {
            if (ListeningService.isRunning) {
                stopService(Intent(this, ListeningService::class.java))
                updateListenButton()
            } else if (hasCorePermissions()) {
                startListening()
            } else {
                requestPermissions()
            }
        }

        findViewById<Button>(R.id.button_panic).setOnClickListener {
            if (!hasCorePermissions()) {
                Toast.makeText(this, R.string.toast_missing_permissions, Toast.LENGTH_LONG).show()
                requestPermissions()
            } else {
                EmergencyManager.onPanic(this, getString(R.string.reason_panic))
            }
        }

        findViewById<Button>(R.id.button_guidance).setOnClickListener {
            startActivity(GuidanceActivity.intent(this))
        }

        findViewById<Button>(R.id.button_test_recorder).setOnClickListener {
            val intent = ListeningService.findRecorderIntent(packageManager)
            if (intent == null) {
                Toast.makeText(this, R.string.toast_no_recorder, Toast.LENGTH_LONG).show()
            } else {
                runCatching { startActivity(intent) }
            }
        }

        val trackingButton = findViewById<Button>(R.id.button_tracking)
        trackingButton.setOnClickListener {
            if (TrackingService.isRunning) {
                TrackingService.stop(this)
                trackingButton.setText(R.string.start_tracking)
            } else if (hasCorePermissions()) {
                TrackingService.start(this)
                trackingButton.setText(R.string.stop_tracking)
            } else {
                requestPermissions()
            }
        }

        lifecycleScope.launch {
            EventLog.flow.collectLatest { lines ->
                logView.text = lines.joinToString("\n")
            }
        }
        updateListenButton()
    }

    override fun onResume() {
        super.onResume()
        updateListenButton()
        findViewById<Button>(R.id.button_tracking).setText(
            if (TrackingService.isRunning) R.string.stop_tracking else R.string.start_tracking
        )
    }

    private fun startListening() {
        ContextCompat.startForegroundService(this, Intent(this, ListeningService::class.java))
        updateListenButton()
    }

    private fun updateListenButton() {
        listenButton.setText(
            if (ListeningService.isRunning) R.string.stop_listening else R.string.start_listening
        )
    }

    private fun updateThresholdLabel(value: Int) {
        thresholdLabel.text = getString(R.string.threshold_label, value)
    }

    private fun hasCorePermissions(): Boolean = neededPermissions.all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestPermissions() {
        ActivityCompat.requestPermissions(
            this, neededPermissions.toTypedArray(), PERMISSIONS_REQUEST
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != PERMISSIONS_REQUEST) return
        if (grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            startListening()
        } else {
            Toast.makeText(this, R.string.toast_missing_permissions, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val PERMISSIONS_REQUEST = 10
    }
}
