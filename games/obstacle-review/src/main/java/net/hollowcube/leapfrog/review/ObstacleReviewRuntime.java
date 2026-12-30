package net.hollowcube.leapfrog.review;

import com.google.auto.service.AutoService;
import net.hollowcube.common.hud.PlayerHud;
import net.hollowcube.ipc.map.MapData;
import net.hollowcube.ipc.obstacle.ObstacleService;
import net.hollowcube.mapmaker.map.AbstractMapWorld;
import net.hollowcube.mapmaker.map.MapServer;
import net.hollowcube.mapmaker.map.entity.MapEntityType;
import net.hollowcube.mapmaker.map.util.EventUtil;
import net.hollowcube.mapmaker.runtime.MapRuntimeLoader;
import net.hollowcube.mapmaker.runtime.freeform.FreeformMapWorld;
import net.hollowcube.mapmaker.runtime.freeform.FreeformRuntime;
import net.hollowcube.mapmaker.runtime.freeform.FreeformState;
import net.hollowcube.terraform.legacy.event.TerraformPreSpawnEntityEvent;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.event.player.PlayerCustomClickEvent;
import net.minestom.server.event.player.PlayerMoveEvent;
import net.minestom.server.event.player.PlayerTickEndEvent;
import net.minestom.server.event.player.PlayerTickEvent;
import net.minestom.server.potion.Potion;
import net.minestom.server.potion.PotionEffect;

import java.util.BitSet;

public final class ObstacleReviewRuntime implements FreeformRuntime {
    public static final String ID = "obstacle-review";

    @AutoService(MapRuntimeLoader.class)
    public static final class Loader implements MapRuntimeLoader {
        @Override
        public String name() {
            return ID;
        }

        @Override
        public AbstractMapWorld<?, ?> create(MapServer server, MapData map) {
            return new FreeformMapWorld(
                server,
                map,
                world -> new ObstacleReviewRuntime(world, server.api().obstacles)
            );
        }
    }

    private static final Pos WAITING_POINT = new Pos(-32, ReviewSession.BASE_Y, -32);

    private static final Potion DOLPHINS_GRACE = new Potion(
        PotionEffect.DOLPHINS_GRACE,
        0,
        Potion.INFINITE_DURATION,
        Potion.ICON_FLAG
    );

    private final ObstacleService obstacles;

    private final BitSet usedRows = new BitSet();

    ObstacleReviewRuntime(FreeformMapWorld world, ObstacleService obstacles) {
        this.obstacles = obstacles;

        world.itemRegistry().registerSilent(
            new ReviewItem(
                ReviewItem.RESET,
                "hud/hotbar/return_to_checkpoint",
                player -> ReviewSession.forPlayer(player).reset()
            )
        );
        world.itemRegistry().registerSilent(
            new ReviewItem(
                ReviewItem.SPECTATE_ON,
                "hud/hotbar/enter_spectator",
                player -> ReviewSession.forPlayer(player).spectate()
            )
        );
        world.itemRegistry().registerSilent(
            new ReviewItem(
                ReviewItem.SPECTATE_OFF,
                "hud/hotbar/exit_spectator",
                player -> ReviewSession.forPlayer(player).reset()
            )
        );
        world.itemRegistry().registerSilent(
            new ReviewItem(
                ReviewItem.REVIEW,
                "hud/hotbar/rate_map",
                player -> ReviewSession.forPlayer(player).openReview()
            )
        );

        world.eventNode()
            .addChild(EventUtil.READ_ONLY_NODE)
            .addListener(
                TerraformPreSpawnEntityEvent.class,
                event -> event.setConstructor(MapEntityType::create)
            );
        world.eventNode(FreeformState.Playing.class)
            .addListener(PlayerTickEvent.class, ObstacleReviewRuntime::handleTick)
            .addListener(PlayerTickEndEvent.class, ObstacleReviewRuntime::handleClientTick)
            .addListener(PlayerMoveEvent.class, ObstacleReviewRuntime::handleMove)
            .addListener(PlayerCustomClickEvent.class, ObstacleReviewRuntime::handleDialog);
    }

    @Override
    public void configurePlayer(FreeformMapWorld world, Player player) {
        player.setRespawnPoint(WAITING_POINT);
    }

    @Override
    public void configurePlaying(FreeformMapWorld world, Player player) {
        player.setGameMode(GameMode.ADVENTURE);
        player.getInventory().clear();
        player.addEffect(DOLPHINS_GRACE);
        world.itemRegistry().setItemStack(player, ReviewItem.RESET, 0);
        world.itemRegistry().setItemStack(player, ReviewItem.SPECTATE_ON, 1);
        world.itemRegistry().setItemStack(player, ReviewItem.REVIEW, 8);

        int row = usedRows.nextClearBit(0);
        usedRows.set(row);
        player.setTag(ReviewSession.TAG, new ReviewSession(world, obstacles, player, row));
    }

    @Override
    public void resetPlaying(FreeformMapWorld world, Player player) {
        var session = ReviewSession.forPlayer(player);
        player.removeTag(ReviewSession.TAG);
        session.close();
        usedRows.clear(session.row());
    }

    @Override
    public PlayerHud.Module titleHud(FreeformMapWorld world) {
        return player -> {
            var session = ReviewSession.forPlayerOptional(player);
            if (session == null) return null;

            return session.title().render(player);
        };
    }

    private static void handleTick(PlayerTickEvent event) {
        var session = ReviewSession.forPlayer(event.getPlayer());
        session.tick();
    }

    private static void handleClientTick(PlayerTickEndEvent event) {
        var session = ReviewSession.forPlayer(event.getPlayer());
        session.clientTick();
    }

    private static void handleMove(PlayerMoveEvent event) {
        var session = ReviewSession.forPlayer(event.getPlayer());
        session.move(event.getNewPosition(), event.isOnGround());
    }

    private static void handleDialog(PlayerCustomClickEvent event) {
        if (!event.getKey().equals(ReviewDialog.KEY)) return;
        if (!(event.getPayload() instanceof CompoundBinaryTag payload)) return;

        var response = ReviewDialog.parse(payload);
        if (response == null) return;

        ReviewSession.forPlayer(event.getPlayer()).handleReviewUpdate(response);
    }
}
