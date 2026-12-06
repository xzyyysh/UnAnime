package dev.protocast.media;

import dev.protocast.http.Handler;
import dev.protocast.http.Req;
import dev.protocast.http.Res;
import dev.protocast.tok.MediaToken;
import dev.protocast.tok.TokenStore;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import dev.protocast.http.Net;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

public final class ProxyHandler implements Handler {

    private static final long PLAYLIST_TTL_MS = 2_000L;
    private static final long PLAYLIST_MAX_BYTES = 4L * 1024 * 1024;
    private static final long CACHE_MAX_BYTES = 8L * 1024 * 1024;

    private final TokenStore tokens;
    private final PlaylistRewriter rewriter;
    private final Fetcher fetcher;
    private final java.util.List<SegmentDecoder> decoders = new java.util.concurrent.CopyOnWriteArrayList<>();

    public ProxyHandler(TokenStore tokens, PlaylistRewriter rewriter) {
        this(tokens, rewriter, new Fetcher(new MediaCache(MediaCache.DEFAULT_BYTES)));
    }

    public ProxyHandler(TokenStore tokens, PlaylistRewriter rewriter, Fetcher fetcher) {
        this.tokens = tokens;
        this.rewriter = rewriter;
        this.fetcher = fetcher;
    }

    public Fetcher fetcher() {
        return fetcher;
    }

    public ProxyHandler decoder(SegmentDecoder decoder) {
        if (decoder != null) {
            decoders.add(decoder);
        }
        return this;
    }

    @Override
    public void handle(Req req, Res res) throws Exception {
        String id = segment(req.path, 2);
        MediaToken token = tokens.get(id);
        if (token == null) {
            res.status(503).text("no token");
            return;
        }
        if ("OPTIONS".equalsIgnoreCase(req.method)) {
            res.status(204);
            return;
        }
        boolean head = "HEAD".equalsIgnoreCase(req.method);
        if (!head && !"GET".equalsIgnoreCase(req.method)) {
            res.status(405).text("method not allowed");
            return;
        }

        URI target = token.resolved != null ? token.resolved
                : token.base ? baseTarget(token, req) : withQuery(token.target, req.query);
        String range = req.header("Range");
        String type2 = mimeOf(target);
        String key = MediaCache.key(target, range, token.headers);
        String rewrittenKey = key + "|rewritten";
        boolean playlistHint = rewriter.handles(target);

        if (!head) {
            MediaCache.Entry hit = fetcher.cache().get(playlistHint ? rewrittenKey : key);
            if (hit != null && (!playlistHint || hit.age() < PLAYLIST_TTL_MS)) {
                serve(res, hit);
                return;
            }
        }

        if (!head && (range == null || range.isEmpty()) && playlistHint) {
            Fetcher.Body body;
            try {
                body = fetcher.body(target, token.headers, PLAYLIST_MAX_BYTES);
            } catch (Exception e) {
                res.status(502).text("upstream failed");
                return;
            }
            if (body == null) {
                res.status(502).text("playlist is too large");
                return;
            }
            if (body.status() >= 400) {
                res.status(body.status()).text("upstream " + body.status());
                return;
            }
            byte[] out = rewriter.rewrite(new String(body.bytes(), StandardCharsets.UTF_8), target,
                    token.headers).getBytes(StandardCharsets.UTF_8);
            MediaCache.Entry entry = new MediaCache.Entry(body.status(), type2, "", out);
            fetcher.cache().put(rewrittenKey, entry);
            serve(res, entry);
            return;
        }

        Net.Reply upstream;
        try {
            upstream = fetcher.stream(target, token.headers, range, head);
        } catch (Exception e) {
            res.status(502).text("upstream failed");
            return;
        }
        if (upstream.uri() != null && !upstream.uri().equals(target)) {
            token.resolved = upstream.uri();
        }

        String type = Fetcher.first(upstream, "content-type");
        boolean playlist = playlistHint || type.toLowerCase(Locale.ROOT).contains("mpegurl");
        int status = upstream.status();
        String contentRange = Fetcher.first(upstream, "content-range");

        if (playlist && !head) {
            byte[] raw;
            try (InputStream in = upstream.body()) {
                raw = in.readAllBytes();
            }
            byte[] plain = Fetcher.decode(raw, Fetcher.first(upstream, "content-encoding"));
            byte[] out = rewriter.rewrite(new String(plain, StandardCharsets.UTF_8), target, token.headers)
                    .getBytes(StandardCharsets.UTF_8);
            MediaCache.Entry entry = new MediaCache.Entry(status, type2, "", out);
            fetcher.cache().put(rewrittenKey, entry);
            serve(res, entry);
            return;
        }

        if (head) {
            try (InputStream in = upstream.body()) {
                in.readAllBytes();
            }
            res.status(status);
            res.header("Accept-Ranges", "bytes");
            if (!type.isEmpty()) {
                res.header("Content-Type", type);
            }
            if (!contentRange.isEmpty()) {
                res.header("Content-Range", contentRange);
            }
            return;
        }

        res.status(status);
        res.header("Accept-Ranges", "bytes");
        if (!type.isEmpty()) {
            res.header("Content-Type", type);
        }
        if (!contentRange.isEmpty()) {
            res.header("Content-Range", contentRange);
        }

        if (Fetcher.first(upstream, "content-encoding").toLowerCase(Locale.ROOT).contains("gzip")) {
            byte[] plain;
            try (InputStream in = upstream.body()) {
                plain = Fetcher.decode(in.readAllBytes(), "gzip");
            }
            fetcher.cache().put(key, new MediaCache.Entry(status, type, contentRange, plain));
            res.stream(new ByteArrayInputStream(plain), plain.length);
            return;
        }

        long size = length(upstream);
        if (size < 0) {
            res.header("Transfer-Encoding", "chunked");
        }
        if (!decoders.isEmpty() && size >= 0 && size <= CACHE_MAX_BYTES) {
            byte[] raw;
            try (InputStream in = upstream.body()) {
                raw = in.readAllBytes();
            }
            byte[] body = decoded(target, raw);
            if (body != raw) {
                fetcher.cache().put(key, new MediaCache.Entry(status, type, contentRange, body));
            }
            res.stream(new ByteArrayInputStream(body), body.length);
            return;
        }
        InputStream body = size >= 0 && size <= CACHE_MAX_BYTES
                ? fetcher.tee(upstream.body(), status, type, contentRange, CACHE_MAX_BYTES, key)
                : upstream.body();
        res.stream(body, size);
    }

    byte[] decoded(URI target, byte[] raw) {
        for (SegmentDecoder decoder : decoders) {
            try {
                byte[] head = raw.length > 16 ? java.util.Arrays.copyOf(raw, 16) : raw;
                if (decoder.handles(target, head)) {
                    return decoder.decode(raw);
                }
            } catch (RuntimeException ignored) {
                continue;
            }
        }
        return raw;
    }

    static String mimeOf(URI target) {
        String path = target.getPath() == null ? "" : target.getPath().toLowerCase(Locale.ROOT);
        return path.endsWith(".mpd") ? DashRewriter.MIME_MPD : HlsRewriter.MIME_PLAYLIST;
    }

    static URI baseTarget(MediaToken token, Req req) {
        String rest = rest(req.path, token.id);
        if (rest.isEmpty()) {
            return token.target;
        }
        try {
            return token.target.resolve(rest);
        } catch (IllegalArgumentException e) {
            return token.target;
        }
    }

    static String rest(String path, String id) {
        String marker = "/" + id;
        String p = path == null ? "" : path;
        int at = p.indexOf(marker);
        if (at < 0) {
            return "";
        }
        String rest = p.substring(at + marker.length());
        while (rest.startsWith("/")) {
            rest = rest.substring(1);
        }
        return rest;
    }

    private static void serve(Res res, MediaCache.Entry entry) {
        res.status(entry.status);
        if (!entry.type.isEmpty()) {
            res.header("Content-Type", entry.type);
        }
        if (!entry.contentRange.isEmpty()) {
            res.header("Content-Range", entry.contentRange);
        }
        res.header("Accept-Ranges", "bytes");
        res.body(entry.body);
    }

    private static long length(Net.Reply res) {
        try {
            String raw = Fetcher.first(res, "content-length");
            return raw.isEmpty() ? -1 : Long.parseLong(raw);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static URI withQuery(URI target, Map<String, String> query) {
        if (query == null || query.isEmpty() || target.getQuery() != null) {
            return target;
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : query.entrySet()) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return URI.create(target.toString() + (target.toString().contains("?") ? "&" : "?") + sb);
    }

    static byte[] decompress(byte[] body, String encoding) {
        return Fetcher.decode(body, encoding);
    }

    static String segment(String path, int index) {
        String[] parts = path.split("/");
        return parts.length > index ? parts[index] : null;
    }
}
