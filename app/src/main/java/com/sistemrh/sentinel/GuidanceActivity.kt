package com.sistemrh.sentinel

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class GuidanceActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_guidance)

        findViewById<TextView>(R.id.guidance_body).text = getString(R.string.guidance_body)

        findViewById<Button>(R.id.button_call_190).setOnClickListener {
            runCatching {
                startActivity(
                    Intent(Intent.ACTION_DIAL, Uri.parse("tel:${EmergencyManager.loadEmergencyNumber(this)}"))
                )
            }
        }

        findViewById<Button>(R.id.button_send_sms).setOnClickListener {
            MessageSender.sendEmergencySms(this, getString(R.string.reason_manual))
            TrackingService.start(this)
            finish()
        }

        findViewById<Button>(R.id.button_start_recorder).setOnClickListener {
            val intent = ListeningService.findRecorderIntent(packageManager)
            if (intent != null) runCatching { startActivity(intent) }
        }

        findViewById<Button>(R.id.button_close).setOnClickListener { finish() }
    }

    companion object {
        fun intent(context: Context) = Intent(context, GuidanceActivity::class.java)
    }
}
