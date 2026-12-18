package net.hollowcube.mapmaker.util;

import net.kyori.adventure.text.Component;
import net.minestom.server.component.DataComponent;
import net.minestom.server.instance.block.Block;
import net.minestom.server.instance.block.BlockFace;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.item.component.TooltipDisplay;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

public final class ItemUtils {

    /// 26.4+ clients wrap tooltip lines wider than 170px unless `split_lines` is off.
    public static final TooltipDisplay UNSPLIT_TOOLTIP = new TooltipDisplay(false, false, Set.of());
    public static final TooltipDisplay HIDDEN_TOOLTIP = new TooltipDisplay(false, true, Set.of());

    private static final Set<Block> EXCLUDED_BLOCKS = Set.of(
            Block.STRUCTURE_BLOCK, Block.JIGSAW, Block.BARRIER,
            Block.COMMAND_BLOCK, Block.CHAIN_COMMAND_BLOCK, Block.REPEATING_COMMAND_BLOCK,
            Block.TEST_BLOCK, Block.TEST_INSTANCE_BLOCK,

            // Blocks with bad prediction
            Block.BEACON, Block.SMITHING_TABLE, Block.CRAFTER, Block.CRAFTING_TABLE, Block.FURNACE, Block.BLAST_FURNACE,
            Block.SMOKER, Block.CARTOGRAPHY_TABLE, Block.LOOM, Block.NOTE_BLOCK, Block.BARREL,
            Block.SHULKER_BOX, Block.BLACK_SHULKER_BOX, Block.BLUE_SHULKER_BOX, Block.BROWN_SHULKER_BOX, Block.CYAN_SHULKER_BOX,
            Block.GRAY_SHULKER_BOX, Block.GREEN_SHULKER_BOX, Block.LIGHT_BLUE_SHULKER_BOX, Block.LIGHT_GRAY_SHULKER_BOX,
            Block.LIME_SHULKER_BOX, Block.MAGENTA_SHULKER_BOX, Block.ORANGE_SHULKER_BOX, Block.PINK_SHULKER_BOX,
            Block.PURPLE_SHULKER_BOX, Block.RED_SHULKER_BOX, Block.WHITE_SHULKER_BOX, Block.YELLOW_SHULKER_BOX,
            Block.DISPENSER, Block.DROPPER, Block.RESPAWN_ANCHOR
    );
    private static final Set<Block> INCLUDED_BLOCKS = Set.of(
            Block.HONEY_BLOCK, Block.SLIME_BLOCK, Block.LADDER
    );
    private static final Set<Block> EXTRA_PLACEABLE_ON = Set.of(
            Block.STRUCTURE_VOID
    );
    public static final Set<Block> PLACEABLE_BLOCKS;
    public static final Set<Block> PLACEABLE_ON_BLOCKS;

    static {

        // Manual blocks that arnt full blocks but are still placeable
        Set<Block> blocks = new HashSet<>(INCLUDED_BLOCKS);

        blocksLoop:
        for (var block : Block.values()) {
            var material = block.material();
            if (material == null) continue; // Non block item
            if (!material.key().equals(block.key())) continue; // Weird block item (like flint and steel)
            if (EXCLUDED_BLOCKS.contains(block))
                continue; // Blocks with bad prediction

            // Only add blocks that are full cubes
            var shape = block.collisionShape();
            for (var face : BlockFace.values()) {
                if (!shape.isFaceFull(face))
                    continue blocksLoop;
            }

            blocks.add(block);
        }

        PLACEABLE_BLOCKS = Set.copyOf(blocks);

        var placeableOn = new HashSet<>(PLACEABLE_BLOCKS);
        placeableOn.addAll(EXTRA_PLACEABLE_ON);
        PLACEABLE_ON_BLOCKS = Set.copyOf(placeableOn);
    }

    private ItemUtils() {
    }

    public static @NotNull Component translation(@NotNull Material material) {
        var key = material.key();
        String prefix = material.block() != null ? "block" : "item";
        var translationKey = String.format("%s.%s.%s", prefix, key.namespace(), key.value());
        return Component.translatable(translationKey);
    }

    public static ItemStack asDisplay(@NotNull Material material) {
        return asDisplay(material, null);
    }

    public static ItemStack asDisplay(@NotNull Material material, @Nullable String overlay) {
        return OverlayItem.with(ItemStack.builder(Material.STICK), material, overlay).build();
    }

    public static ItemStack mergeStackComponents(ItemStack oldStack, ItemStack newStack) {
        if (newStack.isAir()) return ItemStack.AIR;
        if (oldStack.isAir()) return newStack;

        var builder = newStack.builder();
        for (var value : oldStack.componentPatch().entrySet()) {
            mergeComponent(builder, value.component(), oldStack, newStack);
        }
        return builder.build();
    }

    private static <T> void mergeComponent(ItemStack.Builder builder, DataComponent<@NotNull T> component, ItemStack oldStack, ItemStack newStack) {
        if (!newStack.componentPatch().has(component) && oldStack.has(component)) {
            builder.set(component, Objects.requireNonNull(oldStack.get(component)));
        }
    }
}
