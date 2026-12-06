package dev.protocast.media;

import dev.protocast.tok.MediaToken;
import dev.protocast.tok.TokenStore;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class HlsRewriter implements PlaylistRewriter {

    public static final String MIME_PLAYLIST = "application/vnd.apple.mpegurl";
    public static final String MIME_SEGMENT = "video/mp2t";

    private static final Pattern URI_ATTR = Pattern.compile("URI=\"([^\"]*)\"");

    private static final String[] URI_TAGS = {
        "#EXT-X-KEY", "#EXT-X-MAP", "#EXT-X-MEDIA", "#EXT-X-I-FRAME-STREAM-INF",
        "#EXT-X-SESSION-KEY", "#EXT-X-PART", "#EXT-X-PRELOAD-HINT", "#EXT-X-RENDITION-REPORT"
    };

    private static final String[] NON_HTTP_SCHEMES = {
        "skd:", "data:", "blob:", "urn:", "file:", "content:"
    };

    private final String base;
    private final TokenStore tokens;
    private volatile java.util.function.Consumer<String> tagHook;

    public HlsRewriter(String base, TokenStore tokens) {
        this.base = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        this.tokens = tokens;
    }

    public void tagHook(java.util.function.Consumer<String> hook) {
        this.tagHook = hook;
    }

    @Override
    public boolean handles(URI uri) {
        String path = uri.getPath();
        return path != null && path.toLowerCase(Locale.ROOT).endsWith(".m3u8");
    }

    @Override
    public String rewrite(String text, URI playlistUri, Map<String, String> headers) {
        Map<String, String> parent = headers == null ? Map.of() : headers;
        StringBuilder out = new StringBuilder(text.length() + 64);
        String[] lines = split(text);
        for (int i = 0; i < lines.length; i++) {
            String line = stripCr(lines[i]);
            String trimmed = line.trim();
            if (i > 0) {
                out.append('\n');
            }
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.startsWith("#")) {
                java.util.function.Consumer<String> hook = tagHook;
                if (hook != null) {
                    try {
                        hook.accept(trimmed);
                    } catch (RuntimeException ignored) {
                        tagHook = null;
                    }
                }
                if (hasUriTag(trimmed) && URI_ATTR.matcher(trimmed).find()) {
                    out.append(rewriteUriAttr(trimmed, playlistUri, parent));
                } else {
                    out.append(trimmed);
                }
                continue;
            }
            out.append(rewriteUriLine(trimmed, playlistUri, parent));
        }
        return out.append('\n').toString();
    }

    private String rewriteUriAttr(String line, URI playlistUri, Map<String, String> parent) {
        Matcher m = URI_ATTR.matcher(line);
        StringBuilder sb = new StringBuilder(line.length() + 64);
        while (m.find()) {
            String proxied = proxyFor(m.group(1), playlistUri, parent);
            m.appendReplacement(sb,
                    Matcher.quoteReplacement(proxied == null ? m.group(0) : "URI=\"" + proxied + "\""));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private String rewriteUriLine(String line, URI playlistUri, Map<String, String> parent) {
        String proxied = proxyFor(line, playlistUri, parent);
        return proxied == null ? line : proxied;
    }

    public MediaToken tokenFor(String ref, URI playlistUri, Map<String, String> parentHeaders) {
        URI resolved = resolve(playlistUri, ref);
        if (resolved == null || !isRewritable(resolved)) {
            return null;
        }
        Map<String, String> headers = inheritHeaders(parentHeaders == null ? Map.of() : parentHeaders,
                playlistUri);
        String mime = handles(resolved) ? MIME_PLAYLIST : MIME_SEGMENT;
        return tokens.register(resolved, headers, mime);
    }

    private String proxyFor(String ref, URI playlistUri, Map<String, String> parent) {
        MediaToken token = tokenFor(ref, playlistUri, parent);
        if (token == null) {
            return null;
        }
        return proxyUrl(token, token.target);
    }

    private String proxyUrl(MediaToken token, URI target) {
        String path = target.getPath() == null ? "" : target.getPath();
        while (path.startsWith("/")) {
            path = path.substring(1);
        }
        String query = target.getQuery();
        return base + "/proxy/" + token.id + "/" + path
                + (query == null || query.isEmpty() ? "" : "?" + query);
    }

    private static Map<String, String> inheritHeaders(Map<String, String> parent, URI playlistUri) {
        Map<String, String> headers = new LinkedHashMap<>(parent);
        String origin = playlistUri.getScheme() + "://" + playlistUri.getAuthority();
        if (!containsIgnoreCase(headers, "Origin")) {
            headers.put("Origin", origin);
        }
        if (!containsIgnoreCase(headers, "Referer")) {
            headers.put("Referer", playlistUri.toString());
        }
        return headers;
    }

    private static boolean containsIgnoreCase(Map<String, String> headers, String name) {
        for (String key : headers.keySet()) {
            if (key.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasUriTag(String line) {
        for (String tag : URI_TAGS) {
            if (line.startsWith(tag)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isRewritable(URI uri) {
        String scheme = uri.getScheme();
        if (scheme == null) {
            return false;
        }
        String lower = scheme.toLowerCase(Locale.ROOT) + ":";
        if (Arrays.asList(NON_HTTP_SCHEMES).contains(lower)) {
            return false;
        }
        return "http:".equals(lower) || "https:".equals(lower);
    }

    private static URI resolve(URI base, String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        try {
            return base.resolve(ref.replace(" ", "%20"));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String[] split(String text) {
        if (text == null || text.isEmpty()) {
            return new String[] {""};
        }
        String[] parts = text.split("\n", -1);
        int len = parts.length;
        if (len > 0 && parts[len - 1].isEmpty()) {
            len--;
        }
        return Arrays.copyOf(parts, len);
    }

    private static String stripCr(String line) {
        return line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
    }

    boolean rewritable(String ref) {
        try {
            return isRewritable(new URI(ref));
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
