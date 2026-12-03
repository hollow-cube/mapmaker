package net.hollowcube.mapmaker.event.christmas;

import net.hollowcube.common.util.FutureUtil;
import net.hollowcube.common.util.dfu.ExtraCodecs;
import net.hollowcube.compat.axiom.AxiomPlayer;
import net.hollowcube.mapmaker.chat.ChatAutoCompleter;
import net.hollowcube.mapmaker.cosmetic.Cosmetic;
import net.hollowcube.mapmaker.map.AbstractMapWorld;
import net.hollowcube.mapmaker.map.MapWorld;
import net.hollowcube.mapmaker.map.entity.marker.MarkerEntity;
import net.hollowcube.mapmaker.map.entity.object.ObjectEntityHandler;
import net.hollowcube.mapmaker.map.event.MapPlayerStateChangeEvent;
import net.hollowcube.mapmaker.runtime.hub.entity.NpcItemModel;
import net.hollowcube.mapmaker.runtime.parkour.ParkourMapWorld;
import net.hollowcube.mapmaker.runtime.parkour.ParkourState;
import net.kyori.adventure.nbt.NumberBinaryTag;
import net.kyori.adventure.nbt.StringBinaryTag;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.codec.Codec;
import net.minestom.server.codec.Result;
import net.minestom.server.codec.StructCodec;
import net.minestom.server.collision.BoundingBox;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.metadata.other.InteractionMeta;
import net.minestom.server.event.EventFilter;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.entity.EntityAttackEvent;
import net.minestom.server.event.player.PlayerEntityInteractEvent;
import net.minestom.server.event.trait.InstanceEvent;
import net.minestom.server.network.packet.server.SendablePacket;
import net.minestom.server.network.packet.server.play.ParticlePacket;
import net.minestom.server.network.packet.server.play.SoundEffectPacket;
import net.minestom.server.particle.Particle;
import net.minestom.server.sound.SoundEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static net.hollowcube.mapmaker.player.LocalPlayer.localPlayer;

public final class PresentMarkerHandler extends ObjectEntityHandler {
    public static final String ID = "mapmaker:present";

    private record Data(double scale, int day) {
        static final StructCodec<Data> CODEC = StructCodec.struct(
            "scale",
            ExtraCodecs.clamppedDouble(0.25, 8).optional(1.0),
            Data::scale,
            // Only needed when the map has more than one present (hub)
            "day",
            Codec.INT.optional(0),
            Data::day,
            Data::new
        );
    }

    private static final int UPDATE_INTERVAL = 10;
    private static final int PARTICLE_INTERVAL = 20;
    private static final double PARTICLE_RANGE = 16;
    // The hub raises the client's entity interaction range, so reach is checked here.
    private static final double REACH = 6;
    private static final float DEFAULT_YAW = 45;

    private final MapWorld world;
    private final boolean isEditor;
    private final NpcItemModel model;
    private final @Nullable Entity hitbox;
    private final @Nullable EventNode<InstanceEvent> events;

    private double scale = 1;
    private int markerDay = 0;
    private float yaw = DEFAULT_YAW;
    private float pitch = 0;
    private boolean touch = false;
    private Set<Player> touching = Set.of();
    private Vec center = Vec.ZERO;
    private @Nullable ChristmasConfig config;
    private ChristmasConfig.@Nullable Day day;
    private List<SendablePacket> unfoundParticles = List.of();
    private long ticks = 0;

    public PresentMarkerHandler(MarkerEntity entity) {
        super(ID, entity);
        this.world = Objects.requireNonNull(MapWorld.forInstance(entity.getInstance()));
        this.isEditor = world.canEdit(null);

        this.model = new Model();
        this.model.setModel(PresentModels.forDay(0));
        this.model.updateViewableRule(this::canSee);

        if (isEditor) {
            this.hitbox = null;
            this.events = null;
        } else {
            this.hitbox = new Entity(EntityType.INTERACTION) {
                @Override
                protected void movementTick() {
                    // Intentionally do nothing
                }
            };
            this.hitbox.setNoGravity(true);
            ((InteractionMeta) this.hitbox.getEntityMeta()).setResponse(true);
            this.hitbox.updateViewableRule(this::canSee);

            this.events = EventNode.type("present-" + entity.getUuid(), EventFilter.INSTANCE)
                .addListener(PlayerEntityInteractEvent.class, event -> {
                    if (event.getTarget() == hitbox) click(event.getPlayer());
                })
                .addListener(MapPlayerStateChangeEvent.class, _ -> {
                    model.updateViewableRule();
                    hitbox.updateViewableRule();
                })
                .addListener(EntityAttackEvent.class, event -> {
                    if (event.getTarget() == hitbox && event.getEntity() instanceof Player player)
                        click(player);
                });
            world.eventNode().addChild(this.events);
        }

        readData(null);
        refreshDay();
        updateCenter(entity.getPosition());
        model.setInstance(entity.getInstance(), new Pos(center));
        if (hitbox != null) hitbox.setInstance(entity.getInstance(), hitboxPosition());
    }

    @Override
    public void onDataChange(@Nullable Player player) {
        readData(player);
        refreshDay();
        onPositionChange(entity.getPosition());
    }

    @Override
    public void onPositionChange(Pos newPosition) {
        updateCenter(newPosition);
        model.teleport(new Pos(center));
        if (hitbox != null) hitbox.teleport(hitboxPosition());
    }

    private void readData(@Nullable Player player) {
        var result = entity.getData(Data.CODEC);
        if (!(result instanceof Result.Ok(var data))) {
            if (player != null)
                player.sendMessage("Invalid marker data: " + ((Result.Error<?>) result).message());
            return;
        }
        this.scale = data.scale();
        this.markerDay = data.day();
        this.yaw = angle("yaw", DEFAULT_YAW);
        this.pitch = angle("pitch", 0);
        this.touch = entity.getData().get("mode") instanceof StringBinaryTag mode
            && mode.value().equals("touch");
        model.getEntityMeta().setScale(new Vec(scale));
        if (hitbox != null) {
            var meta = (InteractionMeta) hitbox.getEntityMeta();
            meta.setWidth((float) scale);
            meta.setHeight((float) scale);
        }
    }

    private float angle(String key, float fallback) {
        return entity.getData().get(key) instanceof NumberBinaryTag number
                && Double.isFinite(number.doubleValue())
            ? (float) (number.doubleValue() % 360)
            : fallback;
    }

    private void updateCenter(Pos markerPosition) {
        var a = Math.toRadians(-yaw);
        var b = Math.toRadians(pitch);
        var half = scale / 2;
        this.center = markerPosition.asVec().add(
            half * Math.sin(b) * Math.sin(a),
            half * Math.cos(b),
            half * Math.sin(b) * Math.cos(a)
        );

        float sy = (float) Math.sin(a / 2), cy = (float) Math.cos(a / 2);
        float sp = (float) Math.sin(b / 2), cp = (float) Math.cos(b / 2);
        model.getEntityMeta().setLeftRotation(new float[] {cy * sp, cp * sy, -sy * sp, cy * cp});

        var particleOrigin = new Pos(center.add(0, scale * 0.3, 0));
        this.unfoundParticles = List.of(
            particlePacket(particleOrigin, NamedTextColor.RED),
            particlePacket(particleOrigin, NamedTextColor.DARK_GREEN),
            particlePacket(particleOrigin, NamedTextColor.WHITE)
        );
    }

    private Pos hitboxPosition() {
        return new Pos(center.sub(0, scale / 2, 0));
    }

    private boolean isTouching(Player player) {
        var half = scale / 2;
        var present = new BoundingBox(scale, scale, scale, new Vec(-half, -half, -half));
        return player.getBoundingBox().intersectBox(player.getPosition().sub(center), present);
    }

    @Override
    public void onTick() {
        ticks++;
        if (!isEditor) {
            var nowTouching = new HashSet<Player>();
            for (var viewer : model.getViewers()) {
                if (!isTouching(viewer)) continue;
                nowTouching.add(viewer);
                if (!hasFound(viewer)) tryCollect(viewer, true);
                else if (!touching.contains(viewer))
                    viewer.sendMessage(Component.translatable("advent.present.already_found"));
            }
            touching = nowTouching;
        }
        if (ticks % UPDATE_INTERVAL == 0) {
            refreshDay();
            model.updateViewableRule();
            if (hitbox != null) hitbox.updateViewableRule();
        }

        if (isEditor || ticks % PARTICLE_INTERVAL != 0) return;
        for (var viewer : model.getViewers()) {
            if (viewer.getDistance(model) > PARTICLE_RANGE || hasFound(viewer)) continue;
            viewer.sendPackets(unfoundParticles);
        }
    }

    @Override
    public void onRemove() {
        model.remove();
        if (hitbox != null) hitbox.remove();
        if (events != null) world.eventNode().removeChild(events);
    }

    private void refreshDay() {
        this.config = ChristmasEvent.current();
        var day = config != null ? config.dayForMap(world.map().id().toString(), markerDay) : null;
        if (!Objects.equals(day, this.day)) {
            this.day = day;
            model.setModel(PresentModels.forDay(day != null ? day.day() : 0));
        }
    }

    private boolean canSee(Player player) {
        if (isEditor) return true;
        if (day == null || ChristmasEvent.day() < day.day()) return false;
        if (hasFound(player)) return true;
        return !(MapWorld.forPlayer(player) instanceof ParkourMapWorld parkour)
            || parkour.getPlayerState(player) instanceof ParkourState.Playing2;
    }

    private boolean hasFound(Player player) {
        var config = this.config;
        var day = this.day;
        if (config == null || day == null) return false;
        var progress = localPlayer(player).getSetting(ChristmasProgress.SETTING);
        return progress.found(config.id()).contains(day.day());
    }

    private void click(Player player) {
        if (config == null || day == null || !canSee(player)) return;
        if (hasFound(player)) {
            player.sendMessage(Component.translatable("advent.present.already_found"));
        } else if (touch) {
            player.sendMessage(Component.translatable("advent.present.touch_required"));
        } else if (!inReach(player)) {
            player.sendMessage(Component.translatable("advent.present.too_far"));
        } else {
            tryCollect(player, false);
        }
    }

    private void tryCollect(Player player, boolean byTouch) {
        var config = this.config;
        var day = this.day;
        if (config == null || day == null) return;

        // A reset (eg falling below the reset height next to the present) is a state change that
        // only lands at the end of this tick, so the collection is confirmed on the next one.
        var state = stateOf(player);
        player.scheduleNextTick(_ -> {
            if (stateOf(player) != state || config != this.config || day != this.day) return;
            if (!canSee(player) || hasFound(player)) return;
            if (byTouch ? !isTouching(player) : !inReach(player)) return;
            grant(player, config, day);
        });
    }

    private boolean inReach(Player player) {
        var eye = player.getPosition().add(0, player.getEyeHeight(), 0);
        var half = scale / 2;
        var nearest = new Vec(
            Math.clamp(eye.x(), center.x() - half, center.x() + half),
            Math.clamp(eye.y(), center.y() - half, center.y() + half),
            Math.clamp(eye.z(), center.z() - half, center.z() + half)
        );
        return eye.distance(nearest) <= REACH;
    }

    private static @Nullable Object stateOf(Player player) {
        return MapWorld.forPlayer(player) instanceof AbstractMapWorld<?, ?> world
            ? world.getPlayerState(player)
            : null;
    }

    private void grant(Player player, ChristmasConfig config, ChristmasConfig.Day day) {
        var playerData = localPlayer(player);
        var updated = playerData.getSetting(ChristmasProgress.SETTING)
            .withFound(config.id(), day.day());
        playerData.setSetting(ChristmasProgress.SETTING, updated);
        var rewards = config.rewardsFor(updated.found(config.id()).size());
        player.sendPacket(
            new SoundEffectPacket(
                SoundEvent.BLOCK_AMETHYST_BLOCK_CHIME,
                Sound.Source.PLAYER,
                center,
                75f,
                2f,
                model.getEntityId()
            )
        );
        model.updateViewableRule();
        if (hitbox != null) hitbox.updateViewableRule();

        var server = world.server();
        var playerId = playerData.id().toString();
        FutureUtil.submitVirtual(() -> {
            playerData.writeUpdatesUpstream(server.api().players);
            var accounts = server.accountService();
            var owned = rewards.isEmpty()
                ? Set.<String>of()
                : accounts.getUnlockedCosmetics(playerId);
            var granted = new ArrayList<Cosmetic>();
            for (var reward : rewards) {
                if (owned.contains(reward.path())) continue;
                accounts.buyCosmetic(playerId, reward, 0, 0, null);
                granted.add(reward);
            }

            if (granted.isEmpty()) {
                player.sendMessage(Component.translatable("advent.present.found"));
                return;
            }
            var names = Component.join(
                JoinConfiguration.commas(true),
                granted.stream().map(Cosmetic::displayName).toList()
            );
            player.sendMessage(Component.translatable("advent.present.found_cosmetic", names));
            ChatAutoCompleter.addUnlocked(player, granted.stream().map(Cosmetic::path).toList());
        });
    }

    /// Axiom would otherwise show its own handle on the display entity next to the marker's.
    private static final class Model extends NpcItemModel {
        @Override
        public void updateNewViewer(Player player) {
            super.updateNewViewer(player);
            AxiomPlayer.get(player).updateIgnoredEntities(ignored -> ignored.add(getUuid()));
        }

        @Override
        public void updateOldViewer(Player player) {
            super.updateOldViewer(player);
            AxiomPlayer.get(player).updateIgnoredEntities(ignored -> ignored.remove(getUuid()));
        }
    }

    private static SendablePacket particlePacket(Pos origin, NamedTextColor color) {
        return new ParticlePacket(
            Particle.EFFECT.withProperties(color, 0.75f),
            false,
            false,
            origin,
            Vec.ZERO,
            0.5f,
            4
        );
    }
}
