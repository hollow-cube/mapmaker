package net.hollowcube.mapmaker.map.util;

import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.minestom.server.item.ItemStack;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;

class NbtUtilV2Test {

    @Test
    void readsUnusableItemIdAsAir() {
        for (var id : new String[]{"", "not an item", "minecraft:not_an_item"}) {
            var item = CompoundBinaryTag.builder().putString("id", id).build();
            assertSame(ItemStack.AIR, NbtUtilV2.readItemStack(item), id);
        }
        assertSame(ItemStack.AIR, NbtUtilV2.readItemStack(CompoundBinaryTag.empty()));
    }
}
