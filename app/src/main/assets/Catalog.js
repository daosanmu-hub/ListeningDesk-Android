(() => {
  if (window.__listeningCatalog) return;
  const extension = /\.(mp3|m4a|aac|wav|flac|ogg|oga|opus|weba|aiff|amr|m3u8|mpd)$/i;
  let page = '', entries = new Map(), tried = new Set();
  function emit(out, raw, base, name, mime = '', format = '') {
    if (!raw || typeof raw !== 'string' || out.size >= 200) return;
    try {
      const url = new URL(raw, base);
      if (!/^https?:$/.test(url.protocol) || url.username || url.password) return;
      if (extension.test(url.pathname) || /^audio\//i.test(mime) || format)
        out.set(url.href, {url:url.href,name:String(name || '').slice(0,160),mime,format});
    } catch {}
  }
  function feed(out, doc, base) {
    for (const entry of Array.from(doc.querySelectorAll('item,entry')).slice(0,200)) {
      const title = entry.querySelector('title')?.textContent;
      for (const link of entry.querySelectorAll('enclosure[url],link[rel="enclosure"][href],content[url]'))
        emit(out,link.getAttribute('url') || link.getAttribute('href'),base,title,link.getAttribute('type') || '');
    }
  }
  async function get(url) {
    const timer = new AbortController();
    const timeout = setTimeout(() => timer.abort(),8000);
    try {
      const res = await fetch(url,{signal:timer.signal});
      if (!res.ok || !res.body || Number(res.headers.get('content-length')) > 2097152) return;
      const reader=res.body.getReader(), decoder=new TextDecoder(); let size=0,body='';
      for (;;) {
        const {done,value}=await reader.read(); if(done)break;
        size+=value.length;
        if(size>2097152){void reader.cancel();return;}
        body+=decoder.decode(value,{stream:true});
      }
      return {text:body+decoder.decode(),url:res.url};
    } finally {clearTimeout(timeout);}
  }
  function readOnce(url, parse) {
    if(tried.has(url) || tried.size>=5)return;
    tried.add(url);
    const out=entries;
    get(url).then(r=>{if(r && out===entries)parse(out,r);}).catch(()=>{});
  }
  function smartEdu(out,r) {
    const list=JSON.parse(r.text);
    if(!Array.isArray(list))return;
    for (const row of list.slice(0,200)) {
      for (const item of row.ti_items || []) {
        if(!['href','href-ogg'].includes(item.ti_file_flag) || !['mp3','ogg'].includes(item.ti_format))continue;
        const src=(item.ti_storages || []).find(s=>typeof s==='string' && /^https?:\/\//i.test(s));
        if(src){emit(out,src,r.url,row.title || row.global_title?.['zh-CN'],'',item.ti_format.toUpperCase());break;}
      }
    }
  }
  function archive(out,r) {
    const data=JSON.parse(r.text);
    if(data.metadata?.mediatype!=='audio' || data.is_dark || data.metadata?.['access-restricted-item']==='true')return;
    const id=encodeURIComponent(data.metadata.identifier);
    for(const f of (data.files || []).slice(0,3000)){
      if(!f.name || f.private===true || f.private==='true' || !extension.test(f.name))continue;
      emit(out,'https://archive.org/download/'+id+'/'+f.name.split('/').map(encodeURIComponent).join('/'),r.url,f.title || f.name);
    }
  }
  function playlist(out,r){
    if(/^\s*#EXTM3U[\s\S]*^#EXT-X-/m.test(r.text))return;
    const titles=new Map();let next='';
    const lines=r.text.split(/\r?\n/).slice(0,4000);
    for(const line of lines){const m=/^Title(\d+)=(.*)/i.exec(line);if(m)titles.set(m[1],m[2]);}
    for(const raw of lines){
      const line=raw.trim(), file=/^File(\d+)=(.+)/i.exec(line);
      if(line.startsWith('#EXTINF:'))next=line.slice(line.indexOf(',')+1);
      else if(file)emit(out,file[2],r.url,titles.get(file[1]),'','AUDIO');
      else if(line && !line.startsWith('#') && !line.startsWith('[') && !/^\w+\d*=/.test(line)){
        emit(out,line,r.url,next);next='';
      }
    }
  }
  window.__listeningCatalog=()=>{
    const u=new URL(location.href);
    if(page!==u.href){page=u.href;entries=new Map();tried=new Set();}
    if(u.hostname==='archive.org' && /^\/details\/[\w.-]+\/?$/.test(u.pathname))
      readOnce('https://archive.org/metadata/'+u.pathname.split('/')[2],archive);
    const id=u.searchParams.get('contentId');
    if(u.hostname==='basic.smartedu.cn' && u.pathname.startsWith('/tchMaterial') && /^[\da-f-]{36}$/i.test(id || ''))
      readOnce('https://s-file-1.ykt.cbern.com.cn/zxx/ndrs/resources/'+id+'/relation_audios.json',smartEdu);
    if(document.contentType?.includes('xml'))feed(entries,document,u.href);
    const links=document.querySelectorAll('link[rel~="alternate"][type="application/rss+xml"],link[rel~="alternate"][type="application/atom+xml"],a[href*="librivox.org/rss/"],a[href$=".m3u" i],a[href$=".pls" i]');
    for(const l of Array.from(links).slice(0,3)){
      const href=l.href;
      if(!href)continue;
      const target=new URL(href,u);
      if(target.origin===u.origin)readOnce(target.href,/\.(m3u|pls)$/i.test(target.pathname)?playlist:
        (out,r)=>feed(out,new DOMParser().parseFromString(r.text,'application/xml'),r.url));
    }
    return Array.from(entries.values());
  };
})()
