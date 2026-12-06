package dev.protocast.api;

public final class PlaybackState {

    public static final PlaybackState IDLE = new PlaybackState(null, null, 0L, 0L, 1d, 1d);

    public final String state;
    public final String url;
    public final long positionMs;
    public final long durationMs;
    public final double volume;
    public final double speed;

    public PlaybackState(String state, String url, long positionMs, long durationMs, double volume) {
        this(state, url, positionMs, durationMs, volume, 1d);
    }

    public PlaybackState(String state, String url, long positionMs, long durationMs, double volume,
                         double speed) {
        this.state = state;
        this.url = url;
        this.positionMs = positionMs;
        this.durationMs = durationMs;
        this.volume = volume;
        this.speed = speed;
    }

    public PlaybackState withState(String newState, String newUrl) {
        return new PlaybackState(newState, newUrl, positionMs, durationMs, volume, speed);
    }

    public PlaybackState withPosition(long position, long duration) {
        return new PlaybackState(state, url, position, duration, volume, speed);
    }

    public PlaybackState withVolume(double level) {
        return new PlaybackState(state, url, positionMs, durationMs, level, speed);
    }

    public PlaybackState withSpeed(double rate) {
        return new PlaybackState(state, url, positionMs, durationMs, volume, rate);
    }

    public boolean playing() {
        return "play".equals(state) || "playing".equals(state) || "buffering".equals(state);
    }

    public boolean active() {
        return url != null || state != null;
    }

    public double progress() {
        if (durationMs <= 0) {
            return 0d;
        }
        return Math.max(0d, Math.min(1d, (double) positionMs / durationMs));
    }

    @Override
    public String toString() {
        return "state=" + state + " pos=" + positionMs + "ms dur=" + durationMs
                + "ms vol=" + Math.round(volume * 100) + "% speed=" + speed + " url=" + url;
    }
}
