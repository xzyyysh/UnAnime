package dev.protocast.disc;

import dev.protocast.http.Log;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

public final class SenderAnnounce {

    private static final String TAG = "announce";
    public static final String SERVICE = "urn:instantbits.com:service:WVCReceiver:1";
    public static final String GROUP = "239.255.255.250";
    public static final int PORT = 1900;
    public static final String ALIVE = "ssdp:alive";
    public static final String BYEBYE = "ssdp:byebye";

    private final String deviceId;
    private final String senderJson;
    private final String iconUrl;
    private final long intervalMs;
    private volatile boolean running;
    private Thread worker;
    private Thread listener;

    public SenderAnnounce(String deviceId, String senderJson, String iconUrl, long intervalMs) {
        this.deviceId = deviceId;
        this.senderJson = senderJson;
        this.iconUrl = iconUrl;
        this.intervalMs = Math.max(1_000L, intervalMs);
    }

    public static String response(String deviceId, String senderJson, String iconUrl) {
        String sender = Base64.getEncoder()
                .encodeToString(senderJson.getBytes(StandardCharsets.UTF_8));
        return "HTTP/1.1 200 OK\r\n"
                + "CACHE-CONTROL: max-age=1800\r\n"
                + "EXT:\r\n"
                + "ST: " + SERVICE + "\r\n"
                + "USN: uuid:" + deviceId + "::" + SERVICE + "\r\n"
                + (iconUrl == null || iconUrl.isEmpty() ? "" : "X-ICON: " + iconUrl + "\r\n")
                + "X-SENDER: " + sender + "\r\n"
                + "\r\n";
    }

    public static String packet(String deviceId, String senderJson, String iconUrl, String nts) {
        String sender = Base64.getEncoder()
                .encodeToString(senderJson.getBytes(StandardCharsets.UTF_8));
        return "NOTIFY * HTTP/1.1\r\n"
                + "HOST: " + GROUP + ":" + PORT + "\r\n"
                + "NT: " + SERVICE + "\r\n"
                + "USN: uuid:" + deviceId + "::" + SERVICE + "\r\n"
                + "NTS: " + nts + "\r\n"
                + (iconUrl == null || iconUrl.isEmpty() ? "" : "X-ICON: " + iconUrl + "\r\n")
                + "X-SENDER: " + sender + "\r\n"
                + "\r\n";
    }

    public void start() {
        if (running) {
            return;
        }
        running = true;
        worker = new Thread(this::loop, "ssdp-announce");
        worker.setDaemon(true);
        worker.start();
        listener = new Thread(this::listen, "ssdp-listen");
        listener.setDaemon(true);
        listener.start();
    }

    public void stop() {
        if (!running) {
            return;
        }
        running = false;
        send(BYEBYE);
        if (worker != null) {
            worker.interrupt();
        }
        if (listener != null) {
            listener.interrupt();
        }
    }

    private void listen() {
        try (MulticastSocket socket = new MulticastSocket(PORT)) {
            socket.setReuseAddress(true);
            socket.joinGroup(new InetSocketAddress(InetAddress.getByName(GROUP), PORT), null);
            socket.setSoTimeout(1_000);
            byte[] buf = new byte[2_048];
            while (running) {
                DatagramPacket packet = new DatagramPacket(buf, buf.length);
                try {
                    socket.receive(packet);
                } catch (SocketTimeoutException e) {
                    continue;
                }
                String text = new String(packet.getData(), 0, packet.getLength(),
                        StandardCharsets.US_ASCII);
                if (!text.startsWith("M-SEARCH")) {
                    continue;
                }
                if (!text.contains(SERVICE) && !text.contains("ssdp:all")) {
                    continue;
                }
                byte[] reply = response(deviceId, senderJson, iconUrl)
                        .getBytes(StandardCharsets.US_ASCII);
                socket.send(new DatagramPacket(reply, reply.length, packet.getSocketAddress()));
                Log.d(TAG, "answered a search from " + packet.getSocketAddress());
            }
        } catch (Exception e) {
            Log.w(TAG, "search listener stopped: " + e.getMessage());
        }
    }

    private void loop() {
        while (running) {
            send(ALIVE);
            try {
                Thread.sleep(intervalMs);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void send(String nts) {
        byte[] payload = packet(deviceId, senderJson, iconUrl, nts).getBytes(StandardCharsets.US_ASCII);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.send(new DatagramPacket(payload, payload.length, InetAddress.getByName(GROUP), PORT));
            Log.d(TAG, "sent " + nts + " for " + deviceId);
        } catch (Exception e) {
            Log.w(TAG, "announce failed: " + e.getMessage());
        }
    }
}
