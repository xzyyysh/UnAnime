package dev.protocast.media;

import java.net.URI;
import java.util.Map;

public interface PlaylistRewriter {

    boolean handles(URI uri);

    String rewrite(String text, URI base, Map<String, String> headers);
}
