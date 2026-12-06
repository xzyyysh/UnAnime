package dev.protocast.media;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;
import dev.protocast.http.Net;

public final class Fetcher {

    public static final int CONNECT_MS = 5_000;
    public static final int REQUEST_MS = 15_000;
    public static final int ATTEMPTS = 2;

    private final MediaCache cache;

    public Fetcher(MediaCache cache) {
        this.cache = cache;
    }

    public MediaCache cache() {
        return cache;
    }

    public static final class Body {

        private final int status;
        private final String type;
        private final String contentRange;
        private final byte[] bytes;

        public Body(int status, String type, String contentRange, byte[] bytes) {
            this.status = status;
            this.type = type;
            this.contentRange = contentRange;
            this.bytes = bytes;
        }

        public int status() {
            return status;
        }

        public String type() {
            return type;
        }

        public String contentRange() {
            return contentRange;
        }

        public byte[] bytes() {
            return bytes;
        }
    }

    public Net.Reply stream(URI target, Map<String, String> headers, String range, boolean head)
            throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            try {
                Net.Reply reply = Net.send(head ? "HEAD" : "GET", target,
                        filter(headers, range), null);
                if (reply.status() >= 500 && attempt + 1 < ATTEMPTS) {
                    reply.close();
                    pause(attempt);
                    continue;
                }
                return reply;
            } catch (IOException e) {
                last = e;
                pause(attempt);
            }
        }
        throw last == null ? new IOException("upstream failed") : last;
    }

    public Body body(URI target, Map<String, String> headers, long limit) throws IOException {
        return body(target, headers, null, limit);
    }

    public Body body(URI target, Map<String, String> headers, String range, long limit)
            throws IOException {
        String key = MediaCache.key(target, range, headers);
        MediaCache.Entry hit = cache.get(key);
        if (hit != null) {
            return new Body(hit.status, hit.type, hit.contentRange, hit.body);
        }
        Net.Reply res = stream(target, headers, range, false);
        try (InputStream in = res.body()) {
            byte[] raw = read(in, limit);
            if (raw == null) {
                return null;
            }
            byte[] plain = decode(raw, first(res, "content-encoding"));
            Body body = new Body(res.status(), res.header("content-type"),
                    res.header("content-range"), plain);
            cache.put(key, new MediaCache.Entry(body.status(), body.type(), body.contentRange(),
                    body.bytes()));
            return body;
        }
    }

    public InputStream tee(InputStream in, int status, String type, String contentRange, long limit,
                           String key) {
        return new CachingStream(in, limit, bytes -> cache.put(key,
                new MediaCache.Entry(status, type, contentRange, bytes)));
    }

    static byte[] read(InputStream in, long limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(8_192);
        byte[] buf = new byte[16 * 1024];
        long total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > limit) {
                return null;
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    static byte[] decode(byte[] body, String encoding) {
        if (encoding == null || !encoding.toLowerCase(Locale.ROOT).contains("gzip")) {
            return body;
        }
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(body))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(body.length * 4);
            in.transferTo(out);
            return out.toByteArray();
        } catch (Exception e) {
            return body;
        }
    }

    private static Map<String, String> filter(Map<String, String> headers, String range) {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        if (headers != null) {
            for (Map.Entry<String, String> header : headers.entrySet()) {
                if (!isHopHeader(header.getKey())) {
                    out.put(header.getKey(), header.getValue());
                }
            }
        }
        if (range != null && !range.isEmpty()) {
            out.put("Range", range);
        }
        return out;
    }

    static boolean isHopHeader(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.equals("host") || n.equals("content-length") || n.equals("connection")
                || n.equals("accept-encoding");
    }

    static String first(Net.Reply res, String name) {
        return res.header(name);
    }

    private static void pause(int attempt) {
        try {
            Thread.sleep(120L * (attempt + 1));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static final class CachingStream extends InputStream {

        private final InputStream in;
        private final ByteArrayOutputStream seen = new ByteArrayOutputStream(32 * 1024);
        private final long limit;
        private final Consumer<byte[]> done;
        private boolean eof;
        private boolean big;

        CachingStream(InputStream in, long limit, Consumer<byte[]> done) {
            this.in = in;
            this.limit = limit;
            this.done = done;
        }

        @Override
        public int read() throws IOException {
            int b = in.read();
            if (b < 0) {
                eof = true;
            } else {
                collect(new byte[] {(byte) b}, 1);
            }
            return b;
        }

        @Override
        public int read(byte[] buf, int off, int len) throws IOException {
            int n = in.read(buf, off, len);
            if (n < 0) {
                eof = true;
            } else {
                collect(buf, n);
            }
            return n;
        }

        private void collect(byte[] buf, int n) {
            if (big) {
                return;
            }
            if (seen.size() + n > limit) {
                big = true;
                seen.reset();
                return;
            }
            seen.write(buf, 0, n);
        }

        @Override
        public void close() throws IOException {
            try {
                if (eof && !big && seen.size() > 0) {
                    done.accept(seen.toByteArray());
                }
            } finally {
                in.close();
            }
        }
    }
}
