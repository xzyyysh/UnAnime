package dev.protocast.media;

import dev.protocast.tok.MediaToken;
import dev.protocast.tok.TokenStore;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DashRewriter implements PlaylistRewriter {

    public static final String MIME_MPD = "application/dash+xml";

    private static final Pattern BASE_URL = Pattern.compile("<BaseURL([^>]*)>(.*?)</BaseURL>",
            Pattern.DOTALL);
    private static final Pattern URL_ATTR = Pattern.compile(
            "(\\b(?:media|initialization|sourceURL|href|xlink:href)\\s*=\\s*\")([^\"]+)(\")");
    private static final Pattern LOCATION = Pattern.compile("<Location>(.*?)</Location>", Pattern.DOTALL);

    private final String base;
    private final TokenStore tokens;

    public DashRewriter(String base, TokenStore tokens) {
        this.base = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        this.tokens = tokens;
    }

    @Override
    public boolean handles(URI uri) {
        String path = uri.getPath();
        return path != null && path.toLowerCase(Locale.ROOT).endsWith(".mpd");
    }

    @Override
    public String rewrite(String xml, URI mpdUri, Map<String, String> headers) {
        Map<String, String> parent = headers == null ? Map.of() : headers;
        boolean[] proxiedBase = new boolean[1];
        String out = rewriteBaseUrls(xml, mpdUri, parent, proxiedBase);
        out = rewriteAttributes(out, mpdUri, parent, proxiedBase[0]);
        return rewriteLocations(out, mpdUri, parent, proxiedBase[0]);
    }

    private String rewriteBaseUrls(String xml, URI mpdUri, Map<String, String> headers,
                                   boolean[] proxiedBase) {
        Matcher m = BASE_URL.matcher(xml);
        StringBuilder sb = new StringBuilder(xml.length() + 128);
        while (m.find()) {
            URI resolved = resolve(mpdUri, m.group(2).trim());
            String replacement = m.group(0);
            if (resolved != null) {
                boolean directory = isDirectory(m.group(2).trim());
                String proxied = proxied(resolved, headers, directory);
                if (proxied != null) {
                    replacement = "<BaseURL" + m.group(1) + ">" + proxied + "</BaseURL>";
                    proxiedBase[0] = proxiedBase[0] || directory;
                }
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private String rewriteAttributes(String xml, URI mpdUri, Map<String, String> headers,
                                     boolean proxiedBase) {
        Matcher m = URL_ATTR.matcher(xml);
        StringBuilder sb = new StringBuilder(xml.length() + 256);
        while (m.find()) {
            String value = m.group(2).trim();
            String proxied = rewriteValue(value, mpdUri, headers, proxiedBase);
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1)
                    + (proxied == null ? value : proxied) + m.group(3)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private String rewriteLocations(String xml, URI mpdUri, Map<String, String> headers,
                                    boolean proxiedBase) {
        Matcher m = LOCATION.matcher(xml);
        StringBuilder sb = new StringBuilder(xml.length() + 64);
        while (m.find()) {
            String value = m.group(1).trim();
            URI resolved = resolve(mpdUri, value);
            String replacement = m.group(0);
            if (resolved != null && rewritable(value, proxiedBase)) {
                String proxied = proxied(resolved, headers, false);
                if (proxied != null) {
                    replacement = "<Location>" + proxied + "</Location>";
                }
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private String rewriteValue(String value, URI mpdUri, Map<String, String> headers,
                                boolean proxiedBase) {
        int dollar = value.indexOf('$');
        if (dollar >= 0) {
            return rewriteTemplate(value, dollar, mpdUri, headers);
        }
        if (!rewritable(value, proxiedBase)) {
            return null;
        }
        URI resolved = resolve(mpdUri, value);
        return resolved == null ? null : proxied(resolved, headers, false);
    }

    static boolean rewritable(String value, boolean proxiedBase) {
        if (value.isEmpty()) {
            return false;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://") || value.startsWith("/")) {
            return true;
        }
        return !proxiedBase;
    }

    private String rewriteTemplate(String value, int dollar, URI mpdUri, Map<String, String> headers) {
        String prefix = value.substring(0, dollar);
        String rest = value.substring(dollar);
        int cut = Math.max(prefix.lastIndexOf('/'), prefix.lastIndexOf('\\'));
        if (cut < 0) {
            return null;
        }
        URI directory = resolve(mpdUri, prefix.substring(0, cut + 1));
        if (directory == null) {
            return null;
        }
        String proxied = proxied(directory, headers, true);
        return proxied == null ? null : proxied + prefix.substring(cut + 1) + rest;
    }

    private String proxied(URI resolved, Map<String, String> headers, boolean directory) {
        if (!isHttp(resolved)) {
            return null;
        }
        if (directory) {
            URI dir = resolved.toString().endsWith("/") ? resolved
                    : URI.create(resolved.toString() + "/");
            MediaToken token = tokens.registerBase(dir, headers, MIME_MPD);
            return base + "/proxy/" + token.id + "/";
        }
        MediaToken token = tokens.register(resolved, headers, Mime.forName(resolved.getPath()));
        String path = resolved.getPath() == null ? "" : resolved.getPath();
        while (path.startsWith("/")) {
            path = path.substring(1);
        }
        String query = resolved.getQuery();
        return base + "/proxy/" + token.id + "/" + path
                + (query == null || query.isEmpty() ? "" : "?" + query);
    }

    private static boolean isDirectory(String raw) {
        return raw.endsWith("/");
    }

    private static boolean isHttp(URI uri) {
        String scheme = uri.getScheme();
        if (scheme == null) {
            return false;
        }
        String lower = scheme.toLowerCase(Locale.ROOT);
        return lower.equals("http") || lower.equals("https");
    }

    static URI resolve(URI base, String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        try {
            return base.resolve(ref.replace(" ", "%20"));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static Map<String, String> withOrigin(Map<String, String> parent, URI uri) {
        Map<String, String> headers = new LinkedHashMap<>(parent);
        if (!containsIgnoreCase(headers, "Origin")) {
            headers.put("Origin", uri.getScheme() + "://" + uri.getAuthority());
        }
        if (!containsIgnoreCase(headers, "Referer")) {
            headers.put("Referer", uri.toString());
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
}
