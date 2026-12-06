package dev.protocast.media;

import java.util.Locale;

public final class Mime {

    private Mime() { }

    public static String forName(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        String ext = dot < 0 ? "" : n.substring(dot + 1);
        switch (ext) {
            case "html":
            case "htm": return "text/html; charset=utf-8";
            case "js": return "text/javascript; charset=utf-8";
            case "css": return "text/css; charset=utf-8";
            case "txt": return "text/plain; charset=utf-8";
            case "json":
            case "map": return "application/json";
            case "gif": return "image/gif";
            case "svg": return "image/svg+xml";
            case "ico": return "image/x-icon";
            case "woff2": return "font/woff2";
            case "srt": return "text/srt";
            case "vtt": return "text/vtt";
            case "mkv": return "video/x-mkv";
            case "ts": return "video/mp2t";
            case "mpd": return "application/dash+xml";
            case "m3u8": return HlsRewriter.MIME_PLAYLIST;
            case "mp4": return "video/mp4";
            case "m4s": return "video/iso.segment";
            case "webm": return "video/webm";
            case "jpg":
            case "jpeg": return "image/jpeg";
            case "png": return "image/png";
            default: return ext.isEmpty() ? "application/octet-stream" : "video/" + ext;
        }
    }
}
