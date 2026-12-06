package dev.protocast.db;

import dev.protocast.api.CastTarget;

public final class Device {

    public final String id;
    public final String name;
    public final CastTarget.Kind kind;
    public final String icon;
    public final String address;
    public final long lastSeen;

    public Device(String id, String name, CastTarget.Kind kind, String icon,
                  String address, long lastSeen) {
        this.id = id;
        this.name = name;
        this.kind = kind;
        this.icon = icon;
        this.address = address;
        this.lastSeen = lastSeen;
    }

    public CastTarget toTarget() {
        return new CastTarget(id, name, kind, icon, address);
    }
}
