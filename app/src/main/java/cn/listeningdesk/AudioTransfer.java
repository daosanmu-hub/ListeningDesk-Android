package cn.listeningdesk;

import android.webkit.CookieManager;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

final class AudioTransfer {
    private volatile boolean cancelled;
    private volatile HttpURLConnection active;
    void cancel() {
        cancelled=true;
        HttpURLConnection c=active;
        if(c!=null) c.disconnect();
    }
    void download(URI target, String referer, String agent, File output) throws IOException {
        URI page=Media.address(referer);
        for(int redirects=0; redirects<=8; redirects++) {
            check();
            HttpURLConnection c=(HttpURLConnection)target.toURL().openConnection();
            active=c;
            try {
                check();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent",agent);
                c.setRequestProperty("Accept-Encoding","identity");
                String cookie=CookieManager.getInstance().getCookie(target.toString());
                if(cookie!=null) c.setRequestProperty("Cookie",cookie);
                if(page!=null && !(page.getScheme().equalsIgnoreCase("https") && target.getScheme().equalsIgnoreCase("http"))) {
                    String ref=Media.sameOrigin(page,target)?page.toString().split("#",2)[0]:page.getScheme()+"://"+page.getRawAuthority()+"/";
                    c.setRequestProperty("Referer",ref);
                }
                int code=c.getResponseCode();
                if(code==301||code==302||code==303||code==307||code==308) {
                    String location=c.getHeaderField("Location");
                    target=location==null?null:Media.address(target.resolve(location).toString());
                    if(target==null) throw new IOException("重定向地址无效");
                    continue;
                }
                if(code==401 || code==403)throw new IOException("站点未授权本次下载，请在原网页确认登录或下载权限（HTTP "+code+"）");
                if(code!=200) throw new IOException("下载返回 HTTP "+code);
                String mime=String.valueOf(c.getContentType()).toLowerCase(Locale.ROOT);
                if(mime.startsWith("text/") || mime.contains("json") || mime.contains("xml"))
                    throw new IOException("服务器返回了网页或文本");
                try(InputStream in=new BufferedInputStream(c.getInputStream()); OutputStream out=new FileOutputStream(output)) {
                    byte[] data=new byte[32768];
                    int first=in.read(data);
                    if(first<1) throw new IOException("音频为空");
                    String prefix=new String(data,0,Math.min(first,256),StandardCharsets.UTF_8).trim().toLowerCase(Locale.ROOT);
                    if(prefix.startsWith("<") || prefix.startsWith("{") || prefix.startsWith("#extm3u"))
                        throw new IOException("响应不是音频文件");
                    long total=first; out.write(data,0,first);
                    for(int n;(n=in.read(data))!=-1;){check();out.write(data,0,n);total+=n;}
                    check();
                    if(c.getContentLengthLong()>=0 && total!=c.getContentLengthLong()) throw new IOException("音频传输不完整");
                }
                return;
            } finally { c.disconnect(); active=null; }
        }
        throw new IOException("重定向次数过多");
    }
    private void check() throws InterruptedIOException { if(cancelled) throw new InterruptedIOException("下载已取消"); }
}
