package dev.protocast.disc;

import dev.protocast.api.CastTarget;
import dev.protocast.http.Log;

import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class Mdns implements Provider {

    private static final String TAG = "mdns";
    private static final String SERVICE = "_googlecast._tcp.local";
    private static final String GROUP = "224.0.0.251";
    private static final int PORT = 5353;

    private final Listener listener;
    private final Map<String, CastTarget> known = new LinkedHashMap<>();
    private volatile boolean running;

    public Mdns(Listener listener) {
        this.listener = listener;
    }

    public static String service() {
        return SERVICE;
    }

    public static byte[] query(String service) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0);
        out.write(0);
        out.write(0);
        out.write(0);
        out.write(0);
        out.write(1);
        out.write(0);
        out.write(0);
        out.write(0);
        out.write(0);
        out.write(0);
        out.write(0);
        for (String label : service.split("\\.")) {
            if (label.isEmpty()) {
                continue;
            }
            byte[] b = label.getBytes(StandardCharsets.US_ASCII);
            out.write(b.length);
            out.writeBytes(b);
        }
        out.write(0);
        out.write(0);
        out.write(12);
        out.write(0);
        out.write(1);
        return out.toByteArray();
    }

    @Override
    public void start() {
        if (running) {
            return;
        }
        running = true;
        Thread t = new Thread(this::loop, "mdns");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void stop() {
        running = false;
    }

    @Override
    public void addListener(Listener l) { }

    private void loop() {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(1_500);
            InetAddress group = InetAddress.getByName(GROUP);
            byte[] q = query(SERVICE);
            while (running) {
                socket.send(new DatagramPacket(q, q.length, group, PORT));
                Log.d(TAG, "asked for " + SERVICE);
                long until = System.currentTimeMillis() + 3_000;
                byte[] buf = new byte[4_096];
                while (running && System.currentTimeMillis() < until) {
                    DatagramPacket packet = new DatagramPacket(buf, buf.length);
                    try {
                        socket.receive(packet);
                    } catch (Exception e) {
                        continue;
                    }
                    for (CastTarget t : targets(packet.getData(), packet.getLength(),
                            packet.getAddress().getHostAddress())) {
                        synchronized (known) {
                            if (known.containsKey(t.id)) {
                                continue;
                            }
                            known.put(t.id, t);
                        }
                        Log.i(TAG, "found " + t.name + " at " + t.address);
                        listener.onTargets(List.of(t));
                    }
                }
                Thread.sleep(15_000);
            }
        } catch (Exception e) {
            Log.w(TAG, "mdns stopped: " + e.getMessage());
        }
    }

    static final int A = 1;
    static final int PTR = 12;
    static final int TXT = 16;
    static final int SRV = 33;

    static final class Rr {

        private final String name;
        private final int type;
        private final String text;
        private final String host;
        private final int port;
        private final String address;

        Rr(String name, int type, String text, String host, int port, String address) {
            this.name = name;
            this.type = type;
            this.text = text;
            this.host = host;
            this.port = port;
            this.address = address;
        }

        String name() {
            return name;
        }

        int type() {
            return type;
        }

        String text() {
            return text;
        }

        String host() {
            return host;
        }

        int port() {
            return port;
        }

        String address() {
            return address;
        }
    }

    public static List<CastTarget> targets(byte[] data, int length, String sender) {
        List<Rr> records = parse(data, length);
        Map<String, String> hostAddr = new HashMap<>();
        Map<String, Rr> srvByInstance = new HashMap<>();
        Map<String, String[]> txtByInstance = new HashMap<>();
        List<String> instances = new ArrayList<>();

        for (Rr rr : records) {
            if (rr.type == A && rr.address != null) {
                hostAddr.put(normalise(rr.name), rr.address);
            } else if (rr.type == SRV) {
                srvByInstance.put(normalise(rr.name), rr);
            } else if (rr.type == TXT) {
                txtByInstance.put(normalise(rr.name), rr.text == null ? new String[0] : rr.text.split("\u0000"));
            } else if (rr.type == PTR && rr.text != null && rr.text.toLowerCase(Locale.ROOT).contains("_googlecast")) {
                instances.add(rr.text);
            }
        }

        List<CastTarget> out = new ArrayList<>();
        for (String instance : instances) {
            String key = normalise(instance);
            Rr srv = srvByInstance.get(key);
            String addr = srv != null ? hostAddr.get(normalise(srv.host)) : null;
            String ip = addr != null ? addr : sender;
            int port = srv != null ? srv.port : 8009;
            String name = instance;
            String id = ip + ":" + port;
            String[] txt = txtByInstance.get(key);
            if (txt != null) {
                for (String entry : txt) {
                    if (entry.startsWith("fn=")) {
                        name = entry.substring(3);
                    } else if (entry.startsWith("id=")) {
                        id = entry.substring(3);
                    }
                }
            }
            out.add(new CastTarget(id, name, CastTarget.Kind.CHROMECAST, null, ip + ":" + port));
        }
        return out;
    }

    static List<Rr> parse(byte[] data, int length) {
        List<Rr> out = new ArrayList<>();
        if (length < 12) {
            return out;
        }
        int questions = readShort(data, 4);
        int answers = readShort(data, 6);
        int authority = readShort(data, 8);
        int additional = readShort(data, 10);
        int pos = 12;
        for (int i = 0; i < questions; i++) {
            pos = skipName(data, pos, length);
            pos += 4;
        }
        int total = answers + authority + additional;
        for (int i = 0; i < total && pos + 10 <= length; i++) {
            StringBuilder name = new StringBuilder();
            int next = readName(data, pos, length, name);
            pos = next;
            if (pos + 10 > length) {
                break;
            }
            int type = readShort(data, pos);
            int rdLength = readShort(data, pos + 8);
            int rdStart = pos + 10;
            pos = rdStart + rdLength;
            if (rdStart + rdLength > length) {
                break;
            }
            String text = null;
            String host = null;
            int port = 0;
            String address = null;
            switch (type) {
                case PTR:
                    StringBuilder target = new StringBuilder();
                    readName(data, rdStart, length, target);
                    text = target.toString();
                    break;
                case SRV:
                    port = readShort(data, rdStart + 4);
                    StringBuilder srvHost = new StringBuilder();
                    readName(data, rdStart + 6, length, srvHost);
                    host = srvHost.toString();
                    break;
                case TXT:
                    text = readTxt(data, rdStart, rdLength);
                    break;
                case A:
                    if (rdLength == 4) {
                        address = (data[rdStart] & 0xff) + "." + (data[rdStart + 1] & 0xff) + "."
                                + (data[rdStart + 2] & 0xff) + "." + (data[rdStart + 3] & 0xff);
                    }
                    break;
                default:
                    break;
            }
            out.add(new Rr(name.toString(), type, text, host, port, address));
        }
        return out;
    }

    private static String readTxt(byte[] data, int start, int length) {
        StringBuilder sb = new StringBuilder();
        int pos = start;
        int end = start + length;
        while (pos < end) {
            int len = data[pos] & 0xff;
            pos++;
            if (pos + len > end) {
                break;
            }
            sb.append(new String(data, pos, len, StandardCharsets.UTF_8)).append('\u0000');
            pos += len;
        }
        return sb.toString();
    }

    private static int skipName(byte[] data, int pos, int length) {
        while (pos < length) {
            int len = data[pos] & 0xff;
            if (len == 0) {
                return pos + 1;
            }
            if ((len & 0xc0) == 0xc0) {
                return pos + 2;
            }
            pos += len + 1;
        }
        return pos;
    }

    private static int readName(byte[] data, int pos, int length, StringBuilder out) {
        int guard = 0;
        while (pos < length && guard++ < 128) {
            int len = data[pos] & 0xff;
            if (len == 0) {
                return pos + 1;
            }
            if ((len & 0xc0) == 0xc0) {
                int offset = ((len & 0x3f) << 8) | (data[pos + 1] & 0xff);
                readName(data, offset, length, out);
                return pos + 2;
            }
            if (out.length() > 0) {
                out.append('.');
            }
            out.append(new String(data, pos + 1, Math.min(len, length - pos - 1), StandardCharsets.UTF_8));
            pos += len + 1;
        }
        return pos;
    }

    private static int readShort(byte[] data, int pos) {
        return ((data[pos] & 0xff) << 8) | (data[pos + 1] & 0xff);
    }

    private static String normalise(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT);
    }
}
