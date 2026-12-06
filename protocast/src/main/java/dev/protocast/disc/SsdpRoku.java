package dev.protocast.disc;

import dev.protocast.api.CastTarget;
import dev.protocast.http.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SsdpRoku implements Provider {

    private static final String TAG = "roku";
    private static final String GROUP = "239.255.255.250";
    private static final int PORT = 1900;

    private static final Pattern LOCATION = Pattern.compile("(?i)^location:\\s*(\\S+)", Pattern.MULTILINE);
    private static final Pattern TAG_VALUE = Pattern.compile("<%s>([^<]*)</%s>");

    private final Listener listener;
    private final Set<String> known = new HashSet<>();
    private volatile boolean running;
    private Thread worker;

    public SsdpRoku(Listener listener) {
        this.listener = listener;
    }

    public static String searchPacket() {
        return "M-SEARCH * HTTP/1.1\r\n"
                + "HOST: " + GROUP + ":" + PORT + "\r\n"
                + "MAN: \"ssdp:discover\"\r\n"
                + "MX: 3\r\n"
                + "ST: roku:ecp\r\n"
                + "\r\n";
    }

    public static CastTarget parse(String xml, String host) {
        if (xml == null) {
            return null;
        }
        String udn = value(xml, "udn");
        String name = value(xml, "friendly-device-name");
        String model = value(xml, "model-number");
        String serial = value(xml, "serial-number");
        String id = !udn.isEmpty() ? udn : !serial.isEmpty() ? serial : host;
        if (name.isEmpty()) {
            name = model.isEmpty() ? "roku" : model;
        }
        return new CastTarget(id, name, CastTarget.Kind.ROKU, null, "http://" + host + ":8060");
    }

    @Override
    public void start() {
        if (running) {
            return;
        }
        running = true;
        worker = new Thread(this::loop, "ssdp-roku");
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
                Thread.sleep(15_000);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void search() throws Exception {
        byte[] payload = searchPacket().getBytes(StandardCharsets.US_ASCII);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(1_200);
            InetAddress group = InetAddress.getByName(GROUP);
            socket.send(new DatagramPacket(payload, payload.length, group, PORT));
            Log.d(TAG, "sent M-SEARCH for roku:ecp");

            byte[] buf = new byte[2_048];
            Set<String> hosts = new HashSet<>();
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
                    hosts.add(hostOf(m.group(1)));
                } else {
                    hosts.add(reply.getAddress().getHostAddress());
                }
            }
            for (String host : hosts) {
                probe(host);
            }
        }
    }

    private static String hostOf(String location) {
        try {
            return new URL(location).getHost();
        } catch (Exception e) {
            return location;
        }
    }

    private void probe(String host) {
        try {
            URL url = new URL("http://" + host + ":8060/query/device-info");
            try (InputStream in = url.openStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                in.transferTo(out);
                CastTarget target = parse(out.toString(StandardCharsets.UTF_8), host);
                if (target == null) {
                    return;
                }
                synchronized (known) {
                    if (!known.add(target.id)) {
                        return;
                    }
                }
                Log.i(TAG, "found " + target.name + " at " + host);
                listener.onTargets(java.util.List.of(target));
            }
        } catch (Exception e) {
            Log.d(TAG, "no device-info on " + host + ": " + e.getMessage());
        }
    }

    private static String value(String xml, String tag) {
        Pattern p = Pattern.compile(String.format(Locale.ROOT, TAG_VALUE.pattern(), tag, tag));
        Matcher m = p.matcher(xml);
        return m.find() ? m.group(1).trim() : "";
    }

    public static CastTarget probeNow(String host) throws Exception {
        URL url = new URL("http://" + host + ":8060/query/device-info");
        try (InputStream in = url.openStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            in.transferTo(out);
            return parse(out.toString(StandardCharsets.UTF_8), host);
        }
    }

    static InetSocketAddress group() {
        try {
            return new InetSocketAddress(InetAddress.getByName(GROUP), PORT);
        } catch (Exception e) {
            return null;
        }
    }
}
