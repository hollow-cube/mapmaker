package net.hollowcube.mapmaker.event.christmas;

import net.hollowcube.common.util.FutureUtil;
import net.hollowcube.common.util.dfu.ExtraCodecs;
import net.hollowcube.compat.axiom.AxiomPlayer;
import net.hollowcube.mapmaker.map.MapWorld;
import net.hollowcube.mapmaker.map.entity.marker.MarkerEntity;
import net.hollowcube.mapmaker.map.entity.object.ObjectEntityHandler;
import net.hollowcube.mapmaker.map.event.MapPlayerStateChangeEvent;
import net.hollowcube.mapmaker.runtime.hub.entity.NpcItemModel;
import net.hollowcube.mapmaker.runtime.parkour.ParkourMapWorld;
import net.hollowcube.mapmaker.runtime.parkour.ParkourState;
import net.kyori.adventure.nbt.NumberBinaryTag;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.codec.Codec;
import net.minestom.server.codec.Result;
import net.minestom.server.codec.StructCodec;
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

import java.util.List;
import java.util.Objects;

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
                    if (event.getTarget() == hitbox) collect(event.getPlayer());
                })
                .addListener(MapPlayerStateChangeEvent.class, _ -> {
                    model.updateViewableRule();
                    hitbox.updateViewableRule();
                })
                .addListener(EntityAttackEvent.class, event -> {
                    if (event.getTarget() == hitbox && event.getEntity() instanceof Player player)
                        collect(player);
                });
            world.eventNode().addChild(this.events);
        }

        readData(null);
        refreshDay();
        var base = base(entity.getPosition());
        model.setInstance(entity.getInstance(), modelPosition(base));
        if (hitbox != null) hitbox.setInstance(entity.getInstance(), base);
        updateParticles(base);
    }

    @Override
    public void onDataChange(@Nullable Player player) {
        readData(player);
        refreshDay();
        onPositionChange(entity.getPosition());
    }

    @Override
    public void onPositionChange(Pos newPosition) {
        var base = base(newPosition);
        model.teleport(modelPosition(base));
        if (hitbox != null) hitbox.teleport(base);
        updateParticles(base);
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
        this.yaw = entity.getData().get("yaw") instanceof NumberBinaryTag number
                && Double.isFinite(number.doubleValue())
            ? (float) (number.doubleValue() % 360)
            : DEFAULT_YAW;
        model.getEntityMeta().setScale(new Vec(scale));
        if (hitbox != null) {
            var meta = (InteractionMeta) hitbox.getEntityMeta();
            meta.setWidth((float) scale);
            meta.setHeight((float) scale);
        }
    }

    private Pos base(Pos markerPosition) {
        return markerPosition.withView(yaw, 0);
    }

    private Pos modelPosition(Pos base) {
        return base.add(0, scale / 2, 0);
    }

    private void updateParticles(Pos base) {
        var origin = base.add(0, scale * 0.8, 0);
        this.unfoundParticles = List.of(
            particlePacket(origin, NamedTextColor.RED),
            particlePacket(origin, NamedTextColor.DARK_GREEN),
            particlePacket(origin, NamedTextColor.WHITE)
        );
    }

    @Override
    public void onTick() {
        ticks++;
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
        return !isSpectating(player) || hasFound(player);
    }

    private boolean hasFound(Player player) {
        var config = this.config;
        var day = this.day;
        if (config == null || day == null) return false;
        var progress = localPlayer(player).getSetting(ChristmasProgress.SETTING);
        return progress.found(config.id()).contains(day.day());
    }

    private static boolean isSpectating(Player player) {
        return MapWorld.forPlayer(player) instanceof ParkourMapWorld parkour
            && parkour.getPlayerState(player) instanceof ParkourState.Spectating;
    }

    private void collect(Player player) {
        var config = this.config;
        var day = this.day;
        if (config == null || day == null || hitbox == null || !canSee(player)) return;

        var playerData = localPlayer(player);
        var progress = playerData.getSetting(ChristmasProgress.SETTING);
        if (player.getDistance(hitbox) > REACH + scale) {
            player.sendMessage(Component.translatable("advent.present.too_far"));
            return;
        }
        if (progress.found(config.id()).contains(day.day())) {
            player.sendMessage(Component.translatable("advent.present.already_found"));
            return;
        }

        var updated = progress.withFound(config.id(), day.day());
        playerData.setSetting(ChristmasProgress.SETTING, updated);
        var reward = config.rewardFor(updated.found(config.id()).size());
        player.sendPacket(
            new SoundEffectPacket(
                SoundEvent.BLOCK_AMETHYST_BLOCK_CHIME,
                Sound.Source.PLAYER,
                hitbox.getPosition(),
                75f,
                2f,
                hitbox.getEntityId()
            )
        );

        var server = world.server();
        var playerId = playerData.id().toString();
        FutureUtil.submitVirtual(() -> {
            playerData.writeUpdatesUpstream(server.api().players);
            var accounts = server.accountService();
            if (reward != null
                && !accounts.getUnlockedCosmetics(playerId).contains(reward.path())) {
                accounts.buyCosmetic(playerId, reward, 0, 0, null);
                player.sendMessage(
                    Component.translatable("advent.present.found_cosmetic", reward.displayName())
                );
            } else {
                player.sendMessage(Component.translatable("advent.present.found"));
            }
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
