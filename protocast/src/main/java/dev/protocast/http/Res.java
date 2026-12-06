package dev.protocast.http;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Res {

    private final Map<String, String> headers = new LinkedHashMap<>();
    private final ByteArrayOutputStream body = new ByteArrayOutputStream();
    private int status = 200;

    private InputStream stream;
    private long streamLength = -1;

    public Res status(int code) {
        this.status = code;
        return this;
    }

    public Res header(String name, String value) {
        headers.put(name, value);
        return this;
    }

    public Res body(byte[] bytes) {
        body.reset();
        if (bytes != null) {
            body.writeBytes(bytes);
        }
        return this;
    }

    public Res stream(InputStream in, long length) {
        this.stream = in;
        this.streamLength = length;
        return this;
    }

    public InputStream stream() {
        return stream;
    }

    public long streamLength() {
        return streamLength;
    }

    public Res text(String text) {
        return body(text == null ? new byte[0] : text.getBytes(StandardCharsets.UTF_8));
    }

    public int status() {
        return status;
    }

    public Map<String, String> headers() {
        return headers;
    }

    public byte[] body() {
        return body.toByteArray();
    }
}
