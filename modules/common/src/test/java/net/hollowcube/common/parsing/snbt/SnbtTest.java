package net.hollowcube.common.parsing.snbt;

import net.kyori.adventure.nbt.BinaryTagTypes;
import net.kyori.adventure.nbt.ByteBinaryTag;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.nbt.FloatBinaryTag;
import net.kyori.adventure.nbt.IntBinaryTag;
import net.kyori.adventure.nbt.ShortBinaryTag;
import net.kyori.adventure.nbt.StringBinaryTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class SnbtTest {

    @Test
    void preservesMixedListTypes() {
        var compound = (CompoundBinaryTag) Snbt.parse("{floatFirst:[24f,336],intFirst:[24,336f,1b,2s,\"two\"]}");

        var floatFirst = compound.getList("floatFirst");
        assertEquals(BinaryTagTypes.LIST_WILDCARD, floatFirst.elementType());
        assertEquals(24F, assertInstanceOf(FloatBinaryTag.class, floatFirst.get(0)).value());
        assertEquals(336, assertInstanceOf(IntBinaryTag.class, floatFirst.get(1)).value());

        var intFirst = compound.getList("intFirst");
        assertEquals(BinaryTagTypes.LIST_WILDCARD, intFirst.elementType());
        assertEquals(24, assertInstanceOf(IntBinaryTag.class, intFirst.get(0)).value());
        assertEquals(336F, assertInstanceOf(FloatBinaryTag.class, intFirst.get(1)).value());
        assertEquals(1, assertInstanceOf(ByteBinaryTag.class, intFirst.get(2)).value());
        assertEquals(2, assertInstanceOf(ShortBinaryTag.class, intFirst.get(3)).value());
        assertEquals("two", assertInstanceOf(StringBinaryTag.class, intFirst.get(4)).value());
    }
}
