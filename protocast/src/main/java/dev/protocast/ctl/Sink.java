package dev.protocast.ctl;

import java.util.Map;

public interface Sink {

    default void onMedia(Map<String, Object> media) { }

    default void onState(String state) { }

    default void onVolume(double level) { }

    default void onPosition(long positionMs) { }

    default void onMedia(String clientId, Map<String, Object> media) {
        onMedia(media);
    }

    default void onState(String clientId, String state) {
        onState(state);
    }

    default void onVolume(String clientId, double level) {
        onVolume(level);
    }

    default void onPosition(String clientId, long positionMs, long durationMs) {
        onPosition(positionMs, durationMs);
    }

    default void onPosition(long positionMs, long durationMs) {
        onPosition(positionMs);
    }

    default void onError(int code, String message) { }

    default void onDisconnect() { }

    default void onTvConnected(String deviceId, String label, String icon, String address,
                               boolean force) { }
}
