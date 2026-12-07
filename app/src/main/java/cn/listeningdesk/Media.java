package cn.listeningdesk;

import java.net.URI;
import java.util.Locale;

final class Media {
    static boolean miniProgram(String raw) {
        if(raw==null || raw.length()>16384)return false;
        String text=raw.trim();
        if(text.startsWith("#小程序://") && text.length()>"#小程序://".length())return true;
        try{
            URI u=new URI(text);
            if(u.getUserInfo()!=null || u.getPort()!=-1 || u.getHost()==null || u.getPath()==null)return false;
            if("weixin".equalsIgnoreCase(u.getScheme()))return "dl".equalsIgnoreCase(u.getHost())
                && ("/business/".equals(u.getPath()) || "/business".equals(u.getPath())) && u.getRawQuery()!=null;
            return "https".equalsIgnoreCase(u.getScheme()) && u.getPath().length()>1 &&
                ("wxaurl.cn".equalsIgnoreCase(u.getHost()) || "wxmpurl.cn".equalsIgnoreCase(u.getHost()));
        }catch(Exception ignored){return false;}
    }
    static URI address(String raw) {
        if (raw == null || raw.length() > 16384) return null;
        try {
            URI u = new URI(raw.trim());
            if (u.getHost() != null && u.getUserInfo() == null &&
                ("https".equalsIgnoreCase(u.getScheme()) || "http".equalsIgnoreCase(u.getScheme()))) return u;
        } catch (Exception ignored) {}
        return null;
    }
    static String format(URI uri, String mime) {
        String path = uri.getPath().toLowerCase(Locale.ROOT);
        String type = mime.split(";",2)[0].trim().toLowerCase(Locale.ROOT);
        if (path.endsWith(".m3u8") || type.contains("mpegurl")) return "HLS";
        if (path.endsWith(".mpd") || type.equals("application/dash+xml")) return "DASH";
        for (String ext : new String[]{"mp3","m4a","aac","wav","flac","ogg","oga","opus","weba","aiff","amr"})
            if (path.endsWith("."+ext)) return ext.toUpperCase(Locale.ROOT);
        if (!type.startsWith("audio/")) return "";
        switch(type) {
            case "audio/mpeg": return "MP3";
            case "audio/mp4": case "audio/x-m4a": return "M4A";
            case "audio/x-wav": case "audio/wav": return "WAV";
            case "audio/ogg": return "OGG";
            case "audio/flac": return "FLAC";
            case "audio/aac": return "AAC";
            default: return "AUDIO";
        }
    }
    static boolean stream(String format) { return format.equals("HLS") || format.equals("DASH"); }
    static boolean sameOrigin(URI a, URI b) {
        return a.getScheme().equalsIgnoreCase(b.getScheme()) && a.getHost().equalsIgnoreCase(b.getHost())
            && port(a) == port(b);
    }
    private static int port(URI u) { return u.getPort() >= 0 ? u.getPort() : ("https".equalsIgnoreCase(u.getScheme()) ? 443 : 80); }
}
