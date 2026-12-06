package dev.protocast.http;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

public final class SocketServer implements HttpServer {

    private static final String TAG = "http";
    private static final int MAX_HEAD = 32 * 1024;

    private final Router router;
    private final int requestedPort;
    private final ExecutorService media;
    private final ExecutorService control;
    private final ExecutorService assets;
    private final ExecutorService accept;
    private volatile ServerSocket socket;
    private volatile boolean running;

    public SocketServer(int port, Router router) {
        this.router = router;
        this.requestedPort = port;
        this.media = pool("media", 16);
        this.control = pool("io", 4);
        this.assets = pool("assets", 8);
        this.accept = pool("accept", 4);
    }

    @Override
    public void start() {
        if (running) {
            return;
        }
        try {
            ServerSocket server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(requestedPort), 64);
            socket = server;
            running = true;
        } catch (IOException e) {
            throw new IllegalStateException("cannot listen on port " + requestedPort, e);
        }
        Thread loop = new Thread(this::acceptLoop, "http-accept");
        loop.setDaemon(true);
        loop.start();
        Log.i(TAG, "listening on http://127.0.0.1:" + port());
    }

    @Override
    public void stop() {
        running = false;
        ServerSocket server = socket;
        socket = null;
        if (server != null) {
            try {
                server.close();
            } catch (IOException ignored) {
            }
        }
        media.shutdownNow();
        control.shutdownNow();
        assets.shutdownNow();
        accept.shutdownNow();
        Log.i(TAG, "stopped");
    }

    @Override
    public int port() {
        ServerSocket server = socket;
        return server == null ? requestedPort : server.getLocalPort();
    }

    private void acceptLoop() {
        while (running) {
            ServerSocket server = socket;
            if (server == null) {
                return;
            }
            try {
                Socket client = server.accept();
                client.setSoTimeout(30_000);
                client.setTcpNoDelay(true);
                ExecutorService pool = assets;
                accept.execute(() -> serve(client, pool));
            } catch (SocketException closed) {
                return;
            } catch (IOException e) {
                if (running) {
                    Log.w(TAG, "accept failed: " + e.getMessage());
                }
            }
        }
    }

    private void serve(Socket client, ExecutorService fallback) {
        String method = "GET";
        String path = "/";
        InputStream in;
        OutputStream out;
        try {
            in = new BufferedInputStream(client.getInputStream(), 16 * 1024);
            out = new BufferedOutputStream(client.getOutputStream(), 16 * 1024);
        } catch (IOException e) {
            closeQuietly(client);
            return;
        }
        try {
            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) {
                closeQuietly(client);
                return;
            }
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) {
                writeStatus(out, 400, "text/plain", "bad request".getBytes(StandardCharsets.UTF_8));
                out.flush();
                closeQuietly(client);
                return;
            }
            method = parts[0].toUpperCase(Locale.ROOT);
            String target = parts[1];
            String rawQuery = null;
            int q = target.indexOf('?');
            if (q >= 0) {
                rawQuery = target.substring(q + 1);
                target = target.substring(0, q);
            }
            path = target;
            Map<String, String> headers = readHeaders(in);
            byte[] body = readBody(in, headers);
            ExecutorService pool = path.startsWith("/proxy/") || path.startsWith("/file/")
                    ? media
                    : path.startsWith("/web-receiver-io") ? control : fallback;
            final String finalMethod = method;
            final String finalPath = path;
            final String finalQuery = rawQuery;
            final byte[] finalBody = body;
            final InputStream finalIn = in;
            final OutputStream finalOut = out;
            pool.execute(() -> dispatch(client, finalMethod, finalPath, finalQuery, headers,
                    finalBody, finalOut, finalIn));
        } catch (SocketException dropped) {
            closeQuietly(client);
        } catch (IOException e) {
            Log.w(TAG, "connection dropped for " + path + ": " + e.getMessage());
            closeQuietly(client);
        }
    }

    private void dispatch(Socket client, String method, String path, String rawQuery,
                          Map<String, String> headers, byte[] body, OutputStream out,
                          InputStream in) {
        long started = System.currentTimeMillis();
        Handler handler = router.match(path);
        try {
            if (handler == null) {
                Log.w(TAG, method + " " + path + " -> 404 no route");
                writeStatus(out, 404, "text/plain", new byte[0]);
                out.flush();
                return;
            }
            Req req = new Req(method, path, headers, parseQuery(rawQuery), body);
            Res res = new Res();
            long handled = System.currentTimeMillis();
            try {
                handler.handle(req, res);
            } catch (Exception e) {
                Log.e(TAG, "handler failed for " + method + " " + path, e);
                res.status(500).text("handler failed");
            }
            long queued = handled - started;
            long upstream = System.currentTimeMillis() - handled;
            if (res.stream() != null && !"HEAD".equalsIgnoreCase(method)) {
                long sent = writeStream(out, res, method, path, queued, started);
                Log.d(TAG, method + " " + path + " -> " + res.status() + " (" + sent
                        + "b, queue " + queued + "ms, upstream " + upstream + "ms)");
                return;
            }
            byte[] payload = res.body();
            boolean empty = "HEAD".equalsIgnoreCase(method) || res.status() == 204
                    || payload.length == 0;
            writeHead(out, res.status(), res.headers(), empty ? -1 : payload.length);
            if (!empty) {
                out.write(payload);
            }
            out.flush();
            Log.d(TAG, method + " " + path + " -> " + res.status() + " (" + payload.length
                    + "b, queue " + queued + "ms, upstream " + upstream + "ms)");
        } catch (SocketException dropped) {
        } catch (IOException e) {
            Log.w(TAG, "write failed for " + path + ": " + e.getMessage());
        } finally {
            closeQuietly(client);
        }
    }

    private long writeStream(OutputStream out, Res res, String method, String path, long queued,
                             long started) throws IOException {
        long length = res.streamLength();
        writeHead(out, res.status(), res.headers(), length > 0 ? length : -1);
        long sent = 0;
        long ttfb = -1;
        try (InputStream streaming = res.stream()) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = streaming.read(buffer)) > 0) {
                if (ttfb < 0) {
                    ttfb = System.currentTimeMillis() - started;
                }
                out.write(buffer, 0, read);
                sent += read;
            }
            out.flush();
        } catch (Exception e) {
            Log.w(TAG, "stream broke for " + path + " after " + sent + "b: " + e.getMessage());
        }
        Log.d(TAG, method + " " + path + " -> " + res.status() + " (" + sent + "b, queue " + queued
                + "ms, ttfb " + ttfb + "ms, total " + (System.currentTimeMillis() - started) + "ms)");
        return sent;
    }

    private static void writeHead(OutputStream out, int status, Map<String, String> headers,
                                  long length) throws IOException {
        StringBuilder head = new StringBuilder(160);
        head.append("HTTP/1.1 ").append(status).append(' ').append(reason(status)).append("\r\n");
        for (Map.Entry<String, String> header : headers.entrySet()) {
            head.append(header.getKey()).append(": ").append(header.getValue()).append("\r\n");
        }
        if (length >= 0) {
            head.append("Content-Length: ").append(length).append("\r\n");
        }
        head.append("Connection: close\r\n\r\n");
        out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
    }

    private static void writeStatus(OutputStream out, int status, String type, byte[] body)
            throws IOException {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", type);
        writeHead(out, status, headers, body.length);
        if (body.length > 0) {
            out.write(body);
        }
    }

    private static String reason(int status) {
        switch (status) {
            case 200: return "OK";
            case 204: return "No Content";
            case 206: return "Partial Content";
            case 301: return "Moved Permanently";
            case 302: return "Found";
            case 304: return "Not Modified";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 405: return "Method Not Allowed";
            case 416: return "Range Not Satisfiable";
            case 500: return "Internal Server Error";
            case 502: return "Bad Gateway";
            case 503: return "Service Unavailable";
            default: return "OK";
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(120);
        int read;
        while ((read = in.read()) >= 0) {
            if (read == '\n') {
                break;
            }
            if (read != '\r') {
                out.write(read);
            }
            if (out.size() > MAX_HEAD) {
                throw new IOException("header line too long");
            }
        }
        if (read < 0 && out.size() == 0) {
            return null;
        }
        return out.toString("ISO-8859-1");
    }

    private static Map<String, String> readHeaders(InputStream in) throws IOException {
        Map<String, String> headers = new LinkedHashMap<>();
        while (true) {
            String line = readLine(in);
            if (line == null || line.isEmpty()) {
                return headers;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            headers.put(line.substring(0, colon).trim(), line.substring(colon + 1).trim());
        }
    }

    private static byte[] readBody(InputStream in, Map<String, String> headers) throws IOException {
        for (Map.Entry<String, String> header : headers.entrySet()) {
            if (!header.getKey().equalsIgnoreCase("content-length")) {
                continue;
            }
            long length;
            try {
                length = Long.parseLong(header.getValue().trim());
            } catch (NumberFormatException e) {
                return new byte[0];
            }
            if (length <= 0 || length > 8L * 1024 * 1024) {
                return new byte[0];
            }
            byte[] body = new byte[(int) length];
            int offset = 0;
            while (offset < body.length) {
                int read = in.read(body, offset, body.length - offset);
                if (read < 0) {
                    break;
                }
                offset += read;
            }
            return body;
        }
        return new byte[0];
    }

    private static Map<String, String> parseQuery(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            String key = eq < 0 ? pair : pair.substring(0, eq);
            String value = eq < 0 ? "" : pair.substring(eq + 1);
            try {
                out.put(URLDecoder.decode(key, StandardCharsets.UTF_8),
                        URLDecoder.decode(value, StandardCharsets.UTF_8));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return out;
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private static ExecutorService pool(String name, int threads) {
        AtomicInteger counter = new AtomicInteger();
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "http-" + name + "-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        return Executors.newFixedThreadPool(threads, factory);
    }
}
