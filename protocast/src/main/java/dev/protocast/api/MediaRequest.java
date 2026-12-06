package dev.protocast.api;

import java.net.URI;
import java.util.Map;

public final class MediaRequest {

    public enum Delivery { DIRECT, PROXY, HLS_TO_TS }

    public final URI url;
    public final String mime;
    public final String title;
    public final String poster;
    public final Map<String, String> headers;
    public final Delivery delivery;

    public MediaRequest(URI url, String mime, String title, String poster,
                        Map<String, String> headers, Delivery delivery) {
        this.url = url;
        this.mime = mime;
        this.title = title;
        this.poster = poster;
        this.headers = headers == null ? Map.of() : Map.copyOf(headers);
        this.delivery = delivery;
    }

    public static MediaRequest direct(URI url, String mime) {
        return new MediaRequest(url, mime, null, null, Map.of(), Delivery.DIRECT);
    }
}
