package net.hollowcube.mapmaker.map.block.interaction;

import net.hollowcube.mapmaker.map.block.BlockTags;
import net.minestom.server.instance.block.Block;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class ButtonInteractionRuleTest {

    @Test
    void everyButtonHasClickSound() {
        for (var key : BlockTags.BUTTONS) {
            var block = Objects.requireNonNull(Block.fromKey(key));
            assertNotNull(ButtonInteractionRule.clickSound(block, true), key.asString());
            assertNotNull(ButtonInteractionRule.clickSound(block, false), key.asString());
        }
    }
}
