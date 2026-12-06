package dev.protocast.db;

import java.util.List;

public interface DeviceDao {

    void upsert(Device device);

    List<Device> all();

    void remove(String id);
}
