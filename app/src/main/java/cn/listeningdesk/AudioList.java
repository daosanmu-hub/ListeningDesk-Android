package cn.listeningdesk;

import org.xmlpull.v1.XmlPullParserFactory;
import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Read a playlist the user opened, including feeds handed off by WebView as downloads. */
final class AudioList {
    static boolean accepts(URI u, String mime) {
        String path=u.getPath().toLowerCase(Locale.ROOT);
        return path.endsWith(".rss") || path.endsWith(".atom") || path.endsWith(".xml") || path.endsWith("/feed") ||
            path.endsWith("/rss") || path.endsWith(".m3u") || path.endsWith(".pls") ||
            (u.getHost().equalsIgnoreCase("librivox.org") && path.startsWith("/rss/")) ||
            (u.getHost().equalsIgnoreCase("learningenglish.voanews.com") && path.equals("/podcast/")) ||
            mime.contains("rss+xml") || mime.contains("atom+xml") || mime.contains("scpls");
    }
    static JSONArray read(URI u,String agent)throws Exception{
        HttpURLConnection c=(HttpURLConnection)u.toURL().openConnection();
        c.setRequestProperty("User-Agent",agent);c.setConnectTimeout(8000);c.setReadTimeout(8000);
        try {
            if(c.getResponseCode()!=200)throw new IOException("列表无法读取");
            byte[] data;
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] bytes=new byte[8192];for(int n;(n=in.read(bytes))!=-1;){
                    if(out.size()+n>2097152)throw new IOException("列表过大");
                    out.write(bytes,0,n);
                }data=out.toByteArray();
            }
            return parse(data,c.getURL().toURI());
        }finally{c.disconnect();}
    }
    static JSONArray parse(byte[] data,URI base)throws Exception{
        String text=new String(data,StandardCharsets.UTF_8).replaceFirst("^\uFEFF","").trim();
        JSONArray hits=new JSONArray();
        if(text.startsWith("<")){
            if(text.toUpperCase(Locale.ROOT).contains("<!DOCTYPE"))return hits;
            XmlPullParser xml=XmlPullParserFactory.newInstance().newPullParser();
            xml.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,true);
            xml.setInput(new ByteArrayInputStream(data),null);
            int entry=-1;String title="";List<String[]> links=new ArrayList<>();
            for(int event=xml.getEventType();event!=XmlPullParser.END_DOCUMENT && hits.length()<200;event=xml.next()){
                String key=xml.getName();
                if(event==XmlPullParser.START_TAG){
                    if("item".equals(key)||"entry".equals(key)){entry=xml.getDepth();title="";links.clear();}
                    else if(entry>=0 && "title".equals(key) && xml.getDepth()==entry+1)title=xml.nextText();
                    else if(entry>=0 && links.size()<20 && ("enclosure".equals(key) ||
                        ("link".equals(key)&&"enclosure".equals(xml.getAttributeValue(null,"rel"))) ||
                        ("content".equals(key)&&"http://search.yahoo.com/mrss/".equals(xml.getNamespace())))){
                        String raw=xml.getAttributeValue(null,"link".equals(key)?"href":"url");
                        links.add(new String[]{raw,xml.getAttributeValue(null,"type")});
                    }
                }else if(event==XmlPullParser.END_TAG && entry==xml.getDepth()){
                    for(String[] link:links)add(hits,base,link[0],link[1],title,false);
                    entry=-1;
                }
            }
        }else{
            if(text.startsWith("#EXTM3U") && text.contains("#EXT-X-")){
                hits.put(new JSONObject().put("url",base.toString()).put("format","HLS"));
                return hits;
            }
            Properties pls=new Properties();
            if(text.toLowerCase(Locale.ROOT).startsWith("[playlist]")){
                pls.load(new StringReader(text));
                for(int n=1;n<=200;n++)add(hits,base,pls.getProperty("File"+n),"",pls.getProperty("Title"+n,""),true);
            }else{
                String title="";
                for(String raw:text.split("\\r?\\n")){
                    String line=raw.trim();
                    if(line.startsWith("#EXTINF:"))title=line.substring(line.indexOf(',')+1);
                    else if(!line.isEmpty()&&!line.startsWith("#")){add(hits,base,line,"",title,false);title="";}
                    if(hits.length()>=200)break;
                }
            }
        }
        return hits;
    }
    private static void add(JSONArray hits,URI base,String raw,String mime,String title,boolean radio)throws Exception{
        if(raw==null || raw.isEmpty() || hits.length()>=200)return;
        URI u;
        try{u=Media.address(base.resolve(raw).toString());}catch(IllegalArgumentException e){return;}
        if(u==null)return;
        String fmt=Media.format(u,mime==null?"":mime);
        if(fmt.isEmpty()&&!radio)return;
        hits.put(new JSONObject().put("url",u.toString()).put("name",title).put("format",fmt.isEmpty()?"AUDIO":fmt));
    }
}
