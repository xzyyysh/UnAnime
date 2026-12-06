package dev.protocast.web;

import dev.protocast.ctl.Json;
import dev.protocast.http.Handler;
import dev.protocast.http.Req;
import dev.protocast.http.Res;
import dev.protocast.media.Mime;
import dev.protocast.tok.MediaToken;
import dev.protocast.tok.TokenStore;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class CompatibilityHandler implements Handler {

    private final TokenStore tokens;

    public CompatibilityHandler(TokenStore tokens) {
        this.tokens = tokens;
    }

    @Override
    public void handle(Req req, Res res) {
        URI url = url(req);
        if (url == null) {
            res.status(400).header("Content-Type", "application/json")
                    .text("{\"error\":\"no url\"}");
            return;
        }
        String mime = mime(req, url);
        String path = url.getPath() == null ? "" : url.getPath().toLowerCase(Locale.ROOT);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("url", url.toString());
        out.put("mime", mime);
        out.put("container", container(mime, path));
        out.put("hls", path.endsWith(".m3u8") || mime.contains("mpegurl"));
        out.put("dash", path.endsWith(".mpd") || mime.contains("dash"));
        out.put("remux", false);
        out.put("delivery", path.endsWith(".m3u8") || path.endsWith(".mpd") ? "proxy-rewritten" : "proxy");
        res.status(200).header("Content-Type", "application/json").text(Json.write(out));
    }

    private URI url(Req req) {
        String raw = req.query("url");
        if (raw == null) {
            String id = lastName(req.path);
            MediaToken token = tokens.get(id);
            return token == null ? null : token.target;
        }
        try {
            return URI.create(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private String mime(Req req, URI url) {
        String asked = req.query("mime");
        if (asked != null && !asked.isEmpty()) {
            return asked;
        }
        String id = lastName(req.path);
        MediaToken token = tokens.get(id);
        if (token != null && token.mime != null && !token.mime.isEmpty()) {
            return token.mime;
        }
        return Mime.forName(url.getPath());
    }

    private static String container(String mime, String path) {
        if (path.endsWith(".m3u8")) {
            return "hls";
        }
        if (path.endsWith(".mpd")) {
            return "dash";
        }
        int slash = mime.indexOf('/');
        String tail = slash < 0 ? mime : mime.substring(slash + 1);
        int semi = tail.indexOf(';');
        return semi < 0 ? tail : tail.substring(0, semi);
    }

    private static String lastName(String path) {
        String p = path == null ? "" : path;
        int i = p.lastIndexOf('/');
        return i < 0 ? p : p.substring(i + 1);
    }
}
