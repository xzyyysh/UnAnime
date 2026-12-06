package dev.protocast.ctl;

public interface ControlChannel {

    void send(String json);

    String poll(long timeoutMs) throws InterruptedException;
}
