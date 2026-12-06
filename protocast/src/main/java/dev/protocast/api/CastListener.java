package dev.protocast.api;

public interface CastListener {

    default void onConnected(CastTarget target) { }

    default void onState(String state) { }

    default void onPosition(long positionMs) { }

    default void onError(CastError error) { }

    default void onDisconnected() { }
}
