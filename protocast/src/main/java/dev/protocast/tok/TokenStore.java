package dev.protocast.tok;

import java.net.URI;
import java.security.SecureRandom;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class TokenStore {

    private static final char[] ALNUM = "abcdefghijklmnopqrstuvwxyz0123456789".toCharArray();
    private static final int ID_LEN = 8;

    private final SecureRandom random = new SecureRandom();
    private final Map<String, MediaToken> byId = new ConcurrentHashMap<>();
    private final Map<String, String> byKey = new ConcurrentHashMap<>();
    private final int ttlMs;

    public TokenStore(int ttlMs) {
        this.ttlMs = ttlMs;
    }

    public MediaToken register(URI target, Map<String, String> headers, String mime) {
        return register(target, headers, mime, false);
    }

    public MediaToken registerBase(URI directory, Map<String, String> headers, String mime) {
        return register(directory, headers, mime, true);
    }

    private MediaToken register(URI target, Map<String, String> headers, String mime, boolean base) {
        String key = target.normalize() + "|" + headers + "|" + base;
        String existing = byKey.get(key);
        if (existing != null) {
            MediaToken t = byId.get(existing);
            if (t != null && !t.expired(System.currentTimeMillis(), ttlMs)) {
                return t;
            }
        }
        MediaToken token = new MediaToken(nextId(), target, Map.copyOf(headers), mime,
                System.currentTimeMillis(), base);
        byId.put(token.id, token);
        byKey.put(key, token.id);
        return token;
    }

    public MediaToken get(String id) {
        MediaToken t = id == null ? null : byId.get(id);
        if (t != null && t.expired(System.currentTimeMillis(), ttlMs)) {
            byId.remove(id);
            return null;
        }
        return t;
    }

    public int size() {
        return byId.size();
    }

    public void evictExpired() {
        long now = System.currentTimeMillis();
        byId.entrySet().removeIf(e -> e.getValue().expired(now, ttlMs));
    }

    private String nextId() {
        char[] buf = new char[ID_LEN];
        for (int i = 0; i < ID_LEN; i++) {
            buf[i] = ALNUM[random.nextInt(ALNUM.length)];
        }
        return new String(buf);
    }
}
