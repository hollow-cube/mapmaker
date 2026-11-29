package net.hollowcube.mapmaker.map.entity.object;

import net.hollowcube.common.util.ExtraTags;
import net.hollowcube.common.util.OpUtils;
import net.hollowcube.compat.axiom.AxiomAPI;
import net.hollowcube.compat.axiom.events.AxiomEnabledEvent;
import net.hollowcube.compat.axiom.events.AxiomMarkerDataRequestEvent;
import net.hollowcube.compat.axiom.packets.clientbound.AxiomClientboundMarkerDataPacket;
import net.hollowcube.mapmaker.map.MapWorld;
import net.hollowcube.mapmaker.map.entity.MapEntity;
import net.hollowcube.terraform.legacy.compat.axiom.event.TerraformAxiomUpdateCustomEntityDataEvent;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.*;
import net.minestom.server.MinecraftServer;
import net.minestom.server.codec.Codec;
import net.minestom.server.codec.Result;
import net.minestom.server.codec.Transcoder;
import net.minestom.server.collision.BoundingBox;
import net.minestom.server.color.AlphaColor;
import net.minestom.server.coordinate.Point;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.RelativeFlags;
import net.minestom.server.entity.metadata.EntityMeta;
import net.minestom.server.instance.EntityTracker;
import net.minestom.server.instance.Instance;
import net.minestom.server.registry.RegistryTranscoder;
import net.minestom.server.tag.Tag;
import org.intellij.lang.annotations.MagicConstant;
import net.hollowcube.mapmaker.map.util.debug.WireColor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * An object entity is an entity of which axiom can modify, or another feature can modify in a similar way.
 * These act as markers in the axiom client but can be any entity in the server.
 */
public abstract class ObjectEntity<M extends EntityMeta> extends MapEntity<M> implements TerraformAxiomUpdateCustomEntityDataEvent.Receiver {

    private static final BoundingBox NO_BB = new BoundingBox(0, 0, 0);
    private static final Key UNKNOWN_TYPE = Key.key("mapmaker:unknown");

    protected static final Tag<CompoundBinaryTag> DATA_TAG = Tag.NBT("data")
            .map(n -> (CompoundBinaryTag) n, n -> n)
            .defaultValue(CompoundBinaryTag.empty());
    protected static final Tag<Key> TYPE_TAG = Tag.String("type").path("data")
            .map(str -> ExtraTags.parseKey(str, UNKNOWN_TYPE), Key::asString)
            .defaultValue(UNKNOWN_TYPE);
    protected static final Tag<@Nullable String> NAME_TAG = Tag.String("name").path("data");
    protected static final Tag<@Nullable Vec> REGION_MIN_TAG = VecAsList("min").path("data");
    protected static final Tag<@Nullable Vec> REGION_MAX_TAG = VecAsList("max").path("data");

    static {
        var events = MinecraftServer.getGlobalEventHandler();
        events.addListener(AxiomMarkerDataRequestEvent.class, ObjectEntity::handleAxiomRequestMarkerData);
        events.addListener(TerraformAxiomUpdateCustomEntityDataEvent.class, ObjectEntity::handleAxiomUpdateMarkerData);
        events.addListener(AxiomEnabledEvent.class, ObjectEntity::handleAxiomEnabled);
    }

    protected @Nullable ObjectEntityHandler handler;
    protected boolean visible = false;
    protected boolean sendToClient = false;

    protected ObjectEntity(@NotNull EntityType entityType) {
        this(entityType, UUID.randomUUID());
    }

    protected ObjectEntity(@NotNull EntityType entityType, @NotNull UUID uuid) {
        super(entityType, uuid);

        hasPhysics = false;
        setNoGravity(true);
        collidesWithEntities = false;
        preventBlockPlacement = false;
    }

    /// The label Axiom shows on the marker: its name, else its type without the `mapmaker:` namespace.
    public @NotNull String getDisplayName() {
        var name = getTag(NAME_TAG);
        if (name != null) return name;
        var type = getTag(TYPE_TAG);
        if (type == null) return UNKNOWN_TYPE.value();
        return type.namespace().equals("mapmaker") ? type.value() : type.asString();
    }

    public @Nullable WireColor debugColor() {
        return handler != null ? handler.debugColor() : null;
    }

    public @NotNull String getType() {
        return OpUtils.mapOr(getTag(TYPE_TAG), Key::asString, UNKNOWN_TYPE.asString());
    }

    public @NotNull CompoundBinaryTag getData() {
        return getTag(DATA_TAG);
    }

    public <T> @NotNull Result<T> getData(@NotNull Codec<T> codec) {
        var coder = new RegistryTranscoder<>(Transcoder.NBT, MinecraftServer.process());
        return codec.decode(coder, getData());
    }

    public @NotNull CompoundBinaryTag getCleanData() {
        var data = CompoundBinaryTag.builder();
        for (var entry : getTag(DATA_TAG)) {
            if (AxiomAPI.HIDDEN_MARKER_KEYS.contains(entry.getKey())) continue;
            data.put(entry.getKey(), entry.getValue());
        }
        return data.build();
    }

    public @Nullable Point getMin() {
        return getTag(REGION_MIN_TAG);
    }

    public @Nullable Point getMax() {
        return getTag(REGION_MAX_TAG);
    }

    @Override
    public <T> void setTag(@NotNull Tag<T> tag, @Nullable T value) {
        super.setTag(tag, value);
        markChanged();
    }

    @Override
    public void removeTag(@NotNull Tag<?> tag) {
        super.removeTag(tag);
        markChanged();
    }

    public void setRegion(@Nullable Vec min, @Nullable Vec max) {
        setTag(REGION_MIN_TAG, min);
        setTag(REGION_MAX_TAG, max);
        updateBoundingBox();
    }

    public void setType(@NotNull Key type) {
        setTag(TYPE_TAG, type);
        updateForViewers();
    }

    @Override
    public CompletableFuture<Void> setInstance(@NotNull Instance instance, @NotNull Pos spawnPosition) {
        var world = MapWorld.forInstance(instance);
        visible = world != null && world.canEdit(null);
        if (handler != null) {
            handler.onRemove();
            handler = null;
        }
        return super.setInstance(instance, spawnPosition).thenRun(() -> {
            if (world != null) {
                handler = world.objectEntityHandlers().create(getType(), this);
            }
        });
    }

    @Override
    public void readData(@NotNull CompoundBinaryTag tag) {
        super.readData(tag);
        // Always reset these two tags in case the parent updated them incorrectly.
        setNoGravity(true);
        hasPhysics = false;

        setTag(DATA_TAG, tag.getCompound("data"));
        updateBoundingBox();
        updateForViewers();
    }

    @Override
    public void writeData(CompoundBinaryTag.@NotNull Builder tag) {
        super.writeData(tag);

        tag.put("data", getTag(DATA_TAG));
    }

    public boolean canSendToClient(@NotNull Player player) {
        return sendToClient && this.handler != null && this.handler.canSendToPlayer(player);
    }

    @Override
    public void updateNewViewer(@NotNull Player player) {
        if (canSendToClient(player)) super.updateNewViewer(player);

        var world = MapWorld.forPlayer(player);
        if (world == null) return;

        if (handler != null) handler.addViewer(world, player);

        // We dont check for axiom here because on join we dont know if its enabled or not.
        // We should have received the channel tho so itll get stopped if the mod isnt installed.
        if (world.canEdit(player)) {
            createAxiomMarkerUpdatePacket().send(player);
        }
    }

    @Override
    public void updateOldViewer(@NotNull Player player) {
        if (canSendToClient(player)) super.updateOldViewer(player);

        var world = MapWorld.forPlayer(player);
        if (world == null) return;

        if (handler != null) handler.removeViewer(world, player);
        if (world.canEdit(player)) {
            // Destroy the axiom marker (if it is enabled/installed)
            createAxiomMarkerRemovePacket().send(player);
        }
    }

    @Override
    public void tick(long time) {
        super.tick(time);

        if (handler != null) handler.onTick();
    }

    @Override
    protected void remove(boolean permanent) {
        if (handler != null) handler.onRemove();
        super.remove(permanent);
    }

    @Override
    public @NotNull CompletableFuture<Void> teleport(
            @NotNull Pos position,
            long @Nullable [] chunks,
            @MagicConstant(flagsFromClass = RelativeFlags.class) int flags
    ) {
        return super.teleport(position, chunks, flags)
                .thenRun(() -> createAxiomMarkerUpdatePacket().sendToViewers(this));
    }

    @Override
    protected void movementTick() {
        // Intentionally do nothing
    }

    private static void handleAxiomRequestMarkerData(@NotNull AxiomMarkerDataRequestEvent event) {
        final var player = event.player();
        final var world = MapWorld.forPlayer(player);
        if (!(event.marker() instanceof ObjectEntity entity)) return;
        if (world == null || !world.canEdit(event.player())) return;
        if (!world.instance().equals(entity.getInstance())) return;

        var editor = world.objectEntityHandlers().getEditor(entity.getType(), entity.getClass());
        if (event instanceof AxiomMarkerDataRequestEvent.RightClick && !player.isSneaking() && editor != null) {
            if (editor.onPlayerEdit(player, entity)) {
                event.setCancelled(true);
                return;
            }
        }

        event.setData(entity.getTag(DATA_TAG)
                .put("axiom:hide", AxiomAPI.HIDDEN_MARKER_DATA)
                .putString("type", entity.getType()));
    }

    private static void handleAxiomUpdateMarkerData(@NotNull TerraformAxiomUpdateCustomEntityDataEvent event) {
        var marker = assertEditableObject(event.editor(), event.entityUuid());
        if (marker == null) return;

        var newData = event.data().getCompound("data");
        var updating = !newData.getBoolean("axiom:modify", false);
        marker.setData(newData, event.editor(), updating);
    }

    public void setData(@NotNull CompoundBinaryTag data, @Nullable Player initiator, boolean update) {
        if (initiator != null && data.get("type") instanceof StringBinaryTag requested) {
            var type = ExtraTags.parseKey(requested.value(), UNKNOWN_TYPE).asString();
            var world = MapWorld.forInstance(this.getInstance());
            if (!type.equals(getType()) && world != null && !world.objectEntityHandlers().canUse(type, initiator)) {
                initiator.sendMessage("You can't use the marker type " + type + ".");
                return;
            }
        }

        var minChanged = data.get("min") != null;
        var maxChanged = data.get("max") != null;

        var builder = CompoundBinaryTag.builder();
        if (update) builder.put(this.getTag(DATA_TAG));
        builder.put(data);

        AxiomAPI.RESERVED_MARKER_DATA.forEach(builder::remove);

        var oldType = this.getType();
        this.setTag(DATA_TAG, builder.build());

        // TODO cant use update tag here because of a class cast exception, likely a minestom issue - Gravy
        if (update) {
            if (minChanged) this.setTag(REGION_MIN_TAG, this.getTag(REGION_MIN_TAG).sub(this.getPosition()));
            if (maxChanged) this.setTag(REGION_MAX_TAG, this.getTag(REGION_MAX_TAG).sub(this.getPosition()));
        }

        this.updateForViewers(); // Send updated region to viewers
        this.updateBoundingBox();

        var newType = this.getType();
        if (!Objects.equals(oldType, newType)) {
            if (this.handler != null) this.handler.onRemove();

            var world = MapWorld.forInstance(this.getInstance());
            this.handler = world != null ? world.objectEntityHandlers().create(newType, this) : null;
        }
        this.handleDataChange(initiator);
    }

    private static void handleAxiomEnabled(@NotNull AxiomEnabledEvent event) {
        if (!event.isEnabled()) return;

        var player = event.player();

        event.getInstance().getEntityTracker().nearbyEntitiesByChunkRange(
                player.getPosition(),
                player.getSettings().effectiveViewDistance(),
                EntityTracker.Target.ENTITIES,
                entity -> {
                    if (entity instanceof ObjectEntity object && object.isViewer(player)) {
                        object.createAxiomMarkerUpdatePacket().send(player);
                    }
                });
    }

    public void handleDataChange(@Nullable Player player) {
        if (this.handler != null) this.handler.onDataChange(player);
    }

    private void updateForViewers() {
        if (isRemoved() || !visible) return;
        createAxiomMarkerUpdatePacket().sendToViewers(this);
    }

    protected void updateBoundingBox() {
        Point min = getMin(), max = getMax();
        if (min == null || max == null) {
            setBoundingBox(NO_BB);
            return;
        }

        var minX = Math.min(min.x(), max.x());
        var minY = Math.min(min.y(), max.y());
        var minZ = Math.min(min.z(), max.z());
        var maxX = Math.max(min.x(), max.x());
        var maxY = Math.max(min.y(), max.y());
        var maxZ = Math.max(min.z(), max.z());

        setBoundingBox(new BoundingBox(
                maxX - minX, maxY - minY, maxZ - minZ,
                new Vec(minX, minY, minZ)
        ));
    }

    private @NotNull AxiomClientboundMarkerDataPacket createAxiomMarkerUpdatePacket() {
        var pos = this.getPosition();
        return AxiomClientboundMarkerDataPacket.updateMarker(
                this.getUuid(), pos, this.getDisplayName(),
                OpUtils.map(this.getMin(), pos::add), OpUtils.map(this.getMax(), pos::add),
                new AlphaColor(0), new AlphaColor(0), 0
        );
    }

    private @NotNull AxiomClientboundMarkerDataPacket createAxiomMarkerRemovePacket() {
        return AxiomClientboundMarkerDataPacket.removeMarker(this.getUuid());
    }

    private static @Nullable ObjectEntity assertEditableObject(@NotNull Player editor, @NotNull UUID entityUuid) {
        var entity = editor.getInstance().getEntityByUuid(entityUuid);
        if (entity == null) return null;

        // Ensure they are in the same instance, and that the world is editable
        var world = MapWorld.forPlayer(editor);
        if (world == null || !world.instance().equals(entity.getInstance()) || !world.canEdit(editor))
            return null;

        return entity instanceof ObjectEntity object ? object : null;
    }

    // Axiom allows yo uto use '~' to represent a position relative to the position, but all our vecs are relative.
    private static double asAxiomDouble(@NotNull BinaryTag tag) {
        if (tag instanceof NumberBinaryTag number) {
            return number.doubleValue();
        } else if (tag instanceof StringBinaryTag string) {
            try {
                return string.value().startsWith("~") ? Double.parseDouble(string.value().substring(1))
                        : Double.parseDouble(string.value());
            } catch (Exception _) {
            }
        }
        return 0.0;
    }

    private static @NotNull Tag<Vec> VecAsList(@NotNull String key) {
        return Tag.NBT(key).list().map(
                entries -> {
                    double x = 0.0, y = 0.0, z = 0.0;
                    if (entries.size() >= 1) x = asAxiomDouble(entries.get(0));
                    if (entries.size() >= 2) y = asAxiomDouble(entries.get(1));
                    if (entries.size() >= 3) z = asAxiomDouble(entries.get(2));
                    return new Vec(x, y, z);
                },
                vec -> List.of(
                        DoubleBinaryTag.doubleBinaryTag(vec.x()),
                        DoubleBinaryTag.doubleBinaryTag(vec.y()),
                        DoubleBinaryTag.doubleBinaryTag(vec.z())
                )
        );
    }


}
