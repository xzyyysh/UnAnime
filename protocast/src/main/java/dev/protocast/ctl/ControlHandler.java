package dev.protocast.ctl;

import dev.protocast.http.Handler;
import dev.protocast.http.Log;
import dev.protocast.http.Req;
import dev.protocast.http.Res;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class ControlHandler implements Handler {

    private static final String TAG = "ctl";
    private static final long PENDING_MS = 120_000L;
    private static final String CONNECT_GIF = "/receiver/connect.gif";
    private static final String DISCOVER_GIF = "/receiver/discover.gif";
    private static final String ICON = "/receiver/android_logo.png";

    private final ReceiverSession session;
    private final PollChannel channel;
    private final Sink sink;
    private final String deviceId;
    private final String label;
    private final int pollMs;
    private final Map<String, Long> pending = new ConcurrentHashMap<>();

    public ControlHandler(ReceiverSession session, PollChannel channel, Sink sink,
                          String deviceId, String label, int pollMs) {
        this.session = session;
        this.channel = channel;
        this.sink = sink;
        this.deviceId = deviceId;
        this.label = label;
        this.pollMs = pollMs;
    }

    public boolean expects(String tvId) {
        Long until = tvId == null ? null : pending.get(tvId);
        if (until == null) {
            return false;
        }
        if (System.currentTimeMillis() > until) {
            pending.remove(tvId);
            return false;
        }
        return true;
    }

    @Override
    public void handle(Req req, Res res) throws Exception {
        String cmd = lastSegment(req.path);
        String clientId = req.header("Client-Id");
        long now = System.currentTimeMillis();

        switch (cmd) {
            case "debug.js":
                res.status(200)
                        .header("Content-Type", "text/javascript")
                        .header("Cache-Control", "no-cache")
                        .text("function ibDebug() { window.logger.logType = 'off';}\n");
                return;
            case "icon.png":
                asset(res, ICON, "image/png");
                return;
            case "cast2tv.gif":
                cast2tv(req, res, now);
                return;
            case "get-headers":
                Log.d(TAG, "receiver headers " + req.headers);
                res.status(204);
                return;
            case "request-connection":
                requestConnection(req, res, now);
                return;
            case "connect":
            case "longPoll":
                poll(req, res, clientId, now, "connect".equals(cmd));
                return;
            default:
                event(req, res, cmd, clientId);
        }
    }

    private void cast2tv(Req req, Res res, long now) {
        String tvId = req.query("deviceId");
        String tvLabel = req.query("label");
        String tvIcon = req.query("icon");
        if (tvId != null && !tvId.isEmpty()) {
            sink.onTvConnected(tvId, tvLabel == null ? tvId : tvLabel, tvIcon == null ? "" : tvIcon,
                    "", false);
        }
        boolean ready = expect(tvId, now);
        asset(res, ready ? CONNECT_GIF : DISCOVER_GIF, "image/gif");
        if (ready) {
            pending.remove(tvId);
            Log.i(TAG, "handed the connect beacon to " + tvId);
        }
    }

    private boolean expect(String tvId, long now) {
        Long until = tvId == null ? null : pending.get(tvId);
        if (until == null || now > until) {
            pending.remove(tvId);
            return false;
        }
        return true;
    }

    public void expectConnection(String tvId) {
        if (tvId != null && !tvId.isEmpty()) {
            pending.put(tvId, System.currentTimeMillis() + PENDING_MS);
        }
    }

    private void requestConnection(Req req, Res res, long now) {
        Map<String, Object> body = Json.obj(new String(req.body, StandardCharsets.UTF_8));
        Map<String, Object> receiver = child(body, "receiver");
        String tvId = str(receiver.get("deviceId"));
        sink.onTvConnected(tvId, str(receiver.get("label")), str(receiver.get("icon")), "",
                Boolean.TRUE.equals(receiver.get("googleCastForceConnect")));
        expectConnection(tvId);
        res.status(204);
    }

    private void poll(Req req, Res res, String clientId, long now, boolean connect) throws Exception {
        if (clientId == null || clientId.isEmpty()) {
            res.status(429).text("missing client id");
            return;
        }
        if (!session.connect(clientId, now)) {
            res.status(429).text("another client owns the session");
            return;
        }
        session.longPoll(true);
        if (connect) {
            channel.clear();
            channel.send(command(Cmd.GET_DEVICE_INFO));
        }
        String next = channel.poll(pollMs);
        if (next == null) {
            if (connect) {
                res.status(204);
            } else {
                Map<String, Object> ping = new LinkedHashMap<>();
                ping.put("cmd", Cmd.PING);
                ping.put("ping", System.currentTimeMillis());
                res.status(200).header("Content-Type", "application/json").text(Json.write(ping));
            }
            return;
        }
        res.status(200).header("Content-Type", "application/json").text(next);
    }

    private void event(Req req, Res res, String cmd, String clientId) {
        if (!session.owns(clientId)) {
            res.status(429).text("not the session owner");
            return;
        }
        Map<String, Object> body = Json.obj(new String(req.body, StandardCharsets.UTF_8));
        switch (cmd) {
            case "media":
                sink.onMedia(clientId, body);
                break;
            case "state":
                sink.onState(clientId, str(body.get("state")));
                break;
            case "volume":
                sink.onVolume(clientId, num(body.get("volume")));
                break;
            case "position":
                sink.onPosition(clientId, (long) num(body.get("position")),
                        (long) num(body.get("duration")));
                break;
            case "error":
                sink.onError((int) num(body.get("code")), str(body.get("message")));
                break;
            case "disconnect":
                session.disconnect();
                channel.clear();
                sink.onDisconnect();
                break;
            case "deviceInfo":
                res.status(200)
                        .header("Content-Type", "application/json")
                        .text(Json.write(deviceInfo()));
                return;
            case "log":
                Log.i(TAG, "receiver log " + str(body.get("level")) + ": " + str(body.get("message")));
                break;
            default:
                break;
        }
        res.status(204);
    }

    private Map<String, Object> deviceInfo() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("deviceId", deviceId);
        info.put("label", label);
        info.put("name", label);
        info.put("app", "protocast");
        return info;
    }

    private static void asset(Res res, String path, String type) {
        try (InputStream in = ControlHandler.class.getResourceAsStream(path)) {
            if (in == null) {
                res.status(404).text("missing asset " + path);
                return;
            }
            res.status(200)
                    .header("Content-Type", type)
                    .header("Cache-Control", "no-cache")
                    .body(in.readAllBytes());
        } catch (Exception e) {
            res.status(404).text("missing asset " + path);
        }
    }

    private static String command(String cmd) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cmd", cmd);
        return Json.write(m);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> child(Map<String, Object> body, String key) {
        Object v = body.get(key);
        return v instanceof Map ? (Map<String, Object>) v : new LinkedHashMap<>();
    }

    private static String str(Object v) {
        return v == null ? "" : String.valueOf(v);
    }

    private static double num(Object v) {
        return v instanceof Number ? ((Number) v).doubleValue() : 0d;
    }

    private static String lastSegment(String path) {
        String p = path == null ? "" : path;
        int i = p.lastIndexOf('/');
        return i < 0 ? p : p.substring(i + 1);
    }
}
