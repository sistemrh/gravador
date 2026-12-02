package com.sistemrh.gravador

import android.app.Activity
import android.os.Build
import android.os.Bundle

class RecorderLaunchActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        RecordingService.findRecorderIntent(packageManager)?.let {
            try {
                startActivity(it)
            } catch (_: Exception) {
            }
        }
        finish()
    }
}
