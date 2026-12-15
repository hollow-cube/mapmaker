package net.hollowcube.mapmaker.map.entity;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.hollowcube.common.math.Quaternion;
import net.hollowcube.common.math.Similarity;
import net.hollowcube.common.util.LightUtil;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.Metadata;
import net.minestom.server.entity.MetadataDef;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.metadata.display.ItemDisplayMeta;
import net.minestom.server.item.ItemStack;
import net.minestom.server.network.packet.server.SendablePacket;
import net.minestom.server.network.packet.server.play.BundlePacket;
import net.minestom.server.network.packet.server.play.DestroyEntitiesPacket;
import net.minestom.server.network.packet.server.play.EntityMetaDataPacket;
import net.minestom.server.network.packet.server.play.SetPassengersPacket;
import net.minestom.server.network.packet.server.play.SpawnEntityPacket;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/// we hide the backpack in first person by lifting it up with an interaction entity so the first person renderer
/// culls it as out of view but in third person its visible. its not ideal because sometimes it ends up culled in
/// third person as well, especially at small scales. may accept first person visibility at some point idk.
///
/// backpacks are always hidden during elytra flight (it looks very bad.)
@NotNullByDefault
public final class BackpackRenderer {
    private static final float SELF_CULL_SIZE = 0.01f;
    private static final int INTERPOLATION_TICKS = 2;
    private static final double EYE_GAP = 0.7;
    private static final Similarity HIDDEN = new Similarity(new Quaternion(), 0, Vec.ZERO);

    private final Player player;
    private final ClientBody body;

    private final int viewerDisplayId = Entity.generateId();
    private final int selfDisplayId = Entity.generateId();
    private final int selfLiftId = Entity.generateId();
    private final UUID viewerDisplayUuid = UUID.randomUUID();
    private final UUID selfDisplayUuid = UUID.randomUUID();
    private final UUID selfLiftUuid = UUID.randomUUID();

    private @Nullable ItemStack model;
    private boolean selfSpawned;

    private final Map<Player, BodyPose> viewerLast = new HashMap<>();
    private @Nullable BodyPose selfLast;
    private boolean snapNext;
    private int lastBrightness = -1;

    public BackpackRenderer(Player player, ClientBody body) {
        this.player = player;
        this.body = body;
    }

    public boolean isActive() {
        return model != null;
    }

    public int viewerDisplayId() {
        return viewerDisplayId;
    }

    public UUID viewerDisplayUuid() {
        return viewerDisplayUuid;
    }

    public List<UUID> selfUuids() {
        return List.of(selfLiftUuid, selfDisplayUuid);
    }

    /// @return true if the viewers need the display respawned
    public boolean setModel(@Nullable ItemStack model) {
        if (Objects.equals(this.model, model)) return false;
        this.model = model;
        selfLast = null;
        viewerLast.clear();
        if (selfSpawned) player.sendPacket(destroySelfPacket());
        selfSpawned = false;
        return true;
    }

    /// The wearer's client drops every entity it rides with on respawn or a dimension change, so this must be
    /// called whenever the player is (re)spawned for themselves.
    public void invalidateSelf() {
        selfSpawned = false;
        selfLast = null;
        snapNext = true;
    }

    public void removeViewer(Player viewer) {
        viewerLast.remove(viewer);
    }

    public SetPassengersPacket selfPassengersPacket() {
        var passengers = new IntArrayList();
        for (var passenger : player.getPassengers()) passengers.add(passenger.getEntityId());
        if (model != null && selfSpawned) passengers.add(selfLiftId);
        return new SetPassengersPacket(player.getEntityId(), passengers);
    }

    public List<SendablePacket> viewerSpawnPackets(Player viewer, boolean visible) {
        if (model == null) return List.of();
        var pose = body.pose().withBodyYaw(body.yaw(viewer));
        viewerLast.put(viewer, pose);
        return List.of(
            new SpawnEntityPacket(viewerDisplayId, viewerDisplayUuid, EntityType.ITEM_DISPLAY,
                player.getPosition().withView(0, 0), 0, 0, Vec.ZERO),
            new EntityMetaDataPacket(viewerDisplayId, displayMeta(visible ? model : ItemStack.AIR, 0, pose, false))
        );
    }

    public SendablePacket viewerVisibilityPacket(boolean visible) {
        return new EntityMetaDataPacket(viewerDisplayId, Map.of(
            MetadataDef.ItemDisplay.DISPLAYED_ITEM.index(),
            Metadata.ItemStack(visible && model != null ? model : ItemStack.AIR)
        ));
    }

    /// Must run after [ClientBody#tick].
    public void tick() {
        if (model == null) return;
        sendUpdates();
    }

    /// Must run after [ClientBody#onTeleport]. The wearer's client snaps them to the new position immediately but only
    /// moves what rides them on its next tick, and a moved entity interpolates from its old position, so their
    /// backpack is respawned where it will ride. Viewers interpolate the player and its riders together.
    public void onTeleport() {
        snapNext = true;
        if (model == null || !selfSpawned) return;
        spawnSelf(body.pose().withBodyYaw(body.selfYaw()));
        sendUpdates();
    }

    private void sendUpdates() {
        var current = body.pose();

        var packets = new HashMap<BodyPose, EntityMetaDataPacket>();
        var snapPackets = new HashMap<BodyPose, EntityMetaDataPacket>();
        for (var viewer : body.viewers()) {
            var pose = current.withBodyYaw(body.yaw(viewer));
            var last = viewerLast.get(viewer);
            if (pose.equals(last)) continue;
            boolean snap = snapNext || last == null || pose.snapsFrom(last);
            viewerLast.put(viewer, pose);
            viewer.sendPacket((snap ? snapPackets : packets).computeIfAbsent(pose,
                p -> transformPacket(viewerDisplayId, p, false, snap)));
        }

        var pose = current.withBodyYaw(body.selfYaw());
        if (!selfSpawned) spawnSelf(pose);
        boolean snap = snapNext || selfLast == null || pose.snapsFrom(selfLast);
        snapNext = false;
        if (!pose.equals(selfLast)) {
            boolean liftChanged = selfLast == null || lift(pose) != lift(selfLast);
            selfLast = pose;
            if (liftChanged) {
                player.sendPackets(
                    new BundlePacket(),
                    liftHeightPacket(pose),
                    transformPacket(selfDisplayId, pose, true, snap),
                    new BundlePacket()
                );
            } else {
                player.sendPacket(transformPacket(selfDisplayId, pose, true, snap));
            }
        }

        int brightness = selfBrightness(pose);
        if (brightness != lastBrightness) {
            lastBrightness = brightness;
            player.sendPacket(new EntityMetaDataPacket(selfDisplayId, Map.of(
                MetadataDef.ItemDisplay.BRIGHTNESS_OVERRIDE.index(), Metadata.VarInt(brightness)
            )));
        }
    }

    private void spawnSelf(BodyPose pose) {
        // Spawned where they will ride so nothing slides into place before the client's next tick. An interaction is
        // the lift because its height is exact and it never ticks on the client.
        var liftPosition = player.getPosition().withView(0, 0).add(0, pose.passengerHeight(), 0);
        var displayPosition = liftPosition.add(0, lift(pose), 0);
        lastBrightness = selfBrightness(pose);
        var displayMeta = displayMeta(Objects.requireNonNull(model), SELF_CULL_SIZE, pose, true);
        displayMeta.put(MetadataDef.ItemDisplay.BRIGHTNESS_OVERRIDE.index(), Metadata.VarInt(lastBrightness));

        selfSpawned = true;
        player.sendPackets(
            new BundlePacket(),
            destroySelfPacket(),
            new SpawnEntityPacket(selfLiftId, selfLiftUuid, EntityType.INTERACTION, liftPosition, 0, 0, Vec.ZERO),
            new EntityMetaDataPacket(selfLiftId, Map.of(
                MetadataDef.Interaction.WIDTH.index(), Metadata.Float(0f),
                MetadataDef.Interaction.HEIGHT.index(), Metadata.Float((float) lift(pose))
            )),
            new SpawnEntityPacket(selfDisplayId, selfDisplayUuid, EntityType.ITEM_DISPLAY, displayPosition, 0, 0, Vec.ZERO),
            new EntityMetaDataPacket(selfDisplayId, displayMeta),
            selfPassengersPacket(),
            new SetPassengersPacket(selfLiftId, List.of(selfDisplayId)),
            new BundlePacket()
        );
    }

    private SendablePacket destroySelfPacket() {
        return new DestroyEntitiesPacket(List.of(selfLiftId, selfDisplayId));
    }

    private EntityMetaDataPacket liftHeightPacket(BodyPose pose) {
        return new EntityMetaDataPacket(selfLiftId, Map.of(
            MetadataDef.Interaction.HEIGHT.index(), Metadata.Float((float) lift(pose))
        ));
    }

    private static Map<Integer, Metadata.Entry<?>> displayMeta(ItemStack item, float cullSize, BodyPose pose, boolean forSelf) {
        var meta = new HashMap<Integer, Metadata.Entry<?>>(transformMeta(pose, forSelf));
        meta.put(MetadataDef.ItemDisplay.DISPLAYED_ITEM.index(), Metadata.ItemStack(item));
        meta.put(MetadataDef.ItemDisplay.DISPLAY_TYPE.index(), Metadata.Byte((byte) ItemDisplayMeta.DisplayContext.HEAD.ordinal()));
        meta.put(MetadataDef.ItemDisplay.WIDTH.index(), Metadata.Float(cullSize));
        meta.put(MetadataDef.ItemDisplay.HEIGHT.index(), Metadata.Float(cullSize));
        meta.put(MetadataDef.ItemDisplay.TRANSFORMATION_INTERPOLATION_DURATION.index(), Metadata.VarInt(0));
        return meta;
    }

    private static EntityMetaDataPacket transformPacket(int entityId, BodyPose pose, boolean forSelf, boolean snap) {
        var meta = new HashMap<Integer, Metadata.Entry<?>>(transformMeta(pose, forSelf));
        // The duration is sticky on the client, so every update says which kind it is. In the same packet as the
        // transform it applies to that transform: `Display#tick` reads the duration before the new render state.
        meta.put(MetadataDef.ItemDisplay.TRANSFORMATION_INTERPOLATION_DURATION.index(), Metadata.VarInt(snap ? 0 : INTERPOLATION_TICKS));
        meta.put(MetadataDef.ItemDisplay.INTERPOLATION_DELAY.index(), Metadata.VarInt(0));
        return new EntityMetaDataPacket(entityId, meta);
    }

    private static Map<Integer, Metadata.Entry<?>> transformMeta(BodyPose pose, boolean forSelf) {
        var similarity = Objects.requireNonNullElse(placement(pose, forSelf ? lift(pose) : 0), HIDDEN);
        return Map.of(
            MetadataDef.ItemDisplay.TRANSLATION.index(), Metadata.Vector3(similarity.translation()),
            MetadataDef.ItemDisplay.SCALE.index(), Metadata.Vector3(new Vec(similarity.scale())),
            MetadataDef.ItemDisplay.ROTATION_LEFT.index(), Metadata.Quaternion(similarity.rotation().into()),
            // A display is drawn to view_range * 64 blocks, the player model to its size * 64.
            MetadataDef.ItemDisplay.VIEW_RANGE.index(), Metadata.Float((float) Math.max(1, pose.scale()))
        );
    }

    /// From the display riding the player to the backpack: the body bone, then `CustomHeadLayer#translateToHead` as if
    /// the model were worn on an unrotated head (the display draws it in the `head` context, so its own `head`
    /// transform is applied after this), undoing the item display's own 180° yaw flip.
    static @Nullable Similarity placement(BodyPose pose, double lift) {
        var bodyBone = pose.bodyBone();
        if (bodyBone == null) return null;
        return Similarity.translation(0, -pose.passengerHeight() - lift, 0)
            .then(bodyBone)
            .then(Similarity.translation(0, -0.25, 0))
            .then(Similarity.rotationY(Math.PI))
            // translateToHead's scale(0.625, -0.625, -0.625) is a uniform scale and a half turn about x
            .then(Similarity.scale(0.625))
            .then(Similarity.rotationX(Math.PI))
            .then(Similarity.rotationY(Math.PI));
    }

    /// The height of the wearer's lift, chosen so the bottom of the display's inflated culling box is [#EYE_GAP]
    /// above their eye in every pose and at every scale.
    static double lift(BodyPose pose) {
        return EYE_GAP + 0.5 - (pose.passengerHeight() - pose.eyeHeight());
    }

    /// The lifted display is lit at its own position, which is inside the ceiling in a two block high gap, so it is
    /// given the light at the player's eye instead. -1 (no override) where the server doesn't compute light.
    private int selfBrightness(BodyPose pose) {
        var instance = player.getInstance();
        if (instance == null) return -1;
        var light = LightUtil.at(instance, player.getPosition().add(0, pose.eyeHeight(), 0));
        if (light == null) return -1;
        return (light.block() & 0xF) << 4 | (light.sky() & 0xF) << 20;
    }
}
