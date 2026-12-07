package com.papot.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.*
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import java.io.File

class WearRecorderService : Service() {

    companion object {
        @Volatile var isRecording = false
    }

    private var recorder: MediaRecorder? = null
    private var audioFile: File? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "START" -> if (!isRecording) startCapture()
            "STOP" -> if (isRecording) stopAndTransferToS25()
        }
        return START_NOT_STICKY
    }

    private fun startCapture() {
        val channelId = "papot_wear_channel"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(channelId, "Papot", NotificationManager.IMPORTANCE_LOW))
        val notif = Notification.Builder(this, channelId)
            .setContentTitle("Papot actif")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(1, notif)
        }

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Papot::WatchMicLock").apply {
            acquire(2 * 60 * 60 * 1000L)
        }

        audioFile = File(cacheDir, "papot_watch_${System.currentTimeMillis()}.m4a")
        recorder = (if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()).apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioSamplingRate(16000)
            setAudioEncodingBitRate(48000)
            setOutputFile(audioFile!!.absolutePath)
            prepare()
            start()
        }
        isRecording = true
        notifyPhoneStatus("WATCH_RECORDING_STARTED")
    }

    private fun stopAndTransferToS25() {
        isRecording = false
        try { recorder?.stop() } catch (_: Exception) {}
        recorder?.release()
        recorder = null
        sendBroadcast(Intent("com.papot.app.CLOSE_STEALTH_UI").setPackage(packageName))
        notifyPhoneStatus("WATCH_RECORDING_STOPPED")

        val fileToSend = audioFile
        scope.launch {
            try {
                if (fileToSend != null && fileToSend.exists() && fileToSend.length() > 800) {
                    val nodes = Wearable.getNodeClient(this@WearRecorderService).connectedNodes.await()
                    val phoneNode = nodes.firstOrNull()
                    if (phoneNode != null) {
                        val channelClient = Wearable.getChannelClient(this@WearRecorderService)
                        val channel = channelClient.openChannel(phoneNode.id, "/papot/audio_file").await()
                        channelClient.sendFile(channel, android.net.Uri.fromFile(fileToSend)).await()
                        delay(2500)
                        fileToSend.delete()
                    }
                }
            } catch (_: Exception) {
                // Garde le fichier en cache si le S25 est hors portée Bluetooth
            } finally {
                if (wakeLock?.isHeld == true) wakeLock?.release()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun notifyPhoneStatus(state: String) {
        scope.launch {
            try {
                val nodes = Wearable.getNodeClient(this@WearRecorderService).connectedNodes.await()
                nodes.forEach { node ->
                    Wearable.getMessageClient(this@WearRecorderService)
                        .sendMessage(node.id, "/papot/status", state.toByteArray()).await()
                }
            } catch (_: Exception) {}
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
