package net.hollowcube.mapmaker.runtime.hub.entity;

import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.*;
import net.minestom.server.entity.metadata.avatar.MannequinMeta;
import net.minestom.server.entity.metadata.display.AbstractDisplayMeta;
import net.minestom.server.instance.Instance;
import net.minestom.server.item.ItemStack;
import net.minestom.server.network.packet.server.play.*;
import net.minestom.server.network.player.ResolvableProfile;
import net.minestom.server.scoreboard.Team;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.concurrent.CompletableFuture;

@SuppressWarnings("UnstableApiUsage")
public class NpcPlayer extends BaseNpcEntity {
    public static final Team NPC_TEAM = MinecraftServer.getTeamManager()
        .createBuilder("hub_npcs")
        .nameTagVisibility(TeamsPacket.NameTagVisibility.NEVER)
        .build();

    private final String username;
    private final PlayerSkin skin;

    private final NpcTextModel nameTag = new NpcTextModel();
    private boolean hasNameTag;

    private final Map<EquipmentSlot, ItemStack> equipment = new HashMap<>();

    public NpcPlayer(@NotNull String username, @Nullable PlayerSkin skin) {
        this(UUID.randomUUID(), username, skin);
    }

    public NpcPlayer(@NotNull UUID uuid, @NotNull String username, @Nullable PlayerSkin skin) {
        this(EntityType.PLAYER, uuid, username, skin);
    }

    /// Clients look up the skin of the profile themselves if it only has an id.
    public NpcPlayer(@NotNull ResolvableProfile profile) {
        this(EntityType.MANNEQUIN, UUID.randomUUID(), "", null);
        var meta = (MannequinMeta) getEntityMeta();
        meta.setProfile(profile);
        meta.setDescription(null);
        meta.setImmovable(true);
        setNoGravity(true);
    }

    private NpcPlayer(
        @NotNull EntityType entityType,
        @NotNull UUID uuid,
        @NotNull String username,
        @Nullable PlayerSkin skin
    ) {
        super(entityType, uuid);
        this.username = username;
        this.skin = skin;

        // The sync sends the real rotation, which fights with looking at each viewer in update
        setSynchronizationTicks(Integer.MAX_VALUE);

        this.nameTag.setAutoViewable(false);
        this.nameTag.getEntityMeta().setBillboardRenderConstraints(
            AbstractDisplayMeta.BillboardConstraints.CENTER
        );
        this.nameTag.getEntityMeta().setText(Component.text(username));
    }

    public void setNameTag(@NotNull Component name) {
        this.nameTag.getEntityMeta().setText(name);
        this.hasNameTag = true;
    }

    public void setEquipment(@NotNull EquipmentSlot slot, @NotNull ItemStack itemStack) {
        this.equipment.put(slot, itemStack);
    }

    @Override
    protected void movementTick() {
        // Intentionally do nothing
    }

    @Override
    public void update(long time) {
        super.update(time);

        // Look at nearby players (individually)
        for (var viewer : getViewers()) {
            if (this.position.distanceSquared(viewer.getPosition()) > 100) return;

            var newPosition = this.position.add(0, getEyeHeight(), 0)
                .withLookAt(viewer.getPosition().add(0, viewer.getEyeHeight(), 0));
            var p1 = new EntityRotationPacket(
                getEntityId(),
                newPosition.yaw(),
                newPosition.pitch(),
                true
            );
            viewer.sendPacket(p1);
            var p2 = new EntityHeadLookPacket(getEntityId(), newPosition.yaw());
            viewer.sendPacket(p2);
        }
    }

    @Override
    public void updateNewViewer(@NotNull Player player) {
        if (getEntityType() == EntityType.PLAYER) sendPlayerInfo(player);

        // Spawn the player entity
        super.updateNewViewer(player);

        // Enable skin layers
        player.sendPackets(
            new EntityMetaDataPacket(
                getEntityId(),
                Map.of(
                    MetadataDef.Avatar.DISPLAYED_MODEL_PARTS_FLAGS.index(),
                    Metadata.Byte((byte) 0b1111111)
                )
            )
        );

        if (hasNameTag) {
            if (getEntityType() == EntityType.PLAYER) {
                player.sendPacket(
                    new TeamsPacket(
                        NPC_TEAM.getTeamName(),
                        new TeamsPacket.AddEntitiesToTeamAction(List.of(username))
                    )
                );
            }
            nameTag.addViewer(player);
        }
        if (!equipment.isEmpty()) {
            player.sendPacket(new EntityEquipmentPacket(getEntityId(), equipment));
        }
    }

    private void sendPlayerInfo(@NotNull Player player) {
        var properties = new ArrayList<PlayerInfoUpdatePacket.Property>();
        if (this.skin != null) {
            properties.add(
                new PlayerInfoUpdatePacket.Property("textures", skin.textures(), skin.signature())
            );
        }
        var entry = new PlayerInfoUpdatePacket.Entry(
            getUuid(),
            username,
            properties,
            false,
            0,
            GameMode.SURVIVAL,
            null,
            null,
            0,
            true
        );
        player.sendPacket(
            new PlayerInfoUpdatePacket(PlayerInfoUpdatePacket.Action.ADD_PLAYER, entry)
        );
    }

    @Override
    public void updateOldViewer(@NotNull Player player) {
        super.updateOldViewer(player);

        if (hasNameTag) nameTag.removeViewer(player);
        if (getEntityType() == EntityType.PLAYER)
            player.sendPacket(new PlayerInfoRemovePacket(getUuid()));
    }

    @Override
    protected void remove(boolean permanent) {
        this.nameTag.remove();
        super.remove(permanent);
    }

    @Override
    public CompletableFuture<Void> setInstance(
        @NotNull Instance instance,
        @NotNull Pos spawnPosition
    ) {
        if (hasNameTag) this.nameTag.setInstance(instance, spawnPosition.add(0, 2.4, 0));
        return super.setInstance(instance, spawnPosition);
    }
}
