/**
 * SERVEUR BOT VISIO PAPOT (Option 2 — Inviter Papot sur un lien Meet / Zoom / Microsoft Teams)
 * Reçoit une requête POST /join-meeting depuis votre Samsung Galaxy S25 :
 * {
 *   "meetingUrl": "https://meet.google.com/xxx-yyyy-zzz",
 *   "botName": "Papot (Notes)",
 *   "geminiApiKey": "AIza...",
 *   "meetingBaasApiKey": "optionnel_si_relais_cloud"
 * }
 */
const express = require('express');
const { chromium } = require('playwright');
const { spawn } = require('child_process');
const fs = require('fs');
const path = require('path');

const app = express();
app.use(express.json({ limit: '10mb' }));

const activeBots = new Map();
const completedReports = [];

// 1. Endpoint appelé depuis le bouton "🤖 Envoyer le Bot Papot sur un lien Meet/Zoom/Teams" du Galaxy S25
app.post('/join-meeting', async (req, res) => {
  const { meetingUrl, botName = 'Papot - Prise de notes', geminiApiKey, meetingBaasApiKey } = req.body;
  if (!meetingUrl) return res.status(400).json({ error: 'Lien de réunion manquant (Meet, Zoom ou Teams).' });

  // MODE RELAIS API CLOUD (Recall.ai / MeetingBaaS) si une clé est fournie
  if (meetingBaasApiKey) {
    try {
      const resp = await fetch('https://api.meetingbaas.com/bots', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'x-spoke-api-key': meetingBaasApiKey
        },
        body: JSON.stringify({
          meeting_url: meetingUrl,
          bot_name: botName,
          reserved: false,
          recording_mode: 'audio_only'
        })
      });
      const data = await resp.json();
      return res.json({ status: 'BOT_DISPATCHED_VIA_CLOUD_API', botId: data.bot_id || 'cloud', detail: data });
    } catch (e) {
      return res.status(500).json({ error: e.message });
    }
  }

  // MODE AUTO-HÉBERGÉ PLAYWRIGHT + FFMPEG PULSEAUDIO (Docker)
  const sessionId = 'bot_' + Date.now();
  launchSelfHostedBrowserBot(sessionId, meetingUrl, botName, geminiApiKey);
  res.json({
    status: 'BOT_LAUNCHING',
    sessionId,
    message: `${botName} ouvre la réunion et attend dans la salle d'attente que l'hôte clique sur Accepter.`
  });
});

// 2. Arrêter le bot à distance depuis le Galaxy S25 et récupérer la synthèse IA
app.post('/stop-bot', async (req, res) => {
  const { sessionId } = req.body;
  const bot = sessionId ? activeBots.get(sessionId) : Array.from(activeBots.values())[0];
  if (!bot) return res.status(404).json({ error: 'Aucun bot actif en réunion.' });

  const summary = await bot.stopAndSummarize();
  res.json({ status: 'COMPLETED', summary });
});

// 3. Permet au Galaxy S25 de récupérer les derniers comptes-rendus générés par les bots
app.get('/reports', (req, res) => {
  res.json({ reports: completedReports });
});

async function launchSelfHostedBrowserBot(sessionId, meetingUrl, botName, geminiApiKey) {
  const audioPath = path.join('/tmp', `${sessionId}.mp3`);
  const browser = await chromium.launch({
    headless: true,
    args: [
      '--use-fake-ui-for-media-stream',
      '--use-fake-device-for-media-stream',
      '--autoplay-policy=no-user-gesture-required',
      '--disable-blink-features=AutomationControlled'
    ]
  });

  const context = await browser.newContext({ permissions: ['microphone'] });
  const page = await context.newPage();

  // Démarre l'enregistrement de la sortie audio virtuelle PulseAudio en MP3 léger
  const ffmpeg = spawn('ffmpeg', [
    '-y', '-f', 'pulse', '-i', 'default.monitor',
    '-ac', '1', '-ar', '16000', '-b:a', '48k', audioPath
  ]);

  try {
    if (meetingUrl.includes('meet.google.com')) {
      await page.goto(meetingUrl, { waitUntil: 'domcontentloaded' });
      await page.waitForTimeout(4000);
      const nameInput = page.locator('input[type="text"]').first();
      if (await nameInput.isVisible()) await nameInput.fill(botName);
      const askBtn = page.locator('button:has-text("Participer"), button:has-text("Ask to join"), button:has-text("Join now")').first();
      if (await askBtn.isVisible()) await askBtn.click();
    } else if (meetingUrl.includes('teams.microsoft.com') || meetingUrl.includes('teams.live.com')) {
      // Force la version web légère de Microsoft Teams sans installer le client lourd
      const webTeamsUrl = meetingUrl.includes('?') ? `${meetingUrl}&webjoin=true` : `${meetingUrl}?webjoin=true`;
      await page.goto(webTeamsUrl, { waitUntil: 'domcontentloaded' });
      await page.waitForTimeout(6000);
      const continueBtn = page.locator('button:has-text("Continuer dans ce navigateur"), button:has-text("Continue on this browser")').first();
      if (await continueBtn.isVisible()) await continueBtn.click();
      await page.waitForTimeout(5000);
      const nameInput = page.locator('input[placeholder*="nom"], input[placeholder*="name"]').first();
      if (await nameInput.isVisible()) await nameInput.fill(botName);
      const joinBtn = page.locator('button:has-text("Rejoindre"), button:has-text("Join now")').first();
      if (await joinBtn.isVisible()) await joinBtn.click();
    } else if (meetingUrl.includes('zoom.us')) {
      // Convertit un lien d'invitation Zoom classique /j/123456 en client web /wc/join/123456
      const webZoomUrl = meetingUrl.replace('/j/', '/wc/join/');
      await page.goto(webZoomUrl, { waitUntil: 'domcontentloaded' });
      await page.waitForTimeout(5000);
      const nameInput = page.locator('#input-for-name, input[type="text"]').first();
      if (await nameInput.isVisible()) await nameInput.fill(botName);
      const joinBtn = page.locator('button.preview-join-button, button:has-text("Join"), button:has-text("Rejoindre")').first();
      if (await joinBtn.isVisible()) await joinBtn.click();
    }
  } catch (err) {
    console.error('Erreur entrée salle d\'attente :', err.message);
  }

  const stopAndSummarize = async () => {
    activeBots.delete(sessionId);
    ffmpeg.kill('SIGINT');
    await new Promise(r => setTimeout(r, 1500));
    await browser.close();

    if (!geminiApiKey || !fs.existsSync(audioPath)) {
      return 'Audio capturé sur le serveur mais clé Gemini absente.';
    }

    const base64Audio = fs.readFileSync(audioPath).toString('base64');
    fs.unlinkSync(audioPath);

    const resp = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=${geminiApiKey}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        contents: [{
          parts: [
            { text: `Tu es le Bot Papot invité dans cette visioconférence (${meetingUrl}). Produis en français : 1. 📌 TITRE & RÉSUMÉ EXÉCUTIF, 2. 💡 POINTS CLÉS, 3. ✅ TÂCHES À SUIVRE, 4. 💬 TRANSCRIPTION.` },
            { inline_data: { mime_type: 'audio/mp3', data: base64Audio } }
          ]
        }]
      })
    });
    const json = await resp.json();
    const summary = json?.candidates?.[0]?.content?.parts?.[0]?.text || JSON.stringify(json);
    completedReports.unshift({
      date: new Date().toLocaleString('fr-FR'),
      source: '🤖 Bot Visio (Meet/Zoom/Teams)',
      content: summary
    });
    return summary;
  };

  activeBots.set(sessionId, { stopAndSummarize });
}

const PORT = process.env.PORT || 8080;
app.listen(PORT, () => console.log(`🤖 Serveur Bot Visio Papot prêt sur le port ${PORT}`));
