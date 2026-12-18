package net.hollowcube.mapmaker.map.block.placement;

import net.minestom.server.coordinate.Point;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.instance.block.Block;
import net.minestom.server.instance.block.BlockFace;
import net.minestom.server.instance.block.BlockTags;
import net.minestom.server.registry.RegistryTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;


public class DripstonePlacementRule extends WaterloggedPlacementRule {
    private static final String PROP_VERTICAL_DIRECTION = "vertical_direction"; // Tip, frustum, middle(0 or more), base
    private static final String PROP_THICKNESS = "thickness";
    private static final String PROP_ATTACHED = "attached";

    private static final RegistryTag<Block> SPELEOTHEMS = Objects.requireNonNull(Block.staticRegistry().getTag(BlockTags.SPELEOTHEMS));

    public DripstonePlacementRule(@NotNull Block block) {
        super(block);
    }

    @Override
    public @Nullable Block blockPlace(@NotNull PlacementState placementState) {
        var blockFace = Objects.requireNonNullElse(placementState.blockFace(), BlockFace.TOP);
        var direction = switch (blockFace) {
            case TOP -> "up";
            case BOTTOM -> "down";
            default -> Objects.requireNonNullElse(placementState.cursorPosition(), Vec.ZERO).y() < 0.5 ? "up" : "down";
        };
        var instance = placementState.instance();
        var placePosition = placementState.placePosition();
        boolean up = direction.equals("up");
        var placed = block.withProperties(Map.of(
                PROP_VERTICAL_DIRECTION, direction,
                PROP_THICKNESS, getThickness(instance, placePosition, up, !placementState.isPlayerShifting()),
                "waterlogged", waterlogged(placementState)
        ));
        if (block.getProperty(PROP_ATTACHED) == null) return placed;

        var behind = instance.getBlock(placePosition.add(0, up ? -1 : 1, 0), Block.Getter.Condition.TYPE);
        return placed.withProperty(PROP_ATTACHED, String.valueOf(behind.id() != block.id()));
    }

    @Override
    public @NotNull Block blockUpdate(@NotNull UpdateState updateState) {
        var current = updateState.currentBlock();
        var up = "up".equals(current.getProperty(PROP_VERTICAL_DIRECTION));
        var mergeOpposingTips = "tip_merge".equals(current.getProperty(PROP_THICKNESS));
        var newThickness = getThickness(updateState.instance(), updateState.blockPosition(), up, mergeOpposingTips);
        return current.withProperty(PROP_THICKNESS, newThickness);
    }

    private @NotNull String getThickness(@NotNull Block.Getter instance, @NotNull Point blockPosition, boolean up, boolean mergeOpposingTips) {
        var tipDirection = up ? "up" : "down";
        var inFront = instance.getBlock(blockPosition.add(0, up ? 1 : -1, 0), Block.Getter.Condition.TYPE);

        if (inFront.id() == block.id() && isSpeleothem(inFront, up ? "down" : "up"))
            return mergeOpposingTips || "tip_merge".equals(inFront.getProperty(PROP_THICKNESS)) ? "tip_merge" : "tip";
        if (!isSpeleothem(inFront, tipDirection))
            return "tip";

        var inFrontThickness = inFront.getProperty(PROP_THICKNESS);
        if ("tip".equals(inFrontThickness) || "tip_merge".equals(inFrontThickness))
            return "frustum";

        var behind = instance.getBlock(blockPosition.add(0, up ? -1 : 1, 0), Block.Getter.Condition.TYPE);
        return isSpeleothem(behind, tipDirection) ? "middle" : "base";
    }

    private static boolean isSpeleothem(@NotNull Block block, @NotNull String tipDirection) {
        return SPELEOTHEMS.contains(block) && tipDirection.equals(block.getProperty(PROP_VERTICAL_DIRECTION));
    }

    @Override
    public int maxUpdateDistance() {
        return 2;
    }
}
