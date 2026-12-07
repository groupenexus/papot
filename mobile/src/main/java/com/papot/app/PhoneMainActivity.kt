package com.papot.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import java.io.File

class PhoneMainActivity : AppCompatActivity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var statusBanner: TextView
    private lateinit var btnPhoneMic: Button
    private lateinit var btnGhostVisio: Button
    private lateinit var btnInviteVisioBot: Button
    private lateinit var btnInviteGsmCall: Button
    private lateinit var btnTriggerWatch: Button
    private lateinit var notesContainer: LinearLayout

    private val projectionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            startForegroundService(Intent(this, PhoneAudioCaptureService::class.java).apply {
                action = "START_VOIP_CAPTURE"
                putExtra("RESULT_CODE", res.resultCode)
                putExtra("DATA", res.data)
            })
        }
    }

    private val uiReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                "com.papot.app.PHONE_REC_STATE" -> refreshButtons()
                "com.papot.app.NOTES_UPDATED" -> refreshNotesList()
                "com.papot.app.WATCH_STATUS" -> {
                    val st = intent.getStringExtra("status") ?: ""
                    statusBanner.text = if (st.contains("STARTED")) "⌚ Montre en cours d'enregistrement discret..."
                    else "⌚ Montre arrêtée — transfert & analyse IA en cours..."
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildModernUi()
        requestNeededPermissions()

        val filter = IntentFilter().apply {
            addAction("com.papot.app.PHONE_REC_STATE")
            addAction("com.papot.app.NOTES_UPDATED")
            addAction("com.papot.app.WATCH_STATUS")
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(uiReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(uiReceiver, filter)
        }

        handleIncomingShareOrShortcut(intent)
        refreshButtons()
        refreshNotesList()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShareOrShortcut(intent)
    }

    private fun buildModernUi() {
        val rootScroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#0D0F14")) }
        val mainCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 72, 48, 72)
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "Papot"
            textSize = 28f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnSettings = Button(this).apply {
            text = "⚙️ Réglages"
            setOnClickListener { showSettingsDialog() }
        }
        headerRow.addView(title)
        headerRow.addView(btnSettings)
        mainCol.addView(headerRow)

        statusBanner = TextView(this).apply {
            text = "Prêt • Montre, S25, Appels & Visios (Fantôme + Bot)"
            textSize = 13f
            setTextColor(Color.parseColor("#9AA4B2"))
            setPadding(0, 12, 0, 32)
        }
        mainCol.addView(statusBanner)

        // Bouton 1 : Enregistrement direct S25 (Réunion physique / Haut-parleur)
        btnPhoneMic = createActionButton("🎙️ Enregistrer sur mon S25 (Réunion / Haut-parleur)", "#1E88E5") {
            if (PhoneAudioCaptureService.isRecording) {
                startService(Intent(this, PhoneAudioCaptureService::class.java).apply { action = "STOP" })
            } else {
                startForegroundService(Intent(this, PhoneAudioCaptureService::class.java).apply {
                    action = "START_MIC"
                    putExtra("LABEL", "📱 S25 Direct")
                })
            }
        }
        mainCol.addView(btnPhoneMic)

        // Bouton 2 (OPTION 1 VISIO) : Mode Fantôme sans bot (Meet / Zoom / Teams / WhatsApp sur S25 même au casque)
        btnGhostVisio = createActionButton("👻 Mode Fantôme Visio & WhatsApp (Sans Bot visible)", "#00897B") {
            if (PhoneAudioCaptureService.isRecording) {
                startService(Intent(this, PhoneAudioCaptureService::class.java).apply { action = "STOP" })
            } else {
                val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projectionLauncher.launch(mpm.createScreenCaptureIntent())
            }
        }
        mainCol.addView(btnGhostVisio)

        // Bouton 3 (OPTION 2 VISIO) : Envoyer le Vrai Bot Papot sur un lien Google Meet / Zoom / Microsoft Teams
        btnInviteVisioBot = createActionButton("🤖 Inviter le Bot Papot sur un lien Meet / Zoom / Teams", "#7B1FA2") {
            showInviteMeetingBotDialog("")
        }
        mainCol.addView(btnInviteVisioBot)

        // Bouton 4 : Inviter Papot sur un appel téléphonique GSM (Pont à 3)
        btnInviteGsmCall = createActionButton("📞 Inviter Papot sur mon appel téléphonique (Fusionner)", "#6D4C41") {
            invitePapotOnPhoneCall()
        }
        mainCol.addView(btnInviteGsmCall)

        // Bouton 5 : Déclencher à distance la Galaxy Watch
        btnTriggerWatch = createActionButton("⌚ Lancer / Arrêter l'enregistrement sur ma Montre", "#3949AB") {
            triggerGalaxyWatchRemotely()
        }
        mainCol.addView(btnTriggerWatch)

        val historyHeader = TextView(this).apply {
            text = "📚 Comptes-rendus IA Papot"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 44, 0, 20)
        }
        mainCol.addView(historyHeader)

        notesContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        mainCol.addView(notesContainer)

        rootScroll.addView(mainCol)
        setContentView(rootScroll)
    }

    private fun createActionButton(label: String, hexColor: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 15f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor(hexColor))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(0, 0, 0, 20)
            layoutParams = lp
            setPadding(32, 32, 32, 32)
            setOnClickListener { onClick() }
        }
    }

    private fun showInviteMeetingBotDialog(prefilledUrl: String) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }
        val urlInput = EditText(this).apply {
            hint = "Collez le lien Meet, Zoom ou Teams..."
            setText(prefilledUrl)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        val nameInput = EditText(this).apply {
            hint = "Nom affiché dans la réunion"
            setText("Papot (Notes)")
        }
        layout.addView(urlInput)
        layout.addView(nameInput)

        AlertDialog.Builder(this)
            .setTitle("🤖 Envoyer le Bot Papot en Visio")
            .setMessage("Collez l'invitation Google Meet, Zoom ou Microsoft Teams. Même si vous n'êtes pas l'organisateur, Papot entrera en salle d'attente.")
            .setView(layout)
            .setPositiveButton("Envoyer le Bot") { _, _ ->
                val link = urlInput.text.toString().trim()
                val botName = nameInput.text.toString().trim().ifBlank { "Papot (Notes)" }
                if (link.isNotBlank()) {
                    statusBanner.text = "🤖 Envoi du Bot Papot vers la réunion..."
                    scope.launch {
                        val msg = withContext(Dispatchers.IO) { PapotAiEngine.dispatchMeetingBot(this@PhoneMainActivity, link, botName) }
                        statusBanner.text = msg
                        Toast.makeText(this@PhoneMainActivity, msg, Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNeutralButton("Arrêter Bot & Résumer") { _, _ ->
                statusBanner.text = "⏳ Arrêt du Bot et génération du compte-rendu..."
                scope.launch {
                    val msg = withContext(Dispatchers.IO) { PapotAiEngine.stopMeetingBotAndFetchSummary(this@PhoneMainActivity) }
                    statusBanner.text = msg
                    refreshNotesList()
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun refreshButtons() {
        if (PhoneAudioCaptureService.isRecording) {
            statusBanner.text = "🔴 Enregistrement actif : ${PhoneAudioCaptureService.currentModeLabel}"
            btnPhoneMic.text = "⏹️ Arrêter Papot & Générer la synthèse IA"
            btnPhoneMic.setBackgroundColor(Color.parseColor("#D32F2F"))
            btnGhostVisio.isEnabled = false
        } else {
            statusBanner.text = "Prêt • Montre, S25, Appels & Visios (Fantôme + Bot)"
            btnPhoneMic.text = "🎙️ Enregistrer sur mon S25 (Réunion / Haut-parleur)"
            btnPhoneMic.setBackgroundColor(Color.parseColor("#1E88E5"))
            btnGhostVisio.isEnabled = true
        }
    }

    private fun refreshNotesList() {
        notesContainer.removeAllViews()
        val notes = PapotAiEngine.getNotes(this)
        if (notes.isEmpty()) {
            notesContainer.addView(TextView(this).apply {
                text = "Aucune note pour l'instant. Utilisez votre Galaxy Watch (2x bouton haut), le mode Fantôme Visio, ou invitez le Bot Papot sur un lien Meet/Zoom/Teams."
                setTextColor(Color.parseColor("#6E7785"))
                textSize = 14f
            })
            return
        }

        notes.forEach { (date, source, content) ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.parseColor("#181C26"))
                setPadding(36, 32, 36, 32)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(0, 0, 0, 24)
                }
            }
            val meta = TextView(this).apply {
                text = "$source • $date"
                textSize = 12f
                setTextColor(Color.parseColor("#64B5F6"))
                setTypeface(null, Typeface.BOLD)
            }
            val body = TextView(this).apply {
                text = content
                textSize = 14f
                setTextColor(Color.parseColor("#E2E8F0"))
                setPadding(0, 14, 0, 16)
                setTextIsSelectable(true)
            }
            val btnShare = Button(this).apply {
                text = "Partager / Exporter"
                isAllCaps = false
                setOnClickListener {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "[$source - $date]\n\n$content")
                    }, "Exporter la note Papot"))
                }
            }
            card.addView(meta)
            card.addView(body)
            card.addView(btnShare)
            notesContainer.addView(card)
        }
    }

    private fun triggerGalaxyWatchRemotely() {
        scope.launch {
            try {
                val nodes = withContext(Dispatchers.IO) { Wearable.getNodeClient(this@PhoneMainActivity).connectedNodes.await() }
                if (nodes.isEmpty()) {
                    Toast.makeText(this@PhoneMainActivity, "Aucune Galaxy Watch détectée en Bluetooth", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    nodes.forEach { n ->
                        Wearable.getMessageClient(this@PhoneMainActivity)
                            .sendMessage(n.id, "/papot/remote_toggle", ByteArray(0)).await()
                    }
                }
                Toast.makeText(this@PhoneMainActivity, "Ordre envoyé à la Galaxy Watch !", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this@PhoneMainActivity, "Erreur liaison montre : ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun invitePapotOnPhoneCall() {
        val bridgeNum = PapotAiEngine.getTwilioBridgeNumber(this)
        if (bridgeNum.isBlank()) {
            AlertDialog.Builder(this)
                .setTitle("Inviter Papot sur un appel")
                .setMessage(
                    "1️⃣ SANS SERVEUR : Passez l'appel en Haut-Parleur (ou double appui sur votre montre) — ou partagez l'enregistrement d'appel Samsung vers Papot.\n\n" +
                    "2️⃣ FUSION D'APPEL À 3 : Configurez votre numéro de pont Papot dans ⚙️ Réglages pour ajouter et fusionner Papot dans vos appels GSM ou numéros d'audioconférence Meet/Teams."
                )
                .setPositiveButton("Configurer", { _, _ -> showSettingsDialog() })
                .setNegativeButton("Fermer", null)
                .show()
        } else {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$bridgeNum")))
            Toast.makeText(this, "Appelez Papot puis touchez 'Fusionner' !", Toast.LENGTH_LONG).show()
        }
    }

    private fun handleIncomingShareOrShortcut(intent: Intent?) {
        if (intent == null) return

        if (intent.getBooleanExtra("QUICK_START_MIC", false)) {
            intent.removeExtra("QUICK_START_MIC")
            if (!PhoneAudioCaptureService.isRecording) {
                startForegroundService(Intent(this, PhoneAudioCaptureService::class.java).apply {
                    action = "START_MIC"
                    putExtra("LABEL", "⚡ Tuile Rapide Appel S25")
                })
            }
            return
        }

        // Si vous partagez un lien Google Meet / Zoom / Teams depuis Gmail, Agenda ou WhatsApp vers Papot :
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
            val urlRegex = Regex("https?://[^\s]+")
            val foundUrl = urlRegex.find(sharedText)?.value ?: sharedText
            showInviteMeetingBotDialog(foundUrl)
            return
        }

        // Si vous partagez un fichier audio d'appel vers Papot :
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("audio/") == true) {
            val uri = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (uri != null) {
                statusBanner.text = "⏳ Import et analyse IA de l'audio partagé en cours..."
                scope.launch(Dispatchers.IO) {
                    val tmp = File(cacheDir, "shared_${System.currentTimeMillis()}.m4a")
                    contentResolver.openInputStream(uri)?.use { input ->
                        tmp.outputStream().use { out -> input.copyTo(out) }
                    }
                    val mime = contentResolver.getType(uri) ?: "audio/mp4"
                    PapotAiEngine.analyzeAudioFile(this@PhoneMainActivity, tmp, "📤 Audio Appel/WhatsApp partagé", mime)
                    tmp.delete()
                }
            }
        }
    }

    private fun showSettingsDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }
        val keyInput = EditText(this).apply {
            hint = "Clé API Gemini (AIza...)"
            setText(PapotAiEngine.getApiKey(this@PhoneMainActivity))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val botServerInput = EditText(this).apply {
            hint = "Option 2 Bot : URL Serveur Docker (https://...)"
            setText(PapotAiEngine.getBotServerUrl(this@PhoneMainActivity))
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        val baasKeyInput = EditText(this).apply {
            hint = "Ou Clé API MeetingBaaS directe (sans serveur)"
            setText(PapotAiEngine.getMeetingBaasKey(this@PhoneMainActivity))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val bridgeInput = EditText(this).apply {
            hint = "Optionnel : N° Pont Appel GSM (+33...)"
            setText(PapotAiEngine.getTwilioBridgeNumber(this@PhoneMainActivity))
            inputType = InputType.TYPE_CLASS_PHONE
        }
        layout.addView(keyInput)
        layout.addView(botServerInput)
        layout.addView(baasKeyInput)
        layout.addView(bridgeInput)

        AlertDialog.Builder(this)
            .setTitle("⚙️ Réglages Papot")
            .setView(layout)
            .setPositiveButton("Enregistrer") { _, _ ->
                PapotAiEngine.setApiKey(this, keyInput.text.toString())
                PapotAiEngine.setBotServerUrl(this, botServerInput.text.toString())
                PapotAiEngine.setMeetingBaasKey(this, baasKeyInput.text.toString())
                PapotAiEngine.setTwilioBridgeNumber(this, bridgeInput.text.toString())
                Toast.makeText(this, "Réglages sauvegardés !", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun requestNeededPermissions() {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = perms.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 200)
    }

    override fun onDestroy() {
        try { unregisterReceiver(uiReceiver) } catch (_: Exception) {}
        scope.cancel()
        super.onDestroy()
    }
}
