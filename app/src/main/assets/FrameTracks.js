((discover,rules) => {
  if (window === window.top || !window.ListeningDeskTracks || window.__listeningFramesActive) return;
  window.__listeningFramesActive = true;
  const sent = new Set();
  function collect() {
    if (sent.size >= 200) return;
    const hits = discover(rules).concat(window.__listeningRead?.() || []);
    const batch = [];
    for (const hit of hits) {
      if (!hit.url || hit.url.length > 8192 || sent.has(hit.url)) continue;
      const item = {url:hit.url, source:hit.source, mime:hit.mime, format:hit.format,
                    name:String(hit.name || '').slice(0,160)};
      batch.push(item);
      sent.add(hit.url);
      if (batch.length >= 4 || sent.size >= 200) break;
    }
    if (batch.length) window.ListeningDeskTracks.postMessage(JSON.stringify(batch));
  }
  let timer = setInterval(collect,1500);
  addEventListener('pagehide',() => clearInterval(timer));
  addEventListener('pageshow',event => {
    if (event.persisted) {clearInterval(timer);timer=setInterval(collect,1500);}
  });
})
