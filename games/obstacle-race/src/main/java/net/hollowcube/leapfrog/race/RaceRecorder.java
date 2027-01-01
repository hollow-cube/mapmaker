package net.hollowcube.leapfrog.race;

import net.hollowcube.common.util.FutureUtil;
import net.hollowcube.common.util.ProtocolVersions;
import net.hollowcube.ipc.obstacle.ObstacleInfo;
import net.hollowcube.ipc.obstacle.RaceLayout;
import net.hollowcube.ipc.obstacle.RaceResult;
import net.hollowcube.ipc.util.IpcRetry;
import net.minestom.server.entity.Player;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/// collects match info to report at the end of the game
/// probably info subject to change i (matt) just want to get something for now
/// for difficulty and time estimation mostly
final class RaceRecorder {
    private static final Logger logger = LoggerFactory.getLogger(RaceRecorder.class);

    private final RaceWorld world;
    private final RaceResult.Layout layout;
    private final Instant startedAt = Instant.now();
    private final List<RaceResult.PlayerResult> players = new ArrayList<>();

    RaceRecorder(RaceWorld world, RaceLayout layout) {
        this.world = world;
        this.layout = new RaceResult.Layout(
            layout.rounds().stream().map(RaceRecorder::round).toList(),
            layout.intermissionSeconds(),
            layout.countdownSeconds(),
            layout.lateHeartSeconds()
        );
    }

    private static RaceResult.Round round(RaceLayout.Round round) {
        return new RaceResult.Round(
            round.obstacles().stream().map(ObstacleInfo::id).toList(),
            round.seconds(),
            round.requiredPercent()
        );
    }

    void add(Player player, RacingState racing, int place, int round) {
        int protocolVersion = ProtocolVersions.getProtocolVersion(player);
        players.add(
            new RaceResult.PlayerResult(
                player.getUuid(),
                place,
                round,
                racing.raceTicks(),
                racing.hearts(),
                protocolVersion,
                racing.attempts(world.course(), protocolVersion)
            )
        );
    }

    void save() {
        var result = new RaceResult(
            UUID.randomUUID(),
            layout,
            startedAt,
            Instant.now(),
            List.copyOf(players)
        );
        FutureUtil.submitVirtual(() -> {
            try {
                IpcRetry.run(() -> world.obstacles().recordRace(result));
            } catch (Exception e) {
                logger.error("failed to save race {}", result.id(), e);
            }
        });
    }
}
