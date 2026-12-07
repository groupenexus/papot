package com.papot.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.*
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import kotlinx.coroutines.*
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

class PhoneAudioCaptureService : Service() {

    companion object {
        @Volatile var isRecording = false
        @Volatile var currentModeLabel = ""
    }

    private var mediaRecorder: MediaRecorder? = null
    private var mediaProjection: MediaProjection? = null
    private var pcmThread: Thread? = null
    private var outputFile: File? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "START_MIC" -> if (!isRecording) startMicRecording(intent.getStringExtra("LABEL") ?: "📱 S25 Micro / Haut-parleur")
            "START_VOIP_CAPTURE" -> if (!isRecording) {
                val resultCode = intent.getIntExtra("RESULT_CODE", Activity.RESULT_CANCELED)
                val data = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra("DATA", Intent::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra("DATA")
                }
                if (data != null) startMixedVoipRecording(resultCode, data)
            }
            "STOP" -> if (isRecording) stopCaptureAndAnalyze()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundWithType(needProjection: Boolean, title: String) {
        val channelId = "papot_s25_rec"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(channelId, "Papot S25", NotificationManager.IMPORTANCE_LOW))

        val stopIntent = PendingIntent.getService(
            this, 0,
            Intent(this, PhoneAudioCaptureService::class.java).apply { action = "STOP" },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notif = Notification.Builder(this, channelId)
            .setContentTitle(title)
            .setContentText("Appuyez pour arrêter et générer la note IA")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(stopIntent)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            val type = if (needProjection) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            startForeground(2, notif, type)
        } else {
            startForeground(2, notif)
        }
    }

    private fun startMicRecording(label: String) {
        currentModeLabel = label
        startForegroundWithType(false, "Papot enregistre ($label)")

        outputFile = File(cacheDir, "s25_mic_${System.currentTimeMillis()}.m4a")
        mediaRecorder = (if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()).apply {
            // VOICE_COMMUNICATION / MIC capte clairement votre voix + haut-parleur d'appel S25
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioSamplingRate(16000)
            setAudioEncodingBitRate(64000)
            setOutputFile(outputFile!!.absolutePath)
            prepare()
            start()
        }
        isRecording = true
        broadcastState()
    }

    // Mixe l'audio interne du téléphone (WhatsApp / Teams / Zoom / Média) + votre Microphone en un fichier WAV propre !
    private fun startMixedVoipRecording(resultCode: Int, data: Intent) {
        currentModeLabel = "💬 Appel WhatsApp / VoIP (S25)"
        startForegroundWithType(true, "Papot écoute l'appel/audio + Micro")

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = mpm.getMediaProjection(resultCode, data)

        val sampleRate = 16000
        val bufferSize = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2

        val playbackConfig = AudioPlaybackCaptureConfiguration.Builder(mediaProjection!!)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()

        val internalRecord = AudioRecord.Builder()
            .setAudioFormat(AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build())
            .setBufferSizeInBytes(bufferSize)
            .setAudioPlaybackCaptureConfig(playbackConfig)
            .build()

        val micRecord = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )

        outputFile = File(cacheDir, "s25_voip_${System.currentTimeMillis()}.wav")
        isRecording = true
        broadcastState()

        pcmThread = Thread {
            val wavFile = outputFile!!
            FileOutputStream(wavFile).use { fos ->
                fos.write(ByteArray(44)) // Header WAV temporaire
                val micBuf = ShortArray(bufferSize / 2)
                val sysBuf = ShortArray(bufferSize / 2)
                val mixBytes = ByteArray(bufferSize)

                try { internalRecord.startRecording() } catch (_: Exception) {}
                try { micRecord.startRecording() } catch (_: Exception) {}

                var totalAudioBytes = 0L
                while (isRecording) {
                    val readMic = micRecord.read(micBuf, 0, micBuf.size)
                    val readSys = internalRecord.read(sysBuf, 0, sysBuf.size)
                    val count = maxOf(readMic, readSys)
                    if (count > 0) {
                        for (i in 0 until count) {
                            val m = if (i < readMic) micBuf[i].toInt() else 0
                            val s = if (i < readSys) sysBuf[i].toInt() else 0
                            val mixed = (m + s).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                            mixBytes[i * 2] = (mixed.toInt() and 0xFF).toByte()
                            mixBytes[i * 2 + 1] = ((mixed.toInt() shr 8) and 0xFF).toByte()
                        }
                        fos.write(mixBytes, 0, count * 2)
                        totalAudioBytes += count * 2
                    }
                }

                try { internalRecord.stop(); internalRecord.release() } catch (_: Exception) {}
                try { micRecord.stop(); micRecord.release() } catch (_: Exception) {}
                writeWavHeader(wavFile, totalAudioBytes, sampleRate)
            }
        }.also { it.start() }
    }

    private fun stopCaptureAndAnalyze() {
        isRecording = false
        broadcastState()

        try { mediaRecorder?.stop() } catch (_: Exception) {}
        mediaRecorder?.release()
        mediaRecorder = null

        try { pcmThread?.join(1500) } catch (_: Exception) {}
        pcmThread = null
        mediaProjection?.stop()
        mediaProjection = null

        val fileToProcess = outputFile
        val label = currentModeLabel
        val mime = if (fileToProcess?.extension == "wav") "audio/wav" else "audio/mp4"

        scope.launch {
            try {
                if (fileToProcess != null && fileToProcess.exists() && fileToProcess.length() > 1000) {
                    PapotAiEngine.analyzeAudioFile(this@PhoneAudioCaptureService, fileToProcess, label, mime)
                    fileToProcess.delete()
                }
            } finally {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun writeWavHeader(file: File, audioLen: Long, sampleRate: Int) {
        val totalDataLen = audioLen + 36
        val byteRate = sampleRate * 2L
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            val h = ByteArray(44)
            "RIFF".toByteArray().copyInto(h, 0)
            putIntLE(h, 4, totalDataLen.toInt())
            "WAVEfmt ".toByteArray().copyInto(h, 8)
            putIntLE(h, 16, 16)
            h[20] = 1; h[21] = 0 // PCM
            h[22] = 1; h[23] = 0 // Mono
            putIntLE(h, 24, sampleRate)
            putIntLE(h, 28, byteRate.toInt())
            h[32] = 2; h[33] = 0 // Block align
            h[34] = 16; h[35] = 0 // 16-bit
            "data".toByteArray().copyInto(h, 36)
            putIntLE(h, 40, audioLen.toInt())
            raf.write(h)
        }
    }

    private fun putIntLE(buf: ByteArray, offset: Int, v: Int) {
        buf[offset] = (v and 0xFF).toByte()
        buf[offset + 1] = ((v shr 8) and 0xFF).toByte()
        buf[offset + 2] = ((v shr 16) and 0xFF).toByte()
        buf[offset + 3] = ((v shr 24) and 0xFF).toByte()
    }

    private fun broadcastState() {
        sendBroadcast(Intent("com.papot.app.PHONE_REC_STATE").setPackage(packageName))
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
