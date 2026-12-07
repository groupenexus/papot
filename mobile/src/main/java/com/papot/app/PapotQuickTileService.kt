package com.papot.app

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class PapotQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = if (PhoneAudioCaptureService.isRecording) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = if (PhoneAudioCaptureService.isRecording) "Stop Papot" else "Papot Appel"
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (PhoneAudioCaptureService.isRecording) {
            startService(Intent(this, PhoneAudioCaptureService::class.java).apply { action = "STOP" })
            qsTile?.state = Tile.STATE_INACTIVE
            qsTile?.label = "Papot Appel"
            qsTile?.updateTile()
        } else {
            val intent = Intent(this, PhoneMainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("QUICK_START_MIC", true)
            }
            startActivityAndCollapse(intent)
        }
    }
}
