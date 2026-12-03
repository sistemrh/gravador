package com.sistemrh.sentinel

import android.os.Bundle
import android.os.CountDownTimer
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class CountdownActivity : AppCompatActivity() {

    private var timer: CountDownTimer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        setContentView(R.layout.activity_countdown)

        val score = intent.getIntExtra(EXTRA_SCORE, 0)
        val reason = intent.getStringExtra(EXTRA_REASON) ?: "perigo"
        val title = findViewById<TextView>(R.id.countdown_title)
        val detail = findViewById<TextView>(R.id.countdown_detail)
        val counter = findViewById<TextView>(R.id.countdown_counter)
        title.text = getString(R.string.countdown_title)
        detail.text = getString(R.string.countdown_detail, reason, score)

        val cancelButton = findViewById<Button>(R.id.countdown_cancel)
        cancelButton.setOnClickListener {
            timer?.cancel()
            EmergencyManager.cancel(this)
            finish()
        }

        timer = object : CountDownTimer(COUNTDOWN_MS, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                counter.text = (millisUntilFinished / 1000L + 1).toString()
            }

            override fun onFinish() {
                EmergencyManager.execute(this@CountdownActivity, score, reason)
                startActivity(GuidanceActivity.intent(this@CountdownActivity))
                finish()
            }
        }.start()
    }

    companion object {
        const val EXTRA_SCORE = "score"
        const val EXTRA_REASON = "reason"
        private const val COUNTDOWN_MS = 5000L
    }
}
