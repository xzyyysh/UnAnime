package dev.protocast.disc;

import dev.protocast.api.CastTarget;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public final class Targets implements Provider {

    private final Map<String, CastTarget> byId = new ConcurrentHashMap<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    @Override
    public void start() { }

    @Override
    public void stop() {
        byId.clear();
        notifyListeners();
    }

    @Override
    public void addListener(Listener listener) {
        listeners.add(listener);
    }

    public void put(CastTarget target) {
        if (target != null && target.id != null) {
            byId.put(target.id, target);
            notifyListeners();
        }
    }

    public void remove(String id) {
        if (id != null && byId.remove(id) != null) {
            notifyListeners();
        }
    }

    public List<CastTarget> all() {
        return new ArrayList<>(byId.values());
    }

    public CastTarget get(String id) {
        return byId.get(id);
    }

    private void notifyListeners() {
        List<CastTarget> snapshot = all();
        for (Listener l : listeners) {
            l.onTargets(snapshot);
        }
    }
}
