package dev.protocast.http;

import java.util.Map;

public final class Req {

    public final String method;
    public final String path;
    public final Map<String, String> headers;
    public final Map<String, String> query;
    public final byte[] body;

    public Req(String method, String path, Map<String, String> headers,
               Map<String, String> query, byte[] body) {
        this.method = method;
        this.path = path;
        this.headers = headers;
        this.query = query;
        this.body = body == null ? new byte[0] : body;
    }

    public String header(String name) {
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) {
                return e.getValue();
            }
        }
        return null;
    }

    public String query(String name) {
        return query.get(name);
    }
}
