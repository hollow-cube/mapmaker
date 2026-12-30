package net.hollowcube.leapfrog.review;

import com.google.gson.JsonParseException;
import net.hollowcube.terraform.buffer.EditBuffer;
import net.kyori.adventure.nbt.BinaryTag;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.nbt.ListBinaryTag;
import net.kyori.adventure.nbt.StringBinaryTag;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.minestom.server.codec.Codec;
import net.minestom.server.codec.Transcoder;
import net.minestom.server.instance.block.Block;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/// Collects text players could have written in a map (eg on a sign, display entity, etc).
///
/// Useful for staff to review for naughty builders...
final class TextFinder {
    // Keys that sometimes contain text.
    // we just over collect rather than trying to be super specific.
    private static final Set<String> KEYS = Set.of(
        "messages",
        "text",
        "CustomName",
        "custom_name",
        "item_name",
        "lore",
        "title",
        "pages"
    );

    static List<String> find(EditBuffer blocks) {
        var texts = new LinkedHashSet<String>();
        blocks.forEachSection(
            (_, _, _, section) -> section.forEachBlockEntity((_, _, _, block) -> {
                if (block.nbt() == null) return;
                if (block.compare(Block.PLAYER_HEAD) || block.compare(Block.PLAYER_WALL_HEAD))
                    return; // dnc about head names
                // still kind of an over approximation, but its fine.

                collect(texts, block.nbt());
            })
        );
        for (var entity : blocks.entities()) {
            if (entity.data() == null) continue;
            collect(texts, entity.data().nbt());
        }
        return List.copyOf(texts);
    }

    private static void collect(Set<String> texts, BinaryTag tag) {
        switch (tag) {
            case CompoundBinaryTag compound -> {
                for (var entry : compound) {
                    var key = entry.getKey();
                    if (KEYS.contains(key.substring(key.indexOf(':') + 1))) {
                        var text = read(key, entry.getValue());
                        if (!text.isEmpty()) texts.add(text);
                    } else {
                        collect(texts, entry.getValue());
                    }
                }
            }
            case ListBinaryTag list -> list.forEach(child -> collect(texts, child));
            default -> {}
        }
    }

    private static String read(String key, BinaryTag tag) {
        if (tag instanceof ListBinaryTag lines) {
            return lines.stream()
                .map(line -> read(key, line))
                .filter(line -> !line.isEmpty())
                .collect(Collectors.joining(" "));
        }
        if (tag instanceof CompoundBinaryTag compound) {
            // Books wrap theirs to go with a filtered version, and lists of mixed types wrap the
            // elements which aren't compounds under an empty key
            var wrapped = compound.get(compound.contains("raw") ? "raw" : "");
            if (wrapped != null) return read(key, wrapped);
        }

        Component text;
        if (key.equals("CustomName") && tag instanceof StringBinaryTag json) {
            try {
                text = GsonComponentSerializer.gson().deserialize(json.value());
            } catch (JsonParseException _) {
                text = Component.text(json.value());
            }
        } else {
            text = Codec.COMPONENT.decode(Transcoder.NBT, tag).orElse(Component.empty());
        }

        return PlainTextComponentSerializer.plainText()
            .serialize(text)
            .replaceAll("\\s+", " ")
            .strip();
    }

}
