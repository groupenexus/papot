package com.papot.app

import android.content.Context
import android.content.Intent
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*
import javax.net.ssl.HttpsURLConnection

object PapotAiEngine {

    fun getApiKey(ctx: Context): String =
        ctx.getSharedPreferences("papot_prefs", Context.MODE_PRIVATE).getString("gemini_key", "") ?: ""

    fun setApiKey(ctx: Context, key: String) {
        ctx.getSharedPreferences("papot_prefs", Context.MODE_PRIVATE).edit().putString("gemini_key", key.trim()).apply()
    }

    fun getTwilioBridgeNumber(ctx: Context): String =
        ctx.getSharedPreferences("papot_prefs", Context.MODE_PRIVATE).getString("bridge_number", "") ?: ""

    fun setTwilioBridgeNumber(ctx: Context, number: String) {
        ctx.getSharedPreferences("papot_prefs", Context.MODE_PRIVATE).edit().putString("bridge_number", number.trim()).apply()
    }

    fun getBotServerUrl(ctx: Context): String =
        ctx.getSharedPreferences("papot_prefs", Context.MODE_PRIVATE).getString("bot_server_url", "") ?: ""

    fun setBotServerUrl(ctx: Context, url: String) {
        ctx.getSharedPreferences("papot_prefs", Context.MODE_PRIVATE).edit().putString("bot_server_url", url.trim().trimEnd('/')).apply()
    }

    fun getMeetingBaasKey(ctx: Context): String =
        ctx.getSharedPreferences("papot_prefs", Context.MODE_PRIVATE).getString("meeting_baas_key", "") ?: ""

    fun setMeetingBaasKey(ctx: Context, key: String) {
        ctx.getSharedPreferences("papot_prefs", Context.MODE_PRIVATE).edit().putString("meeting_baas_key", key.trim()).apply()
    }

    fun saveNote(ctx: Context, source: String, content: String) {
        val prefs = ctx.getSharedPreferences("papot_notes", Context.MODE_PRIVATE)
        val arr = JSONArray(prefs.getString("history", "[]"))
        val item = JSONObject().apply {
            put("date", SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date()))
            put("source", source)
            put("content", content)
        }
        val newArr = JSONArray().put(item)
        for (i in 0 until minOf(arr.length(), 99)) {
            newArr.put(arr.getJSONObject(i))
        }
        prefs.edit().putString("history", newArr.toString()).apply()
        ctx.sendBroadcast(Intent("com.papot.app.NOTES_UPDATED").setPackage(ctx.packageName))
    }

    fun getNotes(ctx: Context): List<Triple<String, String, String>> {
        val prefs = ctx.getSharedPreferences("papot_notes", Context.MODE_PRIVATE)
        val arr = JSONArray(prefs.getString("history", "[]"))
        val list = mutableListOf<Triple<String, String, String>>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(Triple(o.getString("date"), o.getString("source"), o.getString("content")))
        }
        return list
    }

    // OPTION 2 : Envoie le Bot Papot rejoindre un lien Google Meet, Zoom ou Microsoft Teams
    fun dispatchMeetingBot(ctx: Context, meetingUrl: String, botDisplayName: String = "Papot - Notes"): String {
        val serverUrl = getBotServerUrl(ctx)
        val baasKey = getMeetingBaasKey(ctx)

        // Si l'utilisateur a renseigné directement une clé MeetingBaaS sans serveur intermédiaire :
        if (serverUrl.isBlank() && baasKey.isNotBlank()) {
            val url = URL("https://api.meetingbaas.com/bots")
            val conn = (url.openConnection() as HttpsURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-spoke-api-key", baasKey)
                doOutput = true
            }
            val body = JSONObject()
                .put("meeting_url", meetingUrl)
                .put("bot_name", botDisplayName)
                .put("reserved", false)
                .put("recording_mode", "audio_only")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            val resp = (if (code in 200..299) conn.inputStream else conn.errorStream).bufferedReader().readText()
            return if (code in 200..299) "✅ Bot envoyé dans la salle d'attente via API Cloud !" else "❌ Erreur API Bot ($code): $resp"
        }

        if (serverUrl.isBlank()) {
            return "⚠️ Configurez l'URL de votre serveur Bot Docker (ou clé API MeetingBaaS) dans ⚙️ Réglages."
        }

        val conn = (URL("$serverUrl/join-meeting").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json")
            connectTimeout = 20000
            readTimeout = 30000
            doOutput = true
        }
        val payload = JSONObject()
            .put("meetingUrl", meetingUrl)
            .put("botName", botDisplayName)
            .put("geminiApiKey", getApiKey(ctx))
            .put("meetingBaasApiKey", baasKey)
        conn.outputStream.use { it.write(payload.toString().toByteArray()) }

        val code = conn.responseCode
        val respText = (if (code in 200..299) conn.inputStream else conn.errorStream).bufferedReader().readText()
        return if (code in 200..299) {
            val msg = JSONObject(respText).optString("message", "Bot Papot en route vers la réunion !")
            "✅ $msg"
        } else {
            "❌ Erreur serveur Bot ($code) : $respText"
        }
    }

    fun stopMeetingBotAndFetchSummary(ctx: Context): String {
        val serverUrl = getBotServerUrl(ctx)
        if (serverUrl.isBlank()) return "⚠️ Aucun serveur Bot configuré."
        val conn = (URL("$serverUrl/stop-bot").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json")
            connectTimeout = 20000
            readTimeout = 180000
            doOutput = true
        }
        conn.outputStream.use { it.write("{}".toByteArray()) }
        val code = conn.responseCode
        val respText = (if (code in 200..299) conn.inputStream else conn.errorStream).bufferedReader().readText()
        if (code in 200..299) {
            val summary = JSONObject(respText).optString("summary", "")
            if (summary.isNotBlank()) saveNote(ctx, "🤖 Bot Visio (Meet/Zoom/Teams)", summary)
            return "✅ Bot arrêté — Compte-rendu ajouté à vos notes !"
        }
        return "⚠️ Réponse serveur ($code) : $respText"
    }

    fun analyzeAudioFile(ctx: Context, audioFile: File, sourceLabel: String, mimeType: String = "audio/mp4"): String {
        val apiKey = getApiKey(ctx)
        if (apiKey.isBlank()) {
            val msg = "⚠️ Clé API Gemini manquante dans ⚙️ Réglages. Fichier gardé : ${audioFile.name}"
            saveNote(ctx, sourceLabel, msg)
            return msg
        }

        val base64Audio = Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)
        val prompt = """
            Tu es Papot, un assistant expert de prise de notes (façon Plaud Note).
            Source de l'enregistrement : $sourceLabel.
            Analyse cet audio en français et produis un compte-rendu structuré :
            1. 📌 TITRE COURT & RÉSUMÉ EXÉCUTIF (3-4 phrases claires)
            2. 💡 POINTS CLÉS & DÉCISIONS (par thématique)
            3. ✅ ACTIONS À SUIVRE / TO-DO (avec interlocuteur si identifiable)
            4. 💬 TRANSCRIPTION DÉTAILLÉE (sépare les locuteurs Locuteur 1 / Locuteur 2 si c'est un appel ou une visio).
        """.trimIndent()

        val payload = JSONObject().put("contents", JSONArray().put(
            JSONObject().put("parts", JSONArray()
                .put(JSONObject().put("text", prompt))
                .put(JSONObject().put("inline_data", JSONObject()
                    .put("mime_type", mimeType)
                    .put("data", base64Audio)
                ))
            )
        ))

        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey")
        val conn = (url.openConnection() as HttpsURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json")
            connectTimeout = 30000
            readTimeout = 180000
            doOutput = true
        }
        conn.outputStream.use { it.write(payload.toString().toByteArray()) }

        val responseCode = conn.responseCode
        val stream = if (responseCode in 200..299) conn.inputStream else conn.errorStream
        val responseText = stream.bufferedReader().readText()

        if (responseCode !in 200..299) {
            val err = "❌ Erreur API Gemini ($responseCode) : $responseText"
            saveNote(ctx, sourceLabel, err)
            return err
        }

        val result = JSONObject(responseText)
            .getJSONArray("candidates")
            .getJSONObject(0)
            .getJSONObject("content")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")

        saveNote(ctx, sourceLabel, result)
        return result
    }
}
