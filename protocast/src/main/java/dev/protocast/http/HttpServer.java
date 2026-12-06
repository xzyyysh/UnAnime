package dev.protocast.http;

public interface HttpServer {

    void start();

    void stop();

    int port();
}
