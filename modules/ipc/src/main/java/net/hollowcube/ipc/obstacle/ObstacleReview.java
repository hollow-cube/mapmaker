package net.hollowcube.ipc.obstacle;

import net.hollowcube.ipc.map.MapDifficulty;
import net.hollowcube.ipc.map.MapQuality;

public record ObstacleReview(Verdict verdict, MapQuality quality, MapDifficulty difficulty) {

    public enum Verdict {
        ACCEPT,
        DENY,
        SKIP,
        UNKNOWN,
    }
}
