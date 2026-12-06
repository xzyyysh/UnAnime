package dev.protocast.disc;

import dev.protocast.api.CastTarget;
import dev.protocast.http.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SsdpDial implements Provider {

    private static final String TAG = "dial";
    private static final String GROUP = "239.255.255.250";
    private static final int PORT = 1900;
    public static final String SERVICE = "urn:dial-multiscreen-org:service:dial:1";

    private static final Pattern LOCATION = Pattern.compile("(?i)^location:\\s*(\\S+)", Pattern.MULTILINE);
    private static final Pattern TAG_VALUE = Pattern.compile("<%s>([^<]*)</%s>");

    private final Listener listener;
    private final Set<String> known = new HashSet<>();
    private volatile boolean running;
    private Thread worker;

    public SsdpDial(Listener listener) {
        this.listener = listener;
    }

    public static String searchPacket() {
        return "M-SEARCH * HTTP/1.1\r\n"
                + "HOST: " + GROUP + ":" + PORT + "\r\n"
                + "MAN: \"ssdp:discover\"\r\n"
                + "MX: 3\r\n"
                + "ST: " + SERVICE + "\r\n"
                + "\r\n";
    }

    public static CastTarget parse(String xml, String location) {
        if (xml == null || xml.isEmpty()) {
            return null;
        }
        String udn = value(xml, "UDN");
        if (udn.isEmpty()) {
            udn = value(xml, "udn");
        }
        String name = value(xml, "friendlyName");
        if (name.isEmpty()) {
            name = value(xml, "modelName");
        }
        String model = value(xml, "modelName");
        String brand = value(xml, "manufacturer");
        if (name.isEmpty() && model.isEmpty()) {
            return null;
        }
        if (name.isEmpty()) {
            name = brand.isEmpty() ? model : brand + " " + model;
        }
        String base = baseOf(location);
        String id = udn.isEmpty() ? base : udn;
        return new CastTarget(id, name, CastTarget.Kind.DIAL, null, base);
    }

    public static String baseOf(String location) {
        try {
            URL url = new URL(location);
            String port = url.getPort() == -1 ? "" : ":" + url.getPort();
            return url.getProtocol() + "://" + url.getHost() + port;
        } catch (Exception e) {
            return location;
        }
    }

    @Override
    public void start() {
        if (running) {
            return;
        }
        running = true;
        worker = new Thread(this::loop, "ssdp-dial");
        worker.setDaemon(true);
        worker.start();
    }

    @Override
    public void stop() {
        running = false;
        if (worker != null) {
            worker.interrupt();
        }
    }

    @Override
    public void addListener(Listener l) { }

    private void loop() {
        while (running) {
            try {
                search();
            } catch (Exception e) {
                Log.w(TAG, "ssdp search failed: " + e.getMessage());
            }
            try {
                Thread.sleep(20_000);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void search() throws Exception {
        byte[] payload = searchPacket().getBytes(StandardCharsets.US_ASCII);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(1_200);
            socket.send(new DatagramPacket(payload, payload.length, InetAddress.getByName(GROUP), PORT));
            Log.d(TAG, "sent M-SEARCH for dial");

            byte[] buf = new byte[2_048];
            Set<String> locations = new HashSet<>();
            long until = System.currentTimeMillis() + 2_500;
            while (System.currentTimeMillis() < until) {
                DatagramPacket reply = new DatagramPacket(buf, buf.length);
                try {
                    socket.receive(reply);
                } catch (SocketTimeoutException e) {
                    continue;
                }
                String text = new String(reply.getData(), 0, reply.getLength(), StandardCharsets.ISO_8859_1);
                Matcher m = LOCATION.matcher(text);
                if (m.find()) {
                    locations.add(m.group(1).trim());
                }
            }
            for (String location : locations) {
                probe(location);
            }
        }
    }

    private void probe(String location) {
        try {
            URL url = new URL(location);
            try (InputStream in = url.openStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                in.transferTo(out);
                CastTarget target = parse(out.toString(StandardCharsets.UTF_8), location);
                if (target == null) {
                    return;
                }
                synchronized (known) {
                    if (!known.add(target.id)) {
                        Log.d(TAG, "already know " + target.name);
                        return;
                    }
                }
                Log.i(TAG, "found " + target.name + " at " + target.address);
                listener.onTargets(java.util.List.of(target));
            }
        } catch (Exception e) {
            Log.d(TAG, "no dial description at " + location + ": " + e.getMessage());
        }
    }

    private static String value(String xml, String tag) {
        Pattern p = Pattern.compile(String.format(Locale.ROOT, TAG_VALUE.pattern(), tag, tag));
        Matcher m = p.matcher(xml);
        return m.find() ? m.group(1).trim() : "";
    }
}
