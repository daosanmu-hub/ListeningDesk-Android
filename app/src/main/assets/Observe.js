(rules => {
  if (window.__listeningRead) return;
  const found = new Map();
  const audio = /\.(mp3|m4a|aac|wav|flac|ogg|oga|opus|weba|m3u8|mpd)$/i;
  function add(link, mime, name, format) {
    try {
      const u = new URL(link, location.href);
      if (found.size < 250 && /^https?:$/.test(u.protocol) &&
          (audio.test(u.pathname) || /^(audio\/|application\/(?:dash\+xml|(?:vnd\.apple\.|x-)?mpegurl))/i.test(mime) || format))
        found.set(u.href, {url:u.href, mime, name, format});
    } catch {}
  }
  const pageRules = rules.filter(r => (location.hostname === r.host ||
    (r.subdomains && location.hostname.endsWith('.' + r.host))) && location.pathname.startsWith(r.pagePathPrefix));
  function pointers(node, keys, parent, out) {
    if (out.length >= 100 || node == null) return;
    if (!keys.length) { if(typeof node === 'string') out.push([node,parent]); return; }
    const [key,...rest] = keys;
    if (key === '*' && Array.isArray(node)) {
      for (const item of node) pointers(item,rest,item,out);
    } else if (typeof node === 'object' && Object.prototype.hasOwnProperty.call(node,key)) {
      pointers(node[key],rest,parent,out);
    }
  }
  const keys = p => p.slice(1).split('/').map(k => k.replace(/~1/g,'/').replace(/~0/g,'~'));
  function matches(url) {
    const u = new URL(url,location.href);
    return pageRules.flatMap(r => (r.json || []).filter(j => u.hostname === j.responseHost &&
      u.pathname.startsWith(j.responsePathPrefix)));
  }
  function inspect(json, url, list) {
    // Player APIs commonly nest a file/src/url under a track. Only infer
    // audio when the value also has a recognized media extension.
    const queue=[json];
    for(let i=0;i<queue.length && i<600;i++){
      const record=queue[i];
      if(!record || typeof record!=='object')continue;
      const name=record.title || record.name || document.title;
      for(const [key,value] of Object.entries(record)){
        if(value && typeof value==='object' && queue.length<600)queue.push(value);
        if(typeof value==='string' && value.length<16384 && /^(url|src|file|audio_?url|audio|mp3|play_?url|contentUrl)$/i.test(key)){
          try{const u=new URL(value,url);if(audio.test(u.pathname))add(u.href,'',typeof name==='string'?name:document.title,'');}catch{}
        }
      }
    }
    for (const rule of list) {
      const hits = [];
      pointers(json,keys(rule.urlPointer),json,hits);
      for (const [link,parent] of hits) {
        const titles = [];
        if(rule.titlePointer) pointers(parent,keys(rule.titlePointer),parent,titles);
        add(new URL(link,url).href,'',titles[0]?.[0] || document.title,rule.format || 'AUDIO');
      }
    }
  }
  const fetch0 = window.fetch;
  if(fetch0) window.fetch = async function(...args) {
    const res = await fetch0.apply(this,args);
    try {
      const mime = res.headers.get('content-type') || '';
      add(res.url,mime,document.title,'');
      const list = matches(res.url);
      if(res.ok && (list.length || /[+/]json\b/i.test(mime)) && res.body && Number(res.headers.get('content-length')) <= 1048576) {
        const reader=res.clone().body.getReader();
        (async () => {
          const decoder=new TextDecoder(); let text='', size=0;
          try { for(;;){const {done,value}=await reader.read(); if(done) break;
            size+=value.length; if(size>1048576){void reader.cancel();return;}
            text+=decoder.decode(value,{stream:true});}
            inspect(JSON.parse(text+decoder.decode()),res.url,list);
          } catch {}
        })();
      }
    } catch {}
    return res;
  };
  const send = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.send = function(...args) {
    this.addEventListener('load', () => { try {
      if(this.status<200 || this.status>=300) return;
      add(this.responseURL,this.getResponseHeader('content-type') || '',document.title,'');
      const list=matches(this.responseURL);
      if(!list.length && !/[+/]json\b/i.test(this.getResponseHeader('content-type') || ''))return;
      if(!this.responseType || this.responseType==='text') {
        if(this.responseText.length <= 1048576) inspect(JSON.parse(this.responseText),this.responseURL,list);
      } else if(this.responseType==='json' &&
        Number(this.getResponseHeader('content-length')) <= 1048576) inspect(this.response,this.responseURL,list);
    } catch {} },{once:true});
    return send.apply(this,args);
  };
  window.__listeningRead = () => {
    for(const e of performance.getEntriesByType('resource')) add(e.name,e.contentType||'',document.title,'');
    return Array.from(found.values());
  };
})
