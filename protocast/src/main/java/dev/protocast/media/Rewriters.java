package dev.protocast.media;

import java.net.URI;
import java.util.List;
import java.util.Map;

public final class Rewriters implements PlaylistRewriter {

    private final List<PlaylistRewriter> all;

    public Rewriters(PlaylistRewriter... rewrites) {
        this.all = List.of(rewrites);
    }

    @Override
    public boolean handles(URI uri) {
        for (PlaylistRewriter r : all) {
            if (r.handles(uri)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String rewrite(String text, URI base, Map<String, String> headers) {
        for (PlaylistRewriter r : all) {
            if (r.handles(base)) {
                return r.rewrite(text, base, headers);
            }
        }
        return text;
    }

    public PlaylistRewriter forUri(URI uri) {
        for (PlaylistRewriter r : all) {
            if (r.handles(uri)) {
                return r;
            }
        }
        return null;
    }
}
