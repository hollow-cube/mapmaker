package net.hollowcube.mapmaker.map.block.placement;

import net.minestom.server.coordinate.Point;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.instance.block.Block;
import net.minestom.server.instance.block.BlockFace;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;


public class DripstonePlacementRule extends WaterloggedPlacementRule {
    private static final String PROP_VERTICAL_DIRECTION = "vertical_direction"; // Tip, frustum, middle(0 or more), base
    private static final String PROP_THICKNESS = "thickness";
    private static final String PROP_ATTACHED = "attached";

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
                PROP_THICKNESS, getThickness(instance, placePosition, up),
                "waterlogged", waterlogged(placementState)
        ));
        if (block.getProperty(PROP_ATTACHED) == null) return placed;

        // Icicles mark the start of a run, i.e. the end placed against something other than an icicle.
        var behind = instance.getBlock(placePosition.add(0, up ? -1 : 1, 0), Block.Getter.Condition.TYPE);
        return placed.withProperty(PROP_ATTACHED, String.valueOf(behind.id() != block.id()));
    }

    @Override
    public @NotNull Block blockUpdate(@NotNull UpdateState updateState) {
        var direction = updateState.currentBlock().getProperty(PROP_VERTICAL_DIRECTION).equals("up");
        var newThickness = getThickness(updateState.instance(), updateState.blockPosition(), direction);
        return updateState.currentBlock().withProperty(PROP_THICKNESS, newThickness);
    }

    private @NotNull String getThickness(@NotNull Block.Getter instance, @NotNull Point blockPosition, boolean direction) {
        var abovePosition = blockPosition.add(0, direction ? 1 : -1, 0);
        var aboveBlock = instance.getBlock(abovePosition, Block.Getter.Condition.TYPE);

        // If there is no speleothem of this type above, it is always a tip
        if (aboveBlock.id() != block.id())
            return "tip";
        // If there is an opposite facing one above, it is always a merged tip
        if ((direction ? "down" : "up").equals(aboveBlock.getProperty(PROP_VERTICAL_DIRECTION)))
            return "tip_merge";

        // If the one above this is a tip, it is a frustum
        var aboveThickness = aboveBlock.getProperty(PROP_THICKNESS);
        if ("tip".equals(aboveThickness) || "tip_merge".equals(aboveThickness))
            return "frustum";

        // At this pos we know that there is one above, and that it is facing the same direction.
        var belowPosition = blockPosition.add(0, direction ? -1 : 1, 0);
        var belowBlock = instance.getBlock(belowPosition, Block.Getter.Condition.TYPE);

        // If there is none below, it is always a base
        if (belowBlock.id() != block.id())
            return "base";

        // Otherwise it is a middle
        return "middle";
    }

    @Override
    public int maxUpdateDistance() {
        return 2;
    }
}
