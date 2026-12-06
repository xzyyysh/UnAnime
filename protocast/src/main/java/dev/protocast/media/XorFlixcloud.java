package dev.protocast.media;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

public final class XorFlixcloud implements SegmentDecoder {

    private static final String KEY_HEX = "9d2af147b38e5c70a619e43bd8620fc5";
    private static final byte[] KEY = unhex(KEY_HEX);
    private static final String[] MAGIC = {"ftyp", "styp", "moof", "RIFF", "WEBP", "sidx"};

    private final Set<String> hosts;

    public XorFlixcloud(Set<String> hosts) {
        this.hosts = hosts == null ? Set.of() : Set.copyOf(hosts);
    }

    public static byte[] xor(byte[] body) {
        byte[] out = new byte[body.length];
        for (int i = 0; i < body.length; i++) {
            out[i] = (byte) (body[i] ^ KEY[i % KEY.length]);
        }
        return out;
    }

    @Override
    public boolean handles(URI target, byte[] head) {
        if (hosts.isEmpty() || target == null || head == null || head.length < 12) {
            return false;
        }
        String host = target.getHost() == null ? "" : target.getHost().toLowerCase(Locale.ROOT);
        boolean listed = false;
        for (String h : hosts) {
            if (host.contains(h.toLowerCase(Locale.ROOT))) {
                listed = true;
                break;
            }
        }
        if (!listed) {
            return false;
        }
        byte[] probe = new byte[12];
        for (int i = 0; i < probe.length; i++) {
            probe[i] = (byte) (head[i] ^ KEY[i % KEY.length]);
        }
        String magic = new String(probe, 4, 4, java.nio.charset.StandardCharsets.US_ASCII);
        for (String m : MAGIC) {
            if (m.equals(magic)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public byte[] decode(byte[] body) {
        return xor(body);
    }

    private static byte[] unhex(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }
}
