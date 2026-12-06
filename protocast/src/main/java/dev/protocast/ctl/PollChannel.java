package dev.protocast.ctl;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public final class PollChannel implements ControlChannel {

    private final LinkedBlockingQueue<String> queue = new LinkedBlockingQueue<>();

    @Override
    public void send(String json) {
        if (json != null) {
            queue.offer(json);
        }
    }

    @Override
    public String poll(long timeoutMs) throws InterruptedException {
        if (timeoutMs <= 0) {
            return queue.poll();
        }
        return queue.poll(timeoutMs, TimeUnit.MILLISECONDS);
    }

    public void clear() {
        queue.clear();
    }

    public int size() {
        return queue.size();
    }
}
