package net.hollowcube.apiserver.obstacle;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import net.hollowcube.posthog.PostHog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

final class RaceConfig {
    private static final Logger logger = LoggerFactory.getLogger(RaceConfig.class);

    private static final String FLAG = "obstacle_race_config";
    private static final String NO_USER = new UUID(0, 0).toString();

    int rounds = 3;
    int obstaclesPerRound = 2;
    int finalObstacles = 3;

    int countdownSeconds = 5;
    int resultsSeconds = 10;

    static RaceConfig load() {
        var flag = PostHog.getFeatureFlag(FLAG, NO_USER);
        var payload = flag.getPayload();
        if (!flag.isEnabled() || payload == null) return new RaceConfig();

        try {
            return new Gson().fromJson(payload, RaceConfig.class);
        } catch (JsonSyntaxException e) {
            logger.error("invalid {} payload, using the defaults: {}", FLAG, payload, e);
            return new RaceConfig();
        }
    }
}
