package dev.protocast.api;

import java.net.URI;
import java.util.List;
import java.util.Map;

public interface CastCore {

    void start();

    void stop();

    int httpPort();

    int tlsPort();

    List<CastTarget> targets();

    MediaRequest request(URI url, String mime, Map<String, String> headers);

    void cast(CastTarget target, MediaRequest request, CastListener listener);

    void pause();

    void resume();

    void next();

    void previous();

    void subtitles(String url);

    void subtitlesOff();

    void seek(long positionMs);

    void volume(float level);

    void stopCast();

    void disconnect();
}
