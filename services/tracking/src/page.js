// Page d'accueil d'un service personnel : son adresse à copier, à coller ensuite dans la page de Homing.

export function welcome(origin) {
  const html = `<!doctype html><html lang="fr"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Service de suivi Homing</title>
<style>body{margin:0;background:#0b0b0d;color:#eef0f7;font:16px/1.5 system-ui,sans-serif}
main{max-width:520px;margin:0 auto;padding:32px 20px}h1{font-size:26px;margin:0 0 8px}p{color:#9aa3bd}
code{display:block;background:#18191d;border-radius:10px;padding:14px;word-break:break-all;color:#ffb23e}
button{margin-top:16px;width:100%;padding:14px;border:0;border-radius:10px;background:#ffb23e;color:#1a1204;font-size:16px;font-weight:700}
</style></head><body><main><h1>Ton service est prêt</h1>
<p>Copie son adresse, reviens à la page de réglages de Homing, puis colle-la dans «&nbsp;Adresse de ton service&nbsp;».</p>
<code id="a">${origin}</code><button id="b">Copier l'adresse</button>
<p>Il appartiendra au premier compte Plex qui s'y connecte : relie-le sans tarder.</p>
<script>b.onclick=async()=>{await navigator.clipboard.writeText(a.textContent);b.textContent="Adresse copiée"}</script>
</main></body></html>`;
  return new Response(html, { headers: { "content-type": "text/html; charset=utf-8", "x-frame-options": "DENY" } });
}
