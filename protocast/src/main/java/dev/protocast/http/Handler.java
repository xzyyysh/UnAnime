package dev.protocast.http;

public interface Handler {

    void handle(Req req, Res res) throws Exception;
}
