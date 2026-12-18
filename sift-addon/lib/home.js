// Nuvio Sift home page: every platform in one place.
function homePage(origin) {
  const row = (name, status, action) =>
    `<tr><td><b>${name}</b></td><td>${status}</td><td>${action}</td></tr>`;
  return `<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Nuvio Sift: Profanity Filter, Dubtitles &amp; Parallel Streaming</title>
<style>
  body{margin:0;font:16px/1.5 system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:#0d0f14;color:#e8eaf0}
  main{max-width:760px;margin:0 auto;padding:40px 20px}
  h1{font-size:34px;margin:0 0 4px} h2{margin-top:36px;font-size:22px}
  .lead{color:#aab0bf;margin:0 0 24px}
  a{color:#8ab4ff}
  table{width:100%;border-collapse:collapse;margin-top:8px}
  td{padding:12px 8px;border-top:1px solid #23283a;vertical-align:top}
  .btn{display:inline-block;padding:8px 14px;border-radius:8px;background:#5b5bf0;color:#fff;text-decoration:none;font-weight:600}
  .soon{color:#8a90a2}
  ul{padding-left:20px} li{margin:4px 0}
  footer{margin-top:40px;color:#6f7588;font-size:13px}
</style></head><body><main>
<h1>Nuvio Sift</h1>
<p class="lead">Nuvio with a built-in family profanity filter, Dubtitles, and parallel streaming — by <strong>ZEKEyo</strong>. Unofficial; not made by the Nuvio team.</p>

<h2>Get Nuvio Sift</h2>
<table>
${row('Android TV / Google TV', 'Available', '<a class="btn" href="https://github.com/ZEKEyo/NuvioSift/releases/latest">Download APK</a> · <a href="https://github.com/ZEKEyo/NuvioSift#install-on-android-tv">Install guide</a>')}
${row('iPhone / iPad', 'Available', '<a class="btn" href="https://github.com/ZEKEyo/NuvioSift/releases/tag/ios-latest">Download IPA</a> · SideStore / AltStore source: <code>https://github.com/ZEKEyo/NuvioSift/releases/download/ios-latest/sidestore.json</code>')}
${row('Windows PC', 'Preview', '<a class="btn" href="https://github.com/ZEKEyo/NuvioSift/releases">Download MSI</a> (newest <code>desktop-sift-*</code> release)')}
${row('Any Nuvio or Stremio app', 'Available', `<a class="btn" href="${origin}/configure">Configure Sift Subtitles &amp; Dubtitle Hub</a>`)}
${row('Apple TV', '<span class="soon">Planned</span>', '')}
</table>

<h2>What it does</h2>
<ul>
  <li><b>Profanity filter:</b> censors profanity in any subtitle and mutes only the profanity word in the audio, recognized on-device.</li>
  <li><b>Dubtitles &amp; AI Dubtitle Hub:</b> matches English subtitles (including built-in MKV tracks and CC/SDH sources) to what an English dub actually says, generates live formatted AI dubtitles with character-name alignment, and caches completed dubtitles for instant reuse.</li>
  <li><b>Scene skipping:</b> skips nudity and sex scenes, with the dialogue you'd miss shown on screen.</li>
</ul>
<p><a href="https://github.com/ZEKEyo/NuvioSift">Source code (Android TV, iPhone and Windows)</a></p>
<footer>Nuvio Sift by ZEKEyo · Built on <a href="https://nuvio.tv">Nuvio</a> · GPL-3.0.</footer>
</main></body></html>`;
}
module.exports = { homePage };
