package net.hollowcube.leapfrog.race;

import net.hollowcube.common.util.FutureUtil;
import net.hollowcube.ipc.obstacle.ObstacleInfo;
import net.hollowcube.ipc.obstacle.RaceLayout;
import net.hollowcube.leapfrog.Obstacle;
import net.hollowcube.mapmaker.runtime.phase.Phase;
import net.hollowcube.mapmaker.runtime.phase.PhaseSeries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;

import static net.kyori.adventure.text.Component.translatable;

final class LobbyPhase extends Phase {
    private static final Logger logger = LoggerFactory.getLogger(LobbyPhase.class);

    private final RaceWorld world;
    private final PhaseSeries game;

    private boolean loading, loaded;
    private boolean starting;

    LobbyPhase(RaceWorld world, PhaseSeries game) {
        this.world = world;
        this.game = game;

        eventNode().addListener(StartMatchEvent.class, _ -> handleStartMatch());
    }

    @Override
    protected void start() {
        load();
    }

    private void handleStartMatch() {
        starting = true;
        if (loaded) finish();
        else if (!loading) load();
    }

    private void load() {
        loading = true;
        FutureUtil.submitVirtual(() -> {
            try {
                var layout = world.obstacles().createRace();
                var rounds = loadRounds(layout.rounds());
                scheduler().execute(() -> {
                    loading = false;
                    loaded = true;
                    game.add(
                        new MatchPhase(
                            world,
                            layout.intermissionSeconds(),
                            layout.countdownSeconds(),
                            layout.lateHeartSeconds(),
                            rounds
                        )
                    );
                    game.add(new ResultsPhase(layout.resultsSeconds()));
                    if (starting) finish();
                });
            } catch (Exception e) {
                logger.error("failed to load a match", e);
                scheduler().execute(() -> {
                    loading = false;
                    starting = false;
                    world.instance().sendMessage(translatable("obstacle_race.load_failed"));
                });
            }
        });
    }

    private List<Round> loadRounds(List<RaceLayout.Round> rounds) throws IOException {
        var infos = rounds.stream()
            .flatMap(round -> round.obstacles().stream())
            .distinct()
            .toList();

        var obstacles = new HashMap<Integer, Obstacle>();
        var ids = infos.stream().map(ObstacleInfo::id).toList();
        for (var obstacle : Obstacle.readAll(infos, world.obstacles().getBlocks(ids)))
            obstacles.put(obstacle.id(), obstacle);

        return rounds.stream()
            .map(
                round -> new Round(
                    round.obstacles().stream().map(info -> obstacles.get(info.id())).toList(),
                    round.seconds(),
                    round.requiredPercent()
                )
            )
            .toList();
    }
}
