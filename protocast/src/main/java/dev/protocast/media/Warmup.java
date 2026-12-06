package dev.protocast.media;

import dev.protocast.http.Log;
import dev.protocast.tok.MediaToken;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Warmup {

    private static final String TAG = "warm";
    private static final Pattern URI_ATTR = Pattern.compile("URI=\"([^\"]*)\"");
    private static final Pattern BYTERANGE_ATTR = Pattern.compile("BYTERANGE=\"([^\"]*)\"");
    private static final long PLAYLIST_MAX = 4L * 1024 * 1024;
    private static final long MEDIA_MAX = 8L * 1024 * 1024;
    private static final long RANGE_MAX = 32L * 1024 * 1024;

    private final Fetcher fetcher;
    private final HlsRewriter rewriter;
    private final int segments;
    private final ExecutorService pool;
    private final Set<String> inflight = ConcurrentHashMap.newKeySet();

    public Warmup(Fetcher fetcher, HlsRewriter rewriter, int segments) {
        this.fetcher = fetcher;
        this.rewriter = rewriter;
        this.segments = Math.max(0, segments);
        this.pool = Executors.newFixedThreadPool(4, runnable -> {
            Thread t = new Thread(runnable, "warm");
            t.setDaemon(true);
            return t;
        });
    }

    public void warm(URI url, Map<String, String> headers) {
        if (url == null || segments == 0 || !rewriter.handles(url)) {
            return;
        }
        submit(url, headers == null ? Map.of() : headers, 0);
    }

    public void stop() {
        pool.shutdownNow();
    }

    static final class Item {

        private final String uri;
        private final String range;

        Item(String uri, String range) {
            this.uri = uri;
            this.range = range;
        }

        String uri() {
            return uri;
        }

        String range() {
            return range;
        }
    }

    static List<Item> items(String playlist) {
        List<Item> out = new ArrayList<>();
        String pending = null;
        for (String raw : playlist.split("\n")) {
            String line = raw.trim();
            if (line.startsWith("#EXT-X-BYTERANGE:")) {
                pending = line.substring("#EXT-X-BYTERANGE:".length()).trim();
                continue;
            }
            if (line.startsWith("#EXT-X-MAP:")) {
                Matcher uri = URI_ATTR.matcher(line);
                Matcher range = BYTERANGE_ATTR.matcher(line);
                if (uri.find()) {
                    out.add(new Item(uri.group(1), range.find() ? rangeOf(range.group(1)) : null));
                }
                continue;
            }
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            out.add(new Item(line, rangeOf(pending)));
            pending = null;
        }
        return out;
    }

    static String rangeOf(String byteRange) {
        if (byteRange == null || byteRange.isEmpty()) {
            return null;
        }
        String[] parts = byteRange.split("@");
        try {
            long length = Long.parseLong(parts[0].trim());
            long offset = parts.length > 1 ? Long.parseLong(parts[1].trim()) : 0L;
            if (length <= 0 || length > RANGE_MAX) {
                return null;
            }
            return "bytes=" + offset + "-" + (offset + length - 1);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void submit(URI url, Map<String, String> headers, int depth) {
        if (inflight.add(url.toString())) {
            pool.execute(() -> {
                try {
                    chain(url, headers, depth);
                } catch (Exception e) {
                    Log.d(TAG, "warmup stopped at " + url + ": " + e.getMessage());
                } finally {
                    inflight.remove(url.toString());
                }
            });
        }
    }

    private void chain(URI playlist, Map<String, String> headers, int depth) throws Exception {
        Fetcher.Body body = fetcher.body(playlist, headers, PLAYLIST_MAX);
        if (body == null) {
            return;
        }
        String text = new String(body.bytes(), StandardCharsets.UTF_8);
        List<MediaToken> nested = new ArrayList<>();
        List<Item> media = new ArrayList<>();
        for (Item item : items(text)) {
            MediaToken token = rewriter.tokenFor(item.uri(), playlist, headers);
            if (token == null) {
                continue;
            }
            if (rewriter.handles(token.target)) {
                nested.add(token);
            } else {
                media.add(item);
            }
        }
        if (depth == 0 && !nested.isEmpty() && media.isEmpty()) {
            submit(nested.get(0).target, nested.get(0).headers, 1);
            return;
        }
        int warm = Math.min(segments + 1, media.size());
        for (int i = 0; i < warm; i++) {
            Item item = media.get(i);
            MediaToken token = rewriter.tokenFor(item.uri(), playlist, headers);
            if (token == null) {
                continue;
            }
            pool.execute(() -> {
                try {
                    fetcher.body(token.target, token.headers, item.range(), MEDIA_MAX);
                } catch (Exception e) {
                    Log.d(TAG, "not warmed " + token.target + ": " + e.getMessage());
                }
            });
        }
    }
}
