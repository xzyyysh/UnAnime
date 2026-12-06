package dev.protocast.media;

import java.net.URI;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class MediaCache {

    public static final long DEFAULT_BYTES = 64L * 1024 * 1024;

    private final long maxBytes;
    private final long maxEntryBytes;
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>(64, 0.75f, true);
    private long bytes;

    public MediaCache(long maxBytes) {
        this.maxBytes = Math.max(0, maxBytes);
        this.maxEntryBytes = this.maxBytes / 8;
    }

    public static final class Entry {
        public final int status;
        public final String type;
        public final String contentRange;
        public final byte[] body;
        public final long storedAt;

        public Entry(int status, String type, String contentRange, byte[] body) {
            this.status = status;
            this.type = type == null ? "" : type;
            this.contentRange = contentRange == null ? "" : contentRange;
            this.body = body;
            this.storedAt = System.currentTimeMillis();
        }

        public long age() {
            return System.currentTimeMillis() - storedAt;
        }
    }

    public static String key(URI target, String range, Map<String, String> headers) {
        return target.normalize() + "|" + (range == null ? "" : range.trim().toLowerCase(Locale.ROOT))
                + "|" + headers.hashCode();
    }

    public synchronized Entry get(String key) {
        return entries.get(key);
    }

    public synchronized boolean put(String key, Entry entry) {
        if (entry == null || entry.body == null || entry.body.length == 0) {
            return false;
        }
        if (entry.body.length > maxEntryBytes || maxBytes == 0) {
            return false;
        }
        Entry old = entries.put(key, entry);
        if (old != null) {
            bytes -= old.body.length;
        }
        bytes += entry.body.length;
        trim();
        return true;
    }

    public synchronized void clear() {
        entries.clear();
        bytes = 0;
    }

    public synchronized long bytes() {
        return bytes;
    }

    public synchronized int size() {
        return entries.size();
    }

    public synchronized int evictOlderThan(long ms) {
        int removed = 0;
        Iterator<Map.Entry<String, Entry>> it = entries.entrySet().iterator();
        while (it.hasNext()) {
            Entry e = it.next().getValue();
            if (e.age() > ms) {
                bytes -= e.body.length;
                it.remove();
                removed++;
            }
        }
        return removed;
    }

    private void trim() {
        Iterator<Map.Entry<String, Entry>> it = entries.entrySet().iterator();
        while (bytes > maxBytes && it.hasNext()) {
            Entry e = it.next().getValue();
            bytes -= e.body.length;
            it.remove();
        }
    }
}
