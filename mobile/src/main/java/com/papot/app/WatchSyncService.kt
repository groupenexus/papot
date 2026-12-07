package com.papot.app

import android.content.Intent
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import java.io.File

class WatchSyncService : WearableListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == "/papot/status") {
            val status = String(event.data)
            sendBroadcast(Intent("com.papot.app.WATCH_STATUS").apply {
                setPackage(packageName)
                putExtra("status", status)
            })
        }
    }

    override fun onChannelOpened(channel: ChannelClient.Channel) {
        if (channel.path == "/papot/audio_file") {
            val destFile = File(cacheDir, "watch_note_${System.currentTimeMillis()}.m4a")
            val channelClient = Wearable.getChannelClient(this)
            scope.launch {
                try {
                    channelClient.receiveFile(channel, android.net.Uri.fromFile(destFile), false).await()
                    // Attend la fermeture complète du flux Bluetooth/Wi-Fi
                    var prevLen = -1L
                    while (destFile.length() != prevLen || destFile.length() == 0L) {
                        prevLen = destFile.length()
                        delay(600)
                    }
                    PapotAiEngine.analyzeAudioFile(this@WatchSyncService, destFile, "⌚ Galaxy Watch")
                    destFile.delete()
                } catch (e: Exception) {
                    PapotAiEngine.saveNote(this@WatchSyncService, "⌚ Galaxy Watch", "⚠️ Erreur réception montre : ${e.message}")
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
