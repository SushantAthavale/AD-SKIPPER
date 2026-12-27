package com.example.ytskipper

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings

class ResumeActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        SkipService.setComponentEnabled(this, true)
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        finish()
    }
}
