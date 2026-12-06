package dev.protocast.media;

public final class ProxyPolicy {

    private static final String[] SUFFIX = {
        ".m3u8", ".ts", "key.php", "keym.php", "charles.php", "rays1.php", "hls/nhl.php",
        "/key", "/nhlkey", "/mlbkey", "/nbakey", "/nflkey", "/mlskey", "/keystream"
    };

    private static final String[] CONTAINS = {
        "securekey", "givemethekey", "/mkeys/", "/keys/", "/keysb/", "/key/", "/getkey",
        "/keygen/", "key.mizhls.ru"
    };

    private ProxyPolicy() { }

    public static boolean serveDirect(String path, String query) {
        String p = path == null ? "" : path;
        String q = query == null ? "" : query;
        for (String s : SUFFIX) {
            if (p.endsWith(s)) {
                return true;
            }
        }
        for (String c : CONTAINS) {
            if (p.contains(c)) {
                return true;
            }
        }
        if (p.contains("/videoplayback") || p.contains("live_chat") || p.contains("youtube.com/")) {
            return true;
        }
        return q.contains(".key") || q.contains("keys.") || q.contains("key=");
    }
}
