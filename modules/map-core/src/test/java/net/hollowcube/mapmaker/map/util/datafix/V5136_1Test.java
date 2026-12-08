package net.hollowcube.mapmaker.map.util.datafix;

import net.hollowcube.datafix.DataFixer;
import net.hollowcube.datafix.DataTypes;
import net.kyori.adventure.nbt.BinaryTag;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.nbt.ListBinaryTag;
import net.kyori.adventure.nbt.StringBinaryTag;
import net.minestom.server.MinecraftServer;
import net.minestom.server.codec.Transcoder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class V5136_1Test {

    @BeforeAll
    static void setup() {
        MinecraftServer.init();
        DataFixer.buildModel();
    }

    @Test
    void namedOrLoredItemsKeepUnsplitTooltips() {
        var lored = upgrade(5023, item(CompoundBinaryTag.builder()
            .put("minecraft:lore", ListBinaryTag.from(List.of(StringBinaryTag.stringBinaryTag("a"))))
            .put("minecraft:tooltip_display", CompoundBinaryTag.builder()
                .put("hidden_components", ListBinaryTag.from(List.of(StringBinaryTag.stringBinaryTag("minecraft:enchantments"))))
                .build())
            .build()));
        var tooltip = lored.getCompound("minecraft:tooltip_display");
        assertFalse(tooltip.getBoolean("split_lines", true));
        assertEquals(1, tooltip.getList("hidden_components").size());

        var named = upgrade(5135, item(CompoundBinaryTag.builder()
            .putString("minecraft:custom_name", "b")
            .build()));
        assertFalse(named.getCompound("minecraft:tooltip_display").getBoolean("split_lines", true));

        var plain = upgrade(5023, item(CompoundBinaryTag.builder()
            .putInt("minecraft:max_stack_size", 2)
            .build()));
        assertNull(plain.get("minecraft:tooltip_display"));
    }

    @Test
    void snowballEmittersBecomeSnowballItemParticles() {
        var snowball = upgradeMarker(5135, emitter("ITEM_SNOWBALL"));
        assertEquals("minecraft:item", snowball.getString("particle"));
        assertEquals("minecraft:snowball", snowball.getString("item"));
        assertEquals("mapmaker:particle_emitter", snowball.getString("type"));

        var flame = upgradeMarker(5025, emitter("minecraft:flame"));
        assertEquals("minecraft:flame", flame.getString("particle"));
        assertFalse(flame.keySet().contains("item"));
    }

    private static CompoundBinaryTag emitter(String particle) {
        return CompoundBinaryTag.builder()
            .putString("id", "minecraft:marker")
            .put("data", CompoundBinaryTag.builder()
                .putString("type", "mapmaker:particle_emitter")
                .putString("particle", particle)
                .build())
            .build();
    }

    private static CompoundBinaryTag upgradeMarker(int fromVersion, CompoundBinaryTag marker) {
        var upgraded = DataFixer.upgrade(DataTypes.ENTITY, Transcoder.NBT, marker, fromVersion, DataFixer.maxVersion());
        return ((CompoundBinaryTag) upgraded).getCompound("data");
    }

    private static CompoundBinaryTag item(CompoundBinaryTag components) {
        return CompoundBinaryTag.builder()
            .putString("id", "minecraft:stick")
            .putInt("count", 1)
            .put("components", components)
            .build();
    }

    private static CompoundBinaryTag upgrade(int fromVersion, BinaryTag item) {
        var upgraded = DataFixer.upgrade(DataTypes.ITEM_STACK, Transcoder.NBT, item, fromVersion, DataFixer.maxVersion());
        return ((CompoundBinaryTag) upgraded).getCompound("components");
    }
}
