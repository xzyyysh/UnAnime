package dev.protocast.ctl;

public final class Cmd {

    public static final String MEDIA = "media";
    public static final String LOAD_MEDIA = "loadMedia";
    public static final String STATE = "state";
    public static final String VOLUME = "volume";
    public static final String POSITION = "position";
    public static final String POSITION_SET = "setPosition";
    public static final String POSITION_GET = "sendPosition";
    public static final String VOLUME_SET = "setVolume";
    public static final String VOLUME_GET = "getVolume";
    public static final String PLAY = "play";
    public static final String STOP = "stop";
    public static final String SPEED_SET = "setSpeed";
    public static final String PAUSE = "pause";
    public static final String PLAY_NEXT = "playNext";
    public static final String PLAY_PREVIOUS = "playPrevious";
    public static final String SUBTITLES_SET = "setSubtitles";
    public static final String SUBTITLES_STOP = "stopSubtitles";
    public static final String TEXT_TRACK_SET = "setTextTrack";
    public static final String AUDIO_TRACK_SET = "setAudioTrack";
    public static final String SUBTITLE_STYLE_SET = "setSubtitleStyle";
    public static final String LOG_LEVEL_SET = "setLogLevel";
    public static final String ROTATE_CW = "rotateClockwise";
    public static final String ROTATE_CCW = "rotateCounterClockwise";
    public static final String ROTATE_RESTORE = "rotateRestore";
    public static final String ZOOM = "zoom";
    public static final String ZOOM_RESTORE = "restoreZoom";
    public static final String GET_MEDIA = "getMedia";
    public static final String MEDIA_VIDEO = "video";
    public static final String MEDIA_AUDIO = "audio";
    public static final String MEDIA_IMAGE = "image";
    public static final String GET_DEVICE_INFO = "getDeviceInfo";
    public static final String DISCONNECT = "disconnect";
    public static final String PING = "ping";
    public static final String ERROR = "error";
    public static final String LOG = "log";

    private Cmd() { }
}
