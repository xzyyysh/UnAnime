package dev.protocast.media;

import java.net.URI;

public interface SegmentDecoder {

    boolean handles(URI target, byte[] head);

    byte[] decode(byte[] body);
}
