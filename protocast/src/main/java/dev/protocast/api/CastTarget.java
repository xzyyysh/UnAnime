package dev.protocast.api;

public final class CastTarget {

    public enum Kind { WEB_RECEIVER, CHROMECAST, TV_APP, ROKU, DLNA, AIRPLAY, DIAL }

    public final String id;
    public final String name;
    public final Kind kind;
    public final String icon;
    public final String address;

    public CastTarget(String id, String name, Kind kind, String icon, String address) {
        this.id = id;
        this.name = name;
        this.kind = kind;
        this.icon = icon;
        this.address = address;
    }

    @Override public String toString() {
        return "CastTarget{" + kind + " " + name + " " + id + "}";
    }
}
