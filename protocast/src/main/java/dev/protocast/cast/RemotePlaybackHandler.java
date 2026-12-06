package dev.protocast.cast;

import dev.protocast.http.Handler;
import dev.protocast.http.Log;
import dev.protocast.http.Req;
import dev.protocast.http.Res;

import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import dev.protocast.http.Net;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

public final class RemotePlaybackHandler implements Handler {

    private static final String TAG = "remote";
    private static final int TIME_OUT_MS = 8_000;

    private final int port;

    public RemotePlaybackHandler() {
        this(8060);
    }

    public RemotePlaybackHandler(int port) {
        this.port = port;
    }

    @Override
    public void handle(Req req, Res res) throws Exception {
        String path = req.path == null ? "" : req.path;
        String rest = path.startsWith("/remote_playback/")
                ? path.substring("/remote_playback/".length()) : path;
        int slash = rest.indexOf('/');
        if (slash <= 0) {
            res.status(400).text("expected /remote_playback/<host>/<ecp path>");
            return;
        }
        String host = rest.substring(0, slash);
        String ecp = rest.substring(slash);
        if (!isHost(host)) {
            res.status(400).text("bad host");
            return;
        }
        String query = req.query.isEmpty() ? "" : "?" + encode(req.query);
        URI target = URI.create("http://" + host + ":" + port + ecp + query);

        boolean body = req.body.length > 0 && "POST".equalsIgnoreCase(req.method);

        Net.Reply upstream;
        try {
            upstream = Net.send(req.method, target, null, body ? req.body : null);
        } catch (Exception e) {
            Log.w(TAG, "ecp call failed for " + target + ": " + e.getMessage());
            res.status(502).text("roku not reachable");
            return;
        }
        byte[] out;
        try (InputStream in = upstream.body()) {
            out = in.readAllBytes();
        }
        String type = upstream.header("content-type").isEmpty()
                ? "text/plain" : upstream.header("content-type");
        res.status(upstream.status()).header("Content-Type", type).body(out);
    }

    private static boolean isHost(String host) {
        if (host.isEmpty() || host.length() > 64) {
            return false;
        }
        String lower = host.toLowerCase(Locale.ROOT);
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '.' || c == '-' || c == ':';
            if (!ok) {
                return false;
            }
        }
        return !lower.contains("..");
    }

    private static String encode(Map<String, String> query) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : query.entrySet()) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)).append('=')
                    .append(URLEncoder.encode(e.getValue() == null ? "" : e.getValue(),
                            StandardCharsets.UTF_8));
        }
        return sb.toString();
    }
}
