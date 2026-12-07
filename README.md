# Papot v2 — Galaxy Watch + Galaxy S25 + Visios (Mode Fantôme & Bot Meet/Zoom/Teams)

Écosystème complet de prise de notes IA discret façon Plaud, incluant **les 2 options** pour vos visioconférences **Google Meet, Zoom et Microsoft Teams** (même quand vous êtes simple invité et non administrateur) :

1. **`:wear` (Samsung Galaxy Watch)** : Double appui sur le bouton du haut -> écran noir AMOLED + mini picto rouge aligné sur le bouton du haut (`-28°`), vibrations et transfert automatique vers le Galaxy S25.
2. **`:mobile` (Samsung Galaxy S25)** :
   - **Option 1 — Mode Fantôme (`👻 Sans Bot visible`)** : Capture directement l'audio interne de Meet/Zoom/Teams/WhatsApp + votre micro même avec des écouteurs, sans aucun bot dans la liste des participants.
   - **Option 2 — Vrai Bot Visio (`🤖 Inviter le Bot Papot`)** : Collez un lien Meet, Zoom ou Microsoft Teams (ou faites *Partager -> Papot* depuis Gmail/Agenda/WhatsApp) pour envoyer un robot participant dans la salle d'attente, même si vous n'assistez pas à la réunion !
   - **Appels téléphoniques & Tuile Rapide One UI** : Raccourci *Papot Appel* dans le panneau rapide du S25 + support pont d'appel à 3.
3. **`pc-stealth-web/papot-pc-fantome.html` (Option 1 sur PC/Mac au casque)** : Un seul fichier HTML à double-cliquer dans Chrome ou Edge sur votre ordinateur. Capte le son de votre visio Meet/Zoom/Teams + votre micro casque en 100 % invisible (0 installation, 0 serveur) et génère le compte-rendu Gemini.
4. **`meeting-bot-server/` (Option 2 Serveur Bot Docker)** : Serveur Node.js + Playwright + PulseAudio prêt à déployer en 1 clic sur Render / Railway / Fly.io / VPS (ou utilisable sans serveur avec une clé API MeetingBaaS directement dans l'app S25).

## Générer automatiquement vos 2 APK sur GitHub
Poussez l'intégralité de ce dossier sur la branche `main` de votre dépôt GitHub, puis téléchargez `Papot-S25-Mobile-APK` et `Papot-GalaxyWatch-Wear-APK` dans l'onglet **Actions**.
