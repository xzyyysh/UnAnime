package dev.protocast.http;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class Router {

    private final Map<String, Handler> exact = new ConcurrentHashMap<>();
    private final List<String> prefixes = new ArrayList<>();

    public Router add(String pattern, Handler handler) {
        if (pattern.endsWith("/*")) {
            String prefix = pattern.substring(0, pattern.length() - 1);
            prefixes.add(prefix);
            exact.put(prefix + "*", handler);
        } else {
            exact.put(pattern, handler);
        }
        return this;
    }

    public Handler match(String path) {
        Handler h = exact.get(path);
        if (h != null) {
            return h;
        }
        String best = null;
        for (String prefix : prefixes) {
            if (path.startsWith(prefix) && (best == null || prefix.length() > best.length())) {
                best = prefix;
            }
        }
        return best == null ? null : exact.get(best + "*");
    }
}
