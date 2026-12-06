package dev.protocast.http;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class Net {

    public static final int CONNECT_MS = 5_000;
    public static final int READ_MS = 15_000;
    private static final int MAX_REDIRECTS = 6;
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/143.0.0.0 Mobile Safari/537.36";

    private Net() {
    }

    public static final class Reply implements Closeable {

        private final int status;
        private final URI uri;
        private final Map<String, List<String>> headers;
        private final InputStream body;

        Reply(int status, URI uri, Map<String, List<String>> headers, InputStream body) {
            this.status = status;
            this.uri = uri;
            this.headers = headers;
            this.body = body;
        }

        public int status() {
            return status;
        }

        public URI uri() {
            return uri;
        }

        public InputStream body() {
            return body;
        }

        public Map<String, List<String>> headers() {
            return headers;
        }

        public String header(String name) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
                    List<String> values = entry.getValue();
                    return values == null || values.isEmpty() ? "" : values.get(0);
                }
            }
            return "";
        }

        public byte[] bytes() throws IOException {
            return readAll(body);
        }

        @Override
        public void close() {
            try {
                if (body != null) {
                    body.close();
                }
            } catch (IOException ignored) {
            }
        }
    }

    public static Reply send(String method, URI target, Map<String, String> headers, byte[] body)
            throws IOException {
        URI current = target;
        String verb = method == null ? "GET" : method.toUpperCase(Locale.ROOT);
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current.toString()).openConnection();
            conn.setConnectTimeout(CONNECT_MS);
            conn.setReadTimeout(READ_MS);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod(verb);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            if (headers != null) {
                for (Map.Entry<String, String> header : headers.entrySet()) {
                    if (header.getKey() == null || header.getValue() == null) {
                        continue;
                    }
                    conn.setRequestProperty(header.getKey(), header.getValue());
                }
            }
            if (body != null && body.length > 0) {
                conn.setDoOutput(true);
                try (OutputStream out = conn.getOutputStream()) {
                    out.write(body);
                }
            }
            int status = conn.getResponseCode();
            String location = conn.getHeaderField("Location");
            boolean redirect = status == 301 || status == 302 || status == 303 || status == 307
                    || status == 308;
            if (redirect && location != null && !location.isEmpty()) {
                current = current.resolve(location);
                if (status == 303 || ((status == 301 || status == 302)
                        && !"GET".equals(verb) && !"HEAD".equals(verb))) {
                    verb = "GET";
                }
                conn.disconnect();
                continue;
            }
            InputStream stream;
            try {
                stream = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
            } catch (IOException error) {
                stream = conn.getErrorStream();
                if (stream == null) {
                    conn.disconnect();
                    throw error;
                }
            }
            return new Reply(status, current, headersOf(conn), stream);
        }
        throw new IOException("too many redirects for " + target);
    }

    public static byte[] readAll(InputStream in) throws IOException {
        if (in == null) {
            return new byte[0];
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(8_192);
        byte[] buffer = new byte[16 * 1024];
        int read;
        while ((read = in.read(buffer)) > 0) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static Map<String, List<String>> headersOf(HttpURLConnection conn) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : conn.getHeaderFields().entrySet()) {
            String key = entry.getKey();
            if (key == null) {
                continue;
            }
            out.put(key, new ArrayList<>(entry.getValue()));
        }
        return out;
    }
}
