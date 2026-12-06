package dev.protocast.web;

import dev.protocast.http.Handler;
import dev.protocast.http.Req;
import dev.protocast.http.Res;
import dev.protocast.media.Mime;

import java.io.InputStream;
import java.util.Arrays;

public final class StaticHandler implements Handler {

    private final String classpathRoot;
    private final String urlPrefix;

    public StaticHandler(String classpathRoot, String urlPrefix) {
        this.classpathRoot = classpathRoot.endsWith("/") ? classpathRoot : classpathRoot + "/";
        this.urlPrefix = urlPrefix.endsWith("/") ? urlPrefix : urlPrefix + "/";
    }

    @Override
    public void handle(Req req, Res res) throws Exception {
        String name = fileName(req.path);
        if (name == null) {
            res.status(404).text("not found");
            return;
        }
        try (InputStream in = StaticHandler.class.getResourceAsStream(classpathRoot + name)) {
            if (in == null) {
                res.status(404).text("not found");
                return;
            }
            byte[] body = in.readAllBytes();
            String etag = etag(body);
            if (etag.equals(req.header("If-None-Match"))) {
                res.status(304).header("ETag", etag);
                return;
            }
            boolean entry = name.endsWith("index.html");
            res.status(200)
                    .header("Content-Type", Mime.forName(name))
                    .header("ETag", etag)
                    .header("Cache-Control", entry ? "no-cache" : "public, max-age=86400")
                    .body(body);
        }
    }

    static String etag(byte[] body) {
        return "\"" + Integer.toHexString(Arrays.hashCode(body)) + "-" + body.length + "\"";
    }

    String fileName(String path) {
        String p = path == null ? "" : path;
        if (!p.startsWith(urlPrefix)) {
            return null;
        }
        String rest = p.substring(urlPrefix.length());
        if (rest.isEmpty()) {
            rest = "index.html";
        }
        if (rest.contains("..") || rest.startsWith("/")) {
            return null;
        }
        return rest;
    }
}
