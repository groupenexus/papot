package com.papot.app

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.*
import android.view.View
import android.view.WindowManager
import kotlin.math.cos
import kotlin.math.sin

class WearMainActivity : Activity() {

    private val stopReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stopReceiver, IntentFilter("com.papot.app.CLOSE_STEALTH_UI"), Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(stopReceiver, IntentFilter("com.papot.app.CLOSE_STEALTH_UI"))
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 100)
            return
        }
        handleAction(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handleAction(intent)
    }

    private fun handleAction(intent: Intent?) {
        val remoteTrigger = intent?.getBooleanExtra("FROM_PHONE", false) ?: false
        if (remoteTrigger) {
            setupStealthScreen()
            return
        }

        if (WearRecorderService.isRecording) {
            vibrate(doublePulse = true)
            startService(Intent(this, WearRecorderService::class.java).apply { action = "STOP" })
            finish()
        } else {
            vibrate(doublePulse = false)
            startForegroundService(Intent(this, WearRecorderService::class.java).apply { action = "START" })
            setupStealthScreen()
        }
    }

    override fun onRequestPermissionsResult(reqCode: Int, perms: Array<out String>, res: IntArray) {
        if (res.isNotEmpty() && res[0] == PackageManager.PERMISSION_GRANTED) handleAction(intent)
        else finish()
    }

    private fun setupStealthScreen() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = 0.03f }

        // Écran 100% noir AMOLED + mini picto rouge sombre face au bouton du haut (-28°)
        setContentView(object : View(this) {
            private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#AA2222")
                style = Paint.Style.FILL
            }

            override fun onDraw(canvas: Canvas) {
                canvas.drawColor(Color.BLACK)
                val cx = width / 2f
                val cy = height / 2f
                val radius = (width / 2f) - 14f
                val angleRad = Math.toRadians(-28.0)

                val px = (cx + radius * cos(angleRad)).toFloat()
                val py = (cy + radius * sin(angleRad)).toFloat()
                canvas.drawCircle(px, py, 4.5f, dotPaint)
            }
        })
    }

    private fun vibrate(doublePulse: Boolean) {
        val vibrator = getSystemService(Vibrator::class.java) ?: return
        if (doublePulse) {
            vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 50, 70, 50), -1))
        } else {
            vibrator.vibrate(VibrationEffect.createOneShot(70, 200))
        }
    }

    override fun onDestroy() {
        try { unregisterReceiver(stopReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }
}
