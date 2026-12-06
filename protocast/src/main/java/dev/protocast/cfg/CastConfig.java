package dev.protocast.cfg;

public final class CastConfig {

    public static final int HTTP_PORT = 31643;
    public static final int TLS_PORT = 31644;
    public static final int POLL_MS = 30_000;
    public static final int TOKEN_TTL_MS = 30 * 60_000;

    public final String deviceId;
    public final String name;
    public final int httpPort;
    public final boolean tls;
    public final int pollMs;
    public final int tokenTtlMs;
    public final long graceMs;
    public final long cacheBytes;
    public final int warmSegments;
    public final boolean announce;
    public final java.util.Set<String> xorHosts;

    private CastConfig(Builder b) {
        this.deviceId = b.deviceId;
        this.name = b.name;
        this.httpPort = b.httpPort;
        this.tls = b.tls;
        this.pollMs = b.pollMs;
        this.tokenTtlMs = b.tokenTtlMs;
        this.graceMs = b.graceMs;
        this.cacheBytes = b.cacheBytes;
        this.warmSegments = b.warmSegments;
        this.announce = b.announce;
        this.xorHosts = java.util.Set.copyOf(b.xorHosts);
    }

    public static Builder builder(String deviceId, String name) {
        return new Builder(deviceId, name);
    }

    public static final class Builder {
        private final String deviceId;
        private final String name;
        private int httpPort = HTTP_PORT;
        private boolean tls = true;
        private int pollMs = POLL_MS;
        private int tokenTtlMs = TOKEN_TTL_MS;
        private long graceMs = 60_000L;
        private long cacheBytes = 64L * 1024 * 1024;
        private int warmSegments = 3;
        private boolean announce = true;
        private final java.util.Set<String> xorHosts = new java.util.HashSet<>();

        private Builder(String deviceId, String name) {
            this.deviceId = deviceId;
            this.name = name;
        }

        public Builder httpPort(int v) { this.httpPort = v; return this; }
        public Builder tls(boolean v) { this.tls = v; return this; }
        public Builder pollMs(int v) { this.pollMs = v; return this; }
        public Builder tokenTtlMs(int v) { this.tokenTtlMs = v; return this; }
        public Builder graceMs(long v) { this.graceMs = v; return this; }
        public Builder cacheBytes(long v) { this.cacheBytes = v; return this; }
        public Builder warmSegments(int v) { this.warmSegments = v; return this; }
        public Builder announce(boolean v) { this.announce = v; return this; }

        public Builder xorHost(String host) {
            if (host != null && !host.isBlank()) {
                this.xorHosts.add(host.trim());
            }
            return this;
        }

        public CastConfig build() { return new CastConfig(this); }
    }
}
