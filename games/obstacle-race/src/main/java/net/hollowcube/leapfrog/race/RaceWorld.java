package net.hollowcube.leapfrog.race;

import com.google.auto.service.AutoService;
import net.hollowcube.common.hud.PlayerHud;
import net.hollowcube.ipc.map.MapData;
import net.hollowcube.ipc.obstacle.ObstacleService;
import net.hollowcube.leapfrog.race.item.ReturnToCheckpointItem;
import net.hollowcube.leapfrog.race.item.StartMatchItem;
import net.hollowcube.mapmaker.map.AbstractMapWorld;
import net.hollowcube.mapmaker.map.MapServer;
import net.hollowcube.mapmaker.map.util.EventUtil;
import net.hollowcube.mapmaker.misc.TitleHud;
import net.hollowcube.mapmaker.runtime.MapRuntimeLoader;
import net.hollowcube.mapmaker.runtime.phase.Phase;
import net.hollowcube.mapmaker.runtime.phase.PhaseSeries;
import net.hollowcube.mapmaker.runtime.phase.PhasedMapWorld;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.WorldBorder;

public final class RaceWorld extends PhasedMapWorld<RaceState, RaceWorld> {
    public static final String ID = "obstacle-race";

    @AutoService(MapRuntimeLoader.class)
    public static final class Loader implements MapRuntimeLoader {
        @Override
        public String name() {
            return ID;
        }

        @Override
        public AbstractMapWorld<?, ?> create(MapServer server, MapData map) {
            return new RaceWorld(server, map, server.api().obstacles);
        }
    }

    private final ObstacleService obstacles;
    private final Course course;

    RaceWorld(MapServer server, MapData map, ObstacleService obstacles) {
        super(server, map, RaceState.class);
        this.obstacles = obstacles;
        this.course = new Course(instance());

        itemRegistry().registerSilent(StartMatchItem.INSTANCE);
        itemRegistry().registerSilent(ReturnToCheckpointItem.INSTANCE);

        RaceState.setup(this);
        eventNode().addChild(EventUtil.READ_ONLY_NODE).addChild(EventUtil.TERRAFORM_ENTITIES_NODE);
    }

    ObstacleService obstacles() {
        return obstacles;
    }

    Course course() {
        return course;
    }

    @Override
    protected Phase createRootPhase() {
        var game = new PhaseSeries();
        game.add(new LobbyPhase(this, game));
        return game;
    }

    @Override
    protected void configureInstance() {
        super.configureInstance();
        instance().setWorldBorder(WorldBorder.DEFAULT_BORDER);
    }

    @Override
    protected void loadWorldData() {}

    @Override
    protected RaceState configurePlayer(Player player) {
        player.setRespawnPoint(course.first().spawnPoint());
        return new RaceState.Waiting();
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean shouldTriggerTimedBlocks(Player player) {
        return getPlayerState(player) instanceof RaceState.Racing;
    }

    @Override
    protected PlayerHud.Module createTitleHud() {
        return TitleHud.playing(server().api().players, map());
    }
}
