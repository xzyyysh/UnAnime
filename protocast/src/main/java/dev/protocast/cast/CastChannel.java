package dev.protocast.cast;

import dev.protocast.api.CastTarget;
import dev.protocast.api.MediaRequest;

public interface CastChannel {

    void open(CastTarget target);

    void load(MediaRequest request);

    void pause();

    void resume();

    void seek(long positionMs);

    void volume(float level);

    void send(String json);

    void close();
}
