package net.hollowcube.mapmaker.map.block.interaction;

import org.jetbrains.annotations.NotNull;

public class ToggleLitInteractionRule implements BlockInteractionRule {

    @Override
    public @NotNull SneakState sneakState() {
        return SneakState.SNEAKING;
    }

    @Override
    public boolean handleInteraction(@NotNull Interaction interaction) {
        var item = interaction.item();
        if (item.material().block() != null) return false;
        var blockPosition = interaction.blockPosition();
        var block = interaction.getBlock(blockPosition);

        var newState = String.valueOf("false".equals(block.getProperty("lit")));
        interaction.setBlock(blockPosition, block.withProperty("lit", newState));
        return true;
    }

}
