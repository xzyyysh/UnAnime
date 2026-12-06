package dev.protocast.ctl;

public final class ReceiverSession {

    private final long graceMs;
    private String owner;
    private long ownerUntil;
    private boolean connected;
    private boolean longPoll;

    public ReceiverSession(long graceMs) {
        this.graceMs = graceMs;
    }

    public synchronized boolean connect(String clientId, long now) {
        if (clientId == null || clientId.isEmpty()) {
            return false;
        }
        if (connected && clientId.equals(owner)) {
            ownerUntil = now + graceMs;
            return true;
        }
        if (connected && owner != null && now < ownerUntil) {
            return false;
        }
        connected = true;
        owner = clientId;
        ownerUntil = now + graceMs;
        return true;
    }

    public synchronized boolean owns(String clientId) {
        return connected && owner != null && owner.equals(clientId);
    }

    public synchronized void disconnect() {
        connected = false;
        owner = null;
        ownerUntil = 0L;
    }

    public synchronized boolean connected() {
        return connected;
    }

    public synchronized String owner() {
        return owner;
    }

    public synchronized void longPoll(boolean value) {
        this.longPoll = value;
    }

    public synchronized boolean longPoll() {
        return longPoll;
    }
}
