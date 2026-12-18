package com.boltighadi.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var toggleButton: Button
    private var announcer: TimeAnnouncer? = null

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                Toast.makeText(this, "नोटिफ़िकेशन की अनुमति दें, तभी सेवा ठीक चलेगी", Toast.LENGTH_LONG).show()
            }
            TimeSpeakService.start(this)
            refreshUi()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.statusText)
        toggleButton = findViewById(R.id.toggleButton)

        toggleButton.setOnClickListener {
            if (TimeSpeakService.isRunning) {
                TimeSpeakService.stop(this)
                refreshUi()
                toggleButton.postDelayed({ refreshUi() }, 400)
            } else {
                startServiceWithPermission()
            }
        }

        findViewById<Button>(R.id.testButton).setOnClickListener { testTime() }
        findViewById<Button>(R.id.batteryButton).setOnClickListener { openBatterySettings() }

        if (intent?.getBooleanExtra(EXTRA_AUTOSTART, false) == true && !TimeSpeakService.isRunning) {
            startServiceWithPermission()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    override fun onDestroy() {
        announcer?.shutdown()
        announcer = null
        super.onDestroy()
    }

    private fun startServiceWithPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            TimeSpeakService.start(this)
            refreshUi()
        }
    }

    private fun testTime() {
        val a = announcer ?: TimeAnnouncer(this).also { announcer = it }
        a.announce()
        toggleButton.postDelayed({
            if (!a.hindiAvailable) {
                Toast.makeText(
                    this,
                    "हिंदी आवाज़ नहीं मिली। फ़ोन सेटिंग में Google Text-to-speech में हिंदी डाउनलोड करें।",
                    Toast.LENGTH_LONG
                ).show()
                try {
                    startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                } catch (_: Exception) {
                }
            }
        }, 1200)
    }

    private fun openBatterySettings() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "बैटरी सेटिंग पहले से ठीक है", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
            )
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun refreshUi() {
        if (TimeSpeakService.isRunning) {
            statusText.text = "सेवा चालू है ✔"
            statusText.setTextColor(0xFF2E7D32.toInt())
            toggleButton.text = "बंद करें"
            toggleButton.backgroundTintList =
                android.content.res.ColorStateList.valueOf(0xFFC62828.toInt())
        } else {
            statusText.text = "सेवा बंद है"
            statusText.setTextColor(0xFFB71C1C.toInt())
            toggleButton.text = "चालू करें"
            toggleButton.backgroundTintList =
                android.content.res.ColorStateList.valueOf(0xFF2E7D32.toInt())
        }
    }

    companion object {
        const val EXTRA_AUTOSTART = "autostart"
    }
}
