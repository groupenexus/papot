package com.papot.app

import android.content.Intent
import android.os.VibrationEffect
import android.os.Vibrator
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

class PhoneTriggerListenerService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == "/papot/remote_toggle") {
            val vibrator = getSystemService(Vibrator::class.java)
            if (WearRecorderService.isRecording) {
                vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 50, 70, 50), -1))
                startService(Intent(this, WearRecorderService::class.java).apply { action = "STOP" })
            } else {
                vibrator?.vibrate(VibrationEffect.createOneShot(70, 200))
                startForegroundService(Intent(this, WearRecorderService::class.java).apply { action = "START" })
                startActivity(Intent(this, WearMainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra("FROM_PHONE", true)
                })
            }
        }
    }
}
