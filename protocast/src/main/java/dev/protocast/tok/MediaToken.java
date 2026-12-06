package dev.protocast.tok;

import java.net.URI;
import java.util.Map;

public final class MediaToken {

    public final String id;
    public final URI target;
    public final Map<String, String> headers;
    public final String mime;
    public final long createdAt;
    public final boolean base;
    public volatile URI resolved;

    MediaToken(String id, URI target, Map<String, String> headers, String mime, long createdAt,
               boolean base) {
        this.id = id;
        this.target = target;
        this.headers = headers;
        this.mime = mime;
        this.createdAt = createdAt;
        this.base = base;
    }

    public boolean expired(long now, int ttlMs) {
        return ttlMs > 0 && now - createdAt > ttlMs;
    }
}
