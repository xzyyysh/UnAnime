package dev.protocast.cast;

import dev.protocast.api.CastError;
import dev.protocast.api.CastTarget;
import dev.protocast.api.MediaRequest;
import dev.protocast.http.Log;

import java.net.URI;
import java.net.URLEncoder;
import dev.protocast.http.Net;
import java.nio.charset.StandardCharsets;

public final class RokuChannel implements CastChannel {

    public static final String KEY_HOME = "Home";
    public static final String KEY_PLAY = "Play";
    public static final String KEY_BACK = "Back";
    public static final String KEY_FWD = "Fwd";
    public static final String KEY_REV = "Rev";
    public static final String KEY_SELECT = "Select";

    private static final String TAG = "roku";
    private static final int TIME_OUT_MS = 8_000;

    private String base;

    @Override
    public void open(CastTarget target) {
        String address = target.address == null ? "" : target.address;
        if (address.startsWith("http")) {
            base = address;
        } else {
            base = "http://" + address;
        }
        Log.i(TAG, "channel open for " + target.name + " at " + base);
    }

    public void launch(String appId) {
        post("/launch/" + appId, "launch " + appId);
    }

    @Override
    public void load(MediaRequest request) {
        String url = URLEncoder.encode(request.url.toString(), StandardCharsets.UTF_8);
        String mime = request.mime == null ? "" : request.mime;
        String query = "?url=" + url + "&mediaType=" + URLEncoder.encode(mime, StandardCharsets.UTF_8);
        post("/launch/dev" + query, "load " + request.url);
    }

    public void keypress(String key) {
        post("/keypress/" + key, "key " + key);
    }

    @Override
    public void pause() {
        keypress(KEY_PLAY);
    }

    @Override
    public void resume() {
        keypress(KEY_PLAY);
    }

    @Override
    public void seek(long positionMs) {
        keypress(positionMs > 0 ? KEY_FWD : KEY_REV);
    }

    @Override
    public void volume(float level) { }

    @Override
    public void send(String json) {
        Log.d(TAG, "ignoring message, ecp has no custom channel: " + json);
    }

    @Override
    public void close() {
        keypress(KEY_HOME);
    }

    private void post(String path, String what) {
        if (base == null) {
            Log.w(TAG, "no open channel, dropping " + what);
            return;
        }
        try {
            Net.Reply res = Net.send("POST", URI.create(base + path), null, null);
            Log.i(TAG, what + " -> " + res.status());
            res.close();
        } catch (Exception e) {
            Log.e(TAG, "ecp call failed for " + what, e);
        }
    }

    static CastError notReachable(String host, Exception cause) {
        return new CastError("roku.unreachable", "could not reach " + host, cause);
    }
}
