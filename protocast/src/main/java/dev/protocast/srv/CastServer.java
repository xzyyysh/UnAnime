package dev.protocast.srv;

import dev.protocast.api.CastTarget;
import dev.protocast.api.PlaybackState;
import dev.protocast.cfg.CastConfig;
import dev.protocast.ctl.Commands;
import dev.protocast.ctl.ControlHandler;
import dev.protocast.ctl.Json;
import dev.protocast.ctl.PollChannel;
import dev.protocast.ctl.ReceiverSession;
import dev.protocast.ctl.Sink;
import dev.protocast.disc.SenderAnnounce;
import dev.protocast.disc.Targets;
import dev.protocast.http.HttpServer;
import dev.protocast.http.Log;
import dev.protocast.http.Router;
import dev.protocast.cast.RemotePlaybackHandler;
import dev.protocast.media.CorsHandler;
import dev.protocast.media.DashRewriter;
import dev.protocast.media.Fetcher;
import dev.protocast.media.FileHandler;
import dev.protocast.media.HlsRewriter;
import dev.protocast.media.MediaCache;
import dev.protocast.media.ProxyHandler;
import dev.protocast.media.Rewriters;
import dev.protocast.media.Warmup;
import dev.protocast.media.XorFlixcloud;
import dev.protocast.tok.MediaToken;
import dev.protocast.tok.TokenStore;
import dev.protocast.web.CompatibilityHandler;
import dev.protocast.web.StaticHandler;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public final class CastServer implements Sink {

    private static final String TAG = "srv";

    private final CastConfig cfg;
    private final Sink sink;
    private final String baseUrl;
    private final TokenStore tokens;
    private final HlsRewriter hls;
    private final Rewriters rewriter;
    private final MediaCache cache;
    private final Fetcher fetcher;
    private final ProxyHandler proxy;
    private final Warmup warmup;
    private final ControlHandler control;
    private final ReceiverSession session;
    private final PollChannel channel;
    private final SenderAnnounce announce;
    private final Targets targets = new Targets();
    private final Router router;

    private final CopyOnWriteArrayList<Consumer<PlaybackState>> playbackListeners =
            new CopyOnWriteArrayList<>();
    private final Map<String, PlaybackState> views = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile PlaybackState playback = PlaybackState.IDLE;

    private HttpServer server;

    public CastServer(CastConfig cfg, String baseUrl, Sink sink) {
        this.cfg = cfg;
        this.sink = sink;
        this.baseUrl = baseUrl == null ? "" : baseUrl;
        this.tokens = new TokenStore(cfg.tokenTtlMs);
        this.hls = new HlsRewriter(baseUrl, tokens);
        this.rewriter = new Rewriters(hls, new DashRewriter(baseUrl, tokens));
        this.cache = new MediaCache(cfg.cacheBytes);
        this.fetcher = new Fetcher(cache);
        this.proxy = new ProxyHandler(tokens, rewriter, fetcher);
        this.warmup = new Warmup(fetcher, hls, cfg.warmSegments);
        this.session = new ReceiverSession(cfg.graceMs);
        this.channel = new PollChannel();
        if (!cfg.xorHosts.isEmpty()) {
            proxy.decoder(new XorFlixcloud(cfg.xorHosts));
        }
        this.control = new ControlHandler(session, channel, this, cfg.deviceId, cfg.name,
                cfg.pollMs);
        this.announce = new SenderAnnounce(cfg.deviceId, senderJson(),
                publicBase() + "/web-receiver-io/icon.png", 30_000L);
        this.router = new Router()
                .add("/proxy/*", proxy)
                .add("/file/*", new FileHandler(tokens))
                .add("/cors/*", new CorsHandler(proxy))
                .add("/videocompatibility/*", new CompatibilityHandler(tokens))
                .add("/remote_playback/*", new RemotePlaybackHandler())
                .add("/web-receiver/*", new StaticHandler("/receiver/", "/web-receiver/"))
                .add("/web-receiver-io/*", control);
    }

    public String senderJson() {
        Map<String, Object> sender = new java.util.LinkedHashMap<>();
        sender.put("deviceId", cfg.deviceId);
        sender.put("label", cfg.name);
        sender.put("localIp", hostOf(publicBase()));
        sender.put("localPort", port() > 0 ? port() : cfg.httpPort);
        sender.put("icon", publicBase() + "/web-receiver-io/icon.png");
        return Json.write(Map.of("sender", sender));
    }

    public void expectConnection(String tvId) {
        control.expectConnection(tvId);
    }

    private static String hostOf(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null ? "127.0.0.1" : host;
        } catch (Exception e) {
            return "127.0.0.1";
        }
    }

    public Router router() {
        return router;
    }

    public CastServer attach(HttpServer server) {
        this.server = server;
        return this;
    }

    public void start() {
        if (server == null) {
            throw new IllegalStateException("attach an http server first");
        }
        targets.put(new CastTarget(cfg.deviceId, cfg.name, CastTarget.Kind.WEB_RECEIVER, null, null));
        targets.start();
        server.start();
        if (cfg.announce) {
            announce.start();
        }
    }

    public void stop() {
        if (server != null) {
            server.stop();
        }
        warmup.stop();
        announce.stop();
        views.clear();
        targets.stop();
        session.disconnect();
    }

    public int port() {
        return server == null ? -1 : server.port();
    }

    public TokenStore tokens() {
        return tokens;
    }

    public HlsRewriter rewriter() {
        return hls;
    }

    public Rewriters rewrites() {
        return rewriter;
    }

    public MediaCache mediaCache() {
        return cache;
    }

    public Fetcher fetcher() {
        return fetcher;
    }

    public ReceiverSession session() {
        return session;
    }

    public PollChannel channel() {
        return channel;
    }

    public Targets targets() {
        return targets;
    }

    public CastConfig config() {
        return cfg;
    }

    public MediaRequestView request(URI url, String mime, Map<String, String> headers) {
        Map<String, String> inherited = headers == null ? Map.of() : headers;
        MediaToken token = tokens.register(url, inherited, mime);
        warmup.warm(url, inherited);
        String path = url.getPath() == null ? "" : url.getPath();
        while (path.startsWith("/")) {
            path = path.substring(1);
        }
        String query = url.getQuery();
        String publicUrl = publicBase() + "/proxy/" + token.id + "/" + path
                + (query == null || query.isEmpty() ? "" : "?" + query);
        return new MediaRequestView(token.id, publicUrl, mime);
    }

    @Override
    public void onTvConnected(String deviceId, String label, String icon, String address,
                              boolean force) {
        targets.put(new CastTarget(deviceId, label, CastTarget.Kind.TV_APP, icon, address));
        if (sink != null) {
            sink.onTvConnected(deviceId, label, icon, address, force);
        }
    }

    @Override
    public void onMedia(String clientId, Map<String, Object> media) {
        Object url = media == null ? null : media.get("url");
        PlaybackState current = view(clientId);
        Object rawDuration = media == null ? null : media.get("duration");
        long duration = rawDuration instanceof Number
                ? ((Number) rawDuration).longValue() : current.durationMs;
        publish(clientId, current.withState(current.state, url == null ? null : String.valueOf(url))
                .withPosition(current.positionMs, duration));
        if (sink != null) {
            sink.onMedia(clientId, media);
        }
    }

    @Override
    public void onState(String clientId, String state) {
        PlaybackState current = view(clientId);
        publish(clientId, current.withState(state, current.url));
        if (sink != null) {
            sink.onState(clientId, state);
        }
    }

    @Override
    public void onVolume(String clientId, double level) {
        publish(clientId, view(clientId).withVolume(level));
        if (sink != null) {
            sink.onVolume(clientId, level);
        }
    }

    @Override
    public void onPosition(String clientId, long positionMs, long durationMs) {
        publish(clientId, view(clientId).withPosition(positionMs, durationMs));
        if (sink != null) {
            sink.onPosition(clientId, positionMs, durationMs);
        }
    }

    @Override
    public void onError(int code, String message) {
        if (sink != null) {
            sink.onError(code, message);
        }
    }

    @Override
    public void onDisconnect() {
        setPlayback(PlaybackState.IDLE);
        if (sink != null) {
            sink.onDisconnect();
        }
    }

    public PlaybackState playback(String clientId) {
        return view(clientId);
    }

    private PlaybackState view(String clientId) {
        String key = clientId == null || clientId.isEmpty() ? session.owner() : clientId;
        PlaybackState state = key == null ? null : views.get(key);
        return state == null ? PlaybackState.IDLE : state;
    }

    private void publish(String clientId, PlaybackState next) {
        String key = clientId == null || clientId.isEmpty() ? session.owner() : clientId;
        if (key != null) {
            views.put(key, next);
        }
        String owner = session.owner();
        if (key == null || key.equals(owner)) {
            setPlayback(next);
        }
    }

    public String publicBase() {
        if (!baseUrl.isEmpty()) {
            return baseUrl;
        }
        return "http://127.0.0.1:" + port();
    }

    public boolean receiverConnected() {
        return session.connected();
    }

    public PlaybackState playback() {
        PlaybackState current = view(null);
        return current.active() ? current : playback;
    }

    public void addPlaybackListener(Consumer<PlaybackState> listener) {
        if (listener != null) {
            playbackListeners.add(listener);
        }
    }

    public void volume(double level) {
        send(Commands.setVolume(level), "volume " + Math.round(level * 100) + "%");
    }

    public void seek(long positionMs) {
        send(Commands.setPosition(positionMs), "seek " + positionMs + "ms");
        setPlayback(playback.withPosition(positionMs, playback.durationMs));
    }

    public void skip(long deltaMs) {
        PlaybackState current = playback;
        long target = Math.max(0L, current.positionMs + deltaMs);
        if (current.durationMs > 0) {
            target = Math.min(current.durationMs, target);
        }
        seek(target);
    }

    public void speed(double rate) {
        double clamped = Math.max(0.25d, Math.min(4d, rate));
        send(Commands.setSpeed(clamped), "speed " + clamped + "x");
        setPlayback(playback.withSpeed(clamped));
    }

    public void pause() {
        send(Commands.pause(), "pause");
    }

    public void resume() {
        send(Commands.play(), "resume");
    }

    public void stopPlayback() {
        send(Commands.stop(), "stop");
    }

    public void next() {
        send(Commands.playNext(), "next");
    }

    public void previous() {
        send(Commands.playPrevious(), "previous");
    }

    public void subtitles(String url) {
        send(Commands.subtitles(url), "subtitles " + url);
    }

    public void subtitlesOff() {
        send(Commands.stopSubtitles(), "subtitles off");
    }

    public void audioTrack(Map<String, Object> fields) {
        send(Commands.audioTrack(fields), "audio track " + fields);
    }

    public void textTrack(Map<String, Object> fields) {
        send(Commands.textTrack(fields), "text track " + fields);
    }

    public void zoom(double ratio) {
        send(Commands.zoom(ratio), "zoom " + ratio);
    }

    public void rotate(int degrees) {
        send(Commands.rotate(degrees), "rotate " + degrees);
    }

    public void raw(String json) {
        send(json, "raw " + json);
    }

    public void refreshPlayback() {
        send(Commands.getMedia(), "get media");
        send(Commands.getVolume(), "get volume");
        send(Commands.getPosition(), "get position");
    }

    private void send(String command, String what) {
        if (!session.connected()) {
            Log.w(TAG, "no receiver connected, dropping " + what);
            return;
        }
        channel.send(command);
        Log.i(TAG, "sent " + what);
    }

    private void setPlayback(PlaybackState next) {
        playback = next;
        for (Consumer<PlaybackState> listener : playbackListeners) {
            try {
                listener.accept(next);
            } catch (Exception ignored) { }
        }
    }

    public List<CastTarget> allTargets() {
        return targets.all();
    }

    public static final class MediaRequestView {
        public final String tokenId;
        public final String url;
        public final String mime;

        MediaRequestView(String tokenId, String url, String mime) {
            this.tokenId = tokenId;
            this.url = url;
            this.mime = mime;
        }
    }
}
