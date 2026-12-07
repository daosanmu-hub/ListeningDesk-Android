(rules => {
  const hits = [];
  const visited = new Set();
  function inspect(doc, depth) {
    if (!doc || depth > 3 || visited.has(doc) || visited.size >= 20) return;
    visited.add(doc);
    const title = doc.title || document.title;
    function emit(value, source, mime = '', duration = null, name = title, format = '') {
      if (!value || typeof value !== 'string' || hits.length >= 160) return;
      try {
        const url = new URL(value, doc.baseURI);
        if (url.protocol === 'http:' || url.protocol === 'https:') {
          hits.push({ url: url.href, source, mime, duration, name, format, page: doc.URL });
        }
      } catch {}
    }
    for (const node of doc.querySelectorAll('link[rel~="preload"][as="audio"][href], [data-audio-url], [data-mp3]')) {
      emit(node.getAttribute('data-audio-url') || node.getAttribute('data-mp3') || node.getAttribute('href'),
           '页面音频资源', node.type || '', null, title, 'AUDIO');
    }
    for (const script of Array.from(doc.querySelectorAll('script[type="application/ld+json"]')).slice(0,24)) {
      const raw = script.textContent;
      if (!raw || raw.length > 262144) continue;
      try {
        const queue = [JSON.parse(raw)];
        for (let k = 0; k < queue.length && k < 256; k++) {
          const item = queue[k];
          if (!item || typeof item !== 'object') continue;
          if ([].concat(item['@type'] || []).some(t => typeof t === 'string' && /(?:^|\/)AudioObject$/.test(t))) {
            emit(item.contentUrl,'结构化音频',item.encodingFormat || '',null,item.name || title,'AUDIO');
          }
          for (const child of Object.values(item)) {
            if (queue.length >= 256) break;
            if (child && typeof child === 'object') queue.push(child);
          }
        }
      } catch {}
    }
    for (const media of doc.querySelectorAll('audio,video')) {
      const source = media.tagName === 'AUDIO' ? '音频播放器' : '媒体播放器';
      const duration = Number.isFinite(media.duration) ? media.duration : null;
      emit(media.currentSrc || media.getAttribute('src'), source, '', duration);
      for (const node of media.querySelectorAll('source[src]')) {
        emit(node.getAttribute('src'), source, node.type, duration);
      }
    }
    for (const node of doc.querySelectorAll('meta[property="og:audio"],meta[property="og:audio:url"],meta[property="og:audio:secure_url"],meta[name="twitter:player:stream"],link[rel="enclosure"]')) {
      const prop=node.getAttribute('property') || '';
      emit(node.content || node.getAttribute('href'), '页面元数据', node.type,null,title,prop.startsWith('og:audio')?'AUDIO':'');
    }
    for (const node of doc.querySelectorAll('a[href]')) {
      if (/\.(mp3|m4a|aac|wav|flac|ogg|oga|opus|weba|m3u8|mpd)(?:$|[?#])/i.test(node.href)) {
        emit(node.href, '页面链接', '', null, node.textContent.trim() || title);
      } else {
        const label=(node.getAttribute('download') || node.textContent || '').trim();
        const suffix=/\.(mp3|m4a|aac|wav|flac|ogg|opus)$/i.exec(label);
        if(suffix)emit(node.href,'音频下载入口','',null,label,suffix[1].toUpperCase());
        try{
          const file=decodeURIComponent(new URL(node.href,doc.baseURI).pathname.split('/').pop());
          if(/\.zip$/i.test(file) && /听力|音频|朗读|listening|audio/i.test(file+' '+label))
            emit(node.href,'听力资源包','',null,file.replace(/\.zip$/i,''),'ZIP');
        }catch{}
      }
    }
    for (const rule of rules) {
      const host = doc.location.hostname.toLowerCase();
      if (!(host === rule.host || (rule.subdomains && host.endsWith('.' + rule.host)))) continue;
      if (!doc.location.pathname.startsWith(rule.pagePathPrefix)) continue;
      let name = title;
      try { if (rule.titleSelector) name = doc.querySelector(rule.titleSelector)?.textContent.trim() || title; } catch {}
      for (const entry of rule.dom) {
        try {
          for (const node of doc.querySelectorAll(entry.selector)) {
            const raw=node.getAttribute(entry.attribute);
            let label=node.textContent?.trim() || name;
            if(entry.format==='ZIP' && raw){
              try{label=decodeURIComponent(new URL(raw,doc.baseURI).pathname.split('/').pop()).replace(/\.zip$/i,'') || label;}catch{}
            }
            emit(raw, rule.name, node.getAttribute('type') || '', null, label, entry.format);
          }
        } catch {}
      }
    }
    for (const frame of doc.querySelectorAll('iframe,frame')) {
      try { inspect(frame.contentDocument, depth + 1); } catch {}
    }
  }
  inspect(document, 0);
  return hits;
})
