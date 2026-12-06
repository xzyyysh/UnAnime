package dev.protocast.disc;

import dev.protocast.api.CastTarget;
import java.util.List;

public interface Provider {

    interface Listener {
        void onTargets(List<CastTarget> targets);
    }

    void start();

    void stop();

    void addListener(Listener listener);
}
