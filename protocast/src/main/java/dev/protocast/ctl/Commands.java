package dev.protocast.ctl;

import java.util.LinkedHashMap;
import java.util.Map;

public final class Commands {

    private Commands() { }

    public static String loadMedia(String url, String mime, String kind, String corsServer,
                                   boolean hasNext, boolean hasPrevious, Map<String, Object> extra) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cmd", Cmd.LOAD_MEDIA);
        m.put("media", kind == null ? Cmd.MEDIA_VIDEO : kind);
        m.put("url", url);
        if (mime != null) {
            m.put("mimeType", mime);
        }
        m.put("corsOn", false);
        if (corsServer != null) {
            m.put("corsServer", corsServer);
        }
        m.put("hasNext", hasNext);
        m.put("hasPrevious", hasPrevious);
        if (extra != null) {
            m.putAll(extra);
        }
        return Json.write(m);
    }

    public static String setVolume(double level) {
        double clamped = Math.max(0d, Math.min(1d, level));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cmd", Cmd.VOLUME_SET);
        m.put("volume", clamped);
        return Json.write(m);
    }

    public static String setPosition(long positionMs) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cmd", Cmd.POSITION_SET);
        m.put("position", Math.max(0L, positionMs));
        return Json.write(m);
    }

    public static String kindOf(String mime) {
        if (mime != null) {
            if (mime.startsWith("audio")) {
                return Cmd.MEDIA_AUDIO;
            }
            if (mime.startsWith("image")) {
                return Cmd.MEDIA_IMAGE;
            }
        }
        return Cmd.MEDIA_VIDEO;
    }

    public static String pause() {
        return bare(Cmd.PAUSE);
    }

    public static String play() {
        return bare(Cmd.PLAY);
    }

    public static String stop() {
        return bare(Cmd.STOP);
    }

    public static String getVolume() {
        return bare(Cmd.VOLUME_GET);
    }

    public static String getPosition() {
        return bare(Cmd.POSITION_GET);
    }

    public static String getMedia() {
        return bare(Cmd.GET_MEDIA);
    }

    public static String getDeviceInfo() {
        return bare(Cmd.GET_DEVICE_INFO);
    }

    public static String disconnect() {
        return bare(Cmd.DISCONNECT);
    }

    public static String playNext() {
        return bare(Cmd.PLAY_NEXT);
    }

    public static String playPrevious() {
        return bare(Cmd.PLAY_PREVIOUS);
    }

    public static String subtitles(String url) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cmd", Cmd.SUBTITLES_SET);
        m.put("url", url);
        return Json.write(m);
    }

    public static String stopSubtitles() {
        return bare(Cmd.SUBTITLES_STOP);
    }

    public static String audioTrack(Map<String, Object> fields) {
        return withFields(Cmd.AUDIO_TRACK_SET, fields);
    }

    public static String textTrack(Map<String, Object> fields) {
        return withFields(Cmd.TEXT_TRACK_SET, fields);
    }

    public static String logLevel(String level, String type) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cmd", Cmd.LOG_LEVEL_SET);
        m.put("level", level);
        m.put("type", type);
        return Json.write(m);
    }

    public static String zoom(double ratio) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cmd", Cmd.ZOOM);
        m.put("zoom", ratio);
        return Json.write(m);
    }

    public static String restoreZoom() {
        return bare(Cmd.ZOOM_RESTORE);
    }

    public static String rotate(int degrees) {
        return bare(degrees == 0 ? Cmd.ROTATE_RESTORE : degrees > 0 ? Cmd.ROTATE_CW : Cmd.ROTATE_CCW);
    }

    private static String withFields(String cmd, Map<String, Object> fields) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cmd", cmd);
        if (fields != null) {
            m.putAll(fields);
        }
        return Json.write(m);
    }

    public static String setSpeed(double speed) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cmd", Cmd.SPEED_SET);
        m.put("speed", speed);
        return Json.write(m);
    }

    private static String bare(String cmd) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cmd", cmd);
        return Json.write(m);
    }
}
