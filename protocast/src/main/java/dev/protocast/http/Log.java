package dev.protocast.http;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public final class Log {

    public enum Level { DEBUG, INFO, WARN, ERROR }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    private static volatile Level level = Level.INFO;
    private static final List<Consumer<String>> SINKS = new CopyOnWriteArrayList<>();

    private Log() { }

    public static void addSink(Consumer<String> sink) {
        if (sink != null) {
            SINKS.add(sink);
        }
    }

    public static void setLevel(Level l) {
        level = l;
    }

    public static Level level() {
        return level;
    }

    public static void d(String tag, String message) {
        write(Level.DEBUG, tag, message, null);
    }

    public static void i(String tag, String message) {
        write(Level.INFO, tag, message, null);
    }

    public static void w(String tag, String message) {
        write(Level.WARN, tag, message, null);
    }

    public static void e(String tag, String message, Throwable error) {
        write(Level.ERROR, tag, message, error);
    }

    private static void write(Level l, String tag, String message, Throwable error) {
        if (l.ordinal() < level.ordinal()) {
            return;
        }
        String line = LocalTime.now().format(TIME) + " " + pad(l.name()) + " [" + tag + "] " + message;
        if (error != null) {
            line = line + " :: " + error.getClass().getSimpleName() + ": " + error.getMessage();
        }
        if (l == Level.ERROR) {
            System.err.println(line);
        } else {
            System.out.println(line);
        }
        for (Consumer<String> sink : SINKS) {
            try {
                sink.accept(line);
            } catch (Exception ignored) { }
        }
    }

    private static String pad(String name) {
        return (name + "     ").substring(0, 5);
    }
}
