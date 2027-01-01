package net.hollowcube.leapfrog.review;

import net.hollowcube.common.hud.PlayerHud;
import net.hollowcube.common.util.FutureUtil;
import net.hollowcube.common.util.ProtocolVersions;
import net.hollowcube.ipc.map.MapDifficulty;
import net.hollowcube.ipc.map.MapQuality;
import net.hollowcube.ipc.obstacle.ObstacleAttempt;
import net.hollowcube.ipc.obstacle.ObstacleReview;
import net.hollowcube.ipc.obstacle.ObstacleService;
import net.hollowcube.ipc.util.IpcRetry;
import net.hollowcube.leapfrog.Obstacle;
import net.hollowcube.leapfrog.review.item.ToggleSpectatorItem;
import net.hollowcube.mapmaker.map.block.ghost.GhostBlockHolder;
import net.hollowcube.mapmaker.map.timer.PlayerTimers;
import net.hollowcube.mapmaker.misc.TitleHud;
import net.hollowcube.mapmaker.runtime.freeform.FreeformMapWorld;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.RelativeFlags;
import net.minestom.server.network.packet.server.common.ShowDialogPacket;
import net.minestom.server.tag.Tag;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;

import static net.kyori.adventure.text.Component.translatable;

public final class ReviewSession {
    private static final Logger logger = LoggerFactory.getLogger(ReviewSession.class);

    static final Tag<ReviewSession> TAG = Tag.Transient("mapmaker:obstacle_review_session");

    public static ReviewSession forPlayer(Player player) {
        return Objects.requireNonNull(forPlayerOptional(player), "Player is not reviewing");
    }

    static @Nullable ReviewSession forPlayerOptional(Player player) {
        return player.getTag(TAG);
    }

    private static final int SLOT_SPACING = 64;
    private static final int ROW_SPACING = 48;
    static final int BASE_Y = 64;

    private static final PlayerHud.Module EMPTY_TITLE = title(
        TitleHud.small1("reviewing obstacles", NamedTextColor.WHITE)
    );

    private final FreeformMapWorld world;
    private final ObstacleService obstacles;
    private final Player player;
    private final int row;

    private int column;
    private ObstacleSlot slot;
    private @Nullable ObstacleRun run;
    private @Nullable ObstacleAttempt completed;
    private boolean spectating;
    private PlayerHud.Module title = EMPTY_TITLE;
    private MapQuality quality = MapQuality.UNRATED;
    private MapDifficulty difficulty = MapDifficulty.UNRATED;

    private boolean busy;
    private boolean closed;

    ReviewSession(FreeformMapWorld world, ObstacleService obstacles, Player player, int row) {
        this.world = world;
        this.obstacles = obstacles;
        this.player = player;
        this.row = row;
        this.slot = enterSlot();
        loadNext();
    }

    int row() {
        return row;
    }

    PlayerHud.Module title() {
        return title;
    }

    ObstacleSlot slot() {
        return slot;
    }

    @Nullable ObstacleAttempt attempt() {
        if (completed != null) return completed;
        return run != null && run.started() ? run.attempt(protocolVersion()) : null;
    }

    boolean spectating() {
        return spectating;
    }

    boolean busy() {
        return busy;
    }

    void close() {
        closed = true;
        slot.clear();
    }

    void tick() {
        var position = player.getPosition();
        if (!spectating) {
            var timers = PlayerTimers.forPlayerOptional(player);
            if (timers != null) timers.tick();

            if (!slot.contains(position)) reset();
        } else if (position.y() < BASE_Y) {
            var _ = player.teleport(slot.start(), Vec.ZERO, null, RelativeFlags.NONE);
        }
    }

    void clientTick() {
        if (run != null) run.clientTick();
    }

    void move(Pos to, boolean onGround) {
        if (spectating || run == null || !run.move(player.getPosition(), to, onGround)) return;

        completed = run.attempt(protocolVersion());
        spectate();
        openReview();
    }

    public void reset() {
        if (spectating) stopSpectating();
        else if (run != null) run.reset();
        resetTimedBlocks();
        var _ = player.teleport(slot.start(), Vec.ZERO, null, RelativeFlags.NONE);
    }

    public void spectate() {
        spectating = true;
        resetTimedBlocks();
        if (run != null) run = new ObstacleRun(slot);
        player.setAllowFlying(true);
        world.itemRegistry().setItemStack(player, ToggleSpectatorItem.ID_OFF, 1);
    }

    private void resetTimedBlocks() {
        GhostBlockHolder.clear(player, true);
        PlayerTimers.clear(player, true);
    }

    private void stopSpectating() {
        spectating = false;
        player.setFlying(false);
        player.setAllowFlying(false);
        world.itemRegistry().setItemStack(player, ToggleSpectatorItem.ID_ON, 1);
    }

    public void openReview() {
        if (busy) return;

        // if there is no obstacle loaded (the queue was empty), try to load a new one.
        var obstacle = slot.obstacle();
        if (obstacle == null) {
            loadNext();
            return;
        }

        var dialog = ReviewDialog.create(obstacle, attempt(), quality, difficulty);
        player.sendPacket(new ShowDialogPacket(dialog));
    }

    void handleReviewUpdate(ReviewDialog.Response response) {
        var obstacle = slot.obstacle();
        if (busy || obstacle == null || obstacle.id() != response.obstacleId()) return;

        switch (response) {
            case ReviewDialog.Response.Quality(_, var selected) -> {
                quality = selected;
                openReview();
            }
            case ReviewDialog.Response.Difficulty(_, var selected) -> {
                difficulty = selected;
                openReview();
            }
            case ReviewDialog.Response.Submit(_, var verdict) -> {
                player.closeDialog();
                submitReview(obstacle, new ObstacleReview(verdict, quality, difficulty));
            }
        }
    }

    private void submitReview(Obstacle obstacle, ObstacleReview review) {
        var attempt = attempt();
        busy = true;
        FutureUtil.submitVirtual(() -> {
            try {
                IpcRetry.run(
                    () -> obstacles.completeReview(obstacle.id(), player.getUuid(), review, attempt)
                );
                world.scheduler().execute(this::advance);
            } catch (Exception e) {
                logger.error("failed to save review of obstacle {}", obstacle.id(), e);
                world.scheduler().execute(() -> {
                    busy = false;
                    if (!closed) player.sendMessage(translatable("obstacle_review.save_failed"));
                });
            }
        });
    }

    private void advance() {
        if (closed) return;
        resetTimedBlocks();
        slot.clear();
        run = null;
        completed = null;
        stopSpectating();
        title = EMPTY_TITLE;
        quality = MapQuality.UNRATED;
        difficulty = MapDifficulty.UNRATED;
        column++;
        slot = enterSlot();
        loadNext();
    }

    private void loadNext() {
        busy = true;
        FutureUtil.submitVirtual(() -> {
            try {
                var data = obstacles.beginReview(player.getUuid());
                var next = data == null ? null : Obstacle.of(data);
                world.scheduler().execute(() -> place(next));
            } catch (Exception e) {
                logger.error("failed to load an obstacle to review", e);
                world.scheduler().execute(() -> {
                    busy = false;
                    if (!closed) player.sendMessage(translatable("obstacle_review.load_failed"));
                });
            }
        });
    }

    private void place(@Nullable Obstacle next) {
        if (closed) return;
        busy = false;
        if (next == null) {
            player.sendMessage(translatable("obstacle_review.empty"));
            return;
        }

        slot.place(next);
        run = new ObstacleRun(slot);
        title = title(next);
    }

    private ObstacleSlot enterSlot() {
        // The start platform is at negative x, this keeps it inside the slot
        var origin = new BlockVec(
            column * SLOT_SPACING + ObstacleSlot.PLATFORM_LENGTH,
            BASE_Y,
            row * ROW_SPACING
        );
        var next = new ObstacleSlot(world.instance(), origin);
        player.setRespawnPoint(next.start());
        var _ = player.teleport(next.start(), Vec.ZERO, null, RelativeFlags.NONE);
        return next;
    }

    private static PlayerHud.Module title(Obstacle obstacle) {
        return title(
            Component.text()
                .append(TitleHud.small1("reviewing", NamedTextColor.WHITE))
                .appendSpace()
                .append(TitleHud.text1(Component.text(obstacle.name(), TextColor.color(0xF2F2F2))))
                .appendSpace()
                .append(TitleHud.small1("by", TextColor.color(0xB0B0B0)))
                .appendSpace()
                .append(TitleHud.text1(obstacle.owner().displayName().render()))
                .build()
        );
    }

    private static PlayerHud.Module title(Component text) {
        return TitleHud.module(TitleHud.line1(text), TitleHud.ADDRESS_LINE);
    }

    private int protocolVersion() {
        return ProtocolVersions.getProtocolVersion(player);
    }
}
