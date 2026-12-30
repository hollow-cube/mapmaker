package net.hollowcube.leapfrog.review;

import net.hollowcube.terraform.buffer.EditBuffer;
import net.hollowcube.terraform.entity.EntityEdit;
import net.hollowcube.terraform.util.TypedData;
import net.kyori.adventure.nbt.TagStringIO;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.instance.block.Block;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TextFinderTest {

    @Test
    void find_readsBlocksAndEntitiesWithoutFormatting() throws IOException {
        var blocks = EditBuffer.builder()
            .setBlockState(
                0,
                0,
                0,
                block(
                    Block.OAK_SIGN,
                    """
                {front_text:{messages:[{"":"one"},{text:"two",obfuscated:true},{"":""},{"":""}]},
                 back_text:{messages:["","","",""]}}"""
                )
            )
            .setBlockState(
                1,
                0,
                0,
                block(
                    Block.LECTERN,
                    """
                {Book:{id:"minecraft:written_book",components:{"minecraft:written_book_content":
                {title:{raw:"a book"},pages:[{raw:"page 1"},{raw:{text:"page 2"}}]}}}}"""
                )
            )
            .setBlockState(2, 0, 0, block(Block.PLAYER_HEAD, "{custom_name:\"never shown\"}"))
            .addEntityEdit(
                entity(
                    "minecraft:text_display",
                    """
                {text:{text:"parent\nline",extra:["!"]},
                 Passengers:[{id:"minecraft:text_display",text:"passenger"}]}"""
                )
            )
            .addEntityEdit(
                entity(
                    "minecraft:armor_stand",
                    """
                {CustomName:'{"text":"stand"}'}"""
                )
            )
            // Again, but only listed once
            .addEntityEdit(entity("minecraft:text_display", "{text:\"passenger\"}"))
            .build();

        assertEquals(
            List.of("a book", "one two", "page 1 page 2", "parent line!", "passenger", "stand"),
            TextFinder.find(blocks).stream().sorted().toList()
        );
    }

    private static Block block(Block block, String nbt) throws IOException {
        return block.withNbt(TagStringIO.tagStringIO().asCompound(nbt));
    }

    private static EntityEdit entity(String type, String nbt) throws IOException {
        var data = new TypedData(type, TagStringIO.tagStringIO().asCompound(nbt));
        return new EntityEdit(UUID.randomUUID(), Pos.ZERO, data);
    }
}
