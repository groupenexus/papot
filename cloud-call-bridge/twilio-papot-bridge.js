/**
 * PONT D'APPEL PAPOT (Optionnel — Cloudflare Worker ou serveur Node.js avec un numéro Twilio)
 * Permet d'inviter littéralement Papot comme 3e participant ("Ajouter un appel" -> "Fusionner")
 * sur vos appels téléphoniques classiques ET vos appels de groupe si passerelle SIP/PSTN !
 */
export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    // 1. Quand votre Galaxy S25 appelle le numéro Papot et fusionne l'appel :
    if (url.pathname === "/voice") {
      const twiml = `<?xml version="1.0" encoding="UTF-8"?>
<Response>
  <Say language="fr-FR">Papot est connecté à l'appel.</Say>
  <Record maxLength="7200" recordingStatusCallback="${url.origin}/recording-complete" playBeep="false" />
</Response>`;
      return new Response(twiml, { headers: { "Content-Type": "text/xml" } });
    }

    // 2. Dès que l'appel raccroche, Twilio envoie l'audio ici -> Gemini génère la note !
    if (url.pathname === "/recording-complete") {
      const formData = await request.formData();
      const recordingUrl = formData.get("RecordingUrl") + ".mp3";
      // Télécharge l'audio Twilio et l'envoie à Gemini 2.5 Flash...
      return new Response("OK", { status: 200 });
    }

    return new Response("Pont vocal Papot opérationnel.");
  }
};
