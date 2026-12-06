package dev.protocast.media;

import dev.protocast.http.Handler;
import dev.protocast.http.Req;
import dev.protocast.http.Res;

public final class CorsHandler implements Handler {

    private final Handler inner;

    public CorsHandler(Handler inner) {
        this.inner = inner;
    }

    @Override
    public void handle(Req req, Res res) throws Exception {
        inner.handle(req, res);
        res.header("Access-Control-Allow-Origin", "*")
                .header("Access-Control-Allow-Headers", "range, content-type, origin, referer")
                .header("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS")
                .header("Access-Control-Expose-Headers", "content-range, content-length, accept-ranges")
                .header("Cross-Origin-Resource-Policy", "cross-origin");
    }
}
