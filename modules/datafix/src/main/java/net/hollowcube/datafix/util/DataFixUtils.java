package net.hollowcube.datafix.util;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.kyori.adventure.key.InvalidKeyException;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.json.JSONOptions;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.ArrayList;
import java.util.List;

public final class DataFixUtils {
    public static final Gson GSON = new Gson();

    private static final GsonComponentSerializer GSON_SERIALIZER = GsonComponentSerializer.builder()
            .editOptions(b -> b.value(JSONOptions.EMIT_COMPACT_TEXT_COMPONENT, false))
            .build();

    public static String namespaced(String value) {
        if (value == null) return value;
        try {
            return Key.key(value).toString();
        } catch (InvalidKeyException ignored) {
            return value;
        }
    }

    public static String dyeColorIdToName(int id) {
        return switch (id) {
            case 1 -> "orange";
            case 2 -> "magenta";
            case 3 -> "light_blue";
            case 4 -> "yellow";
            case 5 -> "lime";
            case 6 -> "pink";
            case 7 -> "gray";
            case 8 -> "light_gray";
            case 9 -> "cyan";
            case 10 -> "purple";
            case 11 -> "blue";
            case 12 -> "brown";
            case 13 -> "green";
            case 14 -> "red";
            case 15 -> "black";
            default -> "white";
        };
    }

    public static Value ensureTextComponentString(Value value) {
        String raw = value.as(String.class, null);
        if (raw == null) return null;

        try {
            var object = GSON.fromJson(raw, JsonObject.class);
            return Value.wrap(object.toString());
        } catch (RuntimeException ignored) {
            // Not valid json, continue
        }
        try {
            var component = LegacyComponentSerializer.legacySection().deserialize(raw);
            return Value.wrap(GSON_SERIALIZER.serialize(component));
        } catch (RuntimeException ignored) {
            // Not valid legacy component, continue
        }
        return Value.wrap("{\"text\":\"" + raw.replace("\"", "\\\"") + "\"}");
    }

    public static Value deepCopy(Value value) {
        return switch (value) {
            case MapValue _ -> {
                var copy = Value.emptyMap();
                value.forEachEntry((key, entry) -> copy.put(key, deepCopy(entry)));
                yield copy;
            }
            case ListValue _ -> {
                var copy = Value.emptyList();
                for (var entry : value) copy.put(deepCopy(entry));
                yield copy;
            }
            case ByteArrayValue(byte[] array) -> new ByteArrayValue(array.clone());
            case IntArrayValue(int[] array) -> new IntArrayValue(array.clone());
            case LongArrayValue(long[] array) -> new LongArrayValue(array.clone());
            default -> value;
        };
    }

    /// Applies a component rename, removal (empty `newIds`) or split to the `!id` removal markers in a
    /// component patch, and optionally to `minecraft:tooltip_display.hidden_components`. The component
    /// value itself is left to the caller.
    public static void fixComponentIdReferences(Value components, String oldId, List<String> newIds, boolean includeHidden) {
        var markers = new ArrayList<String>();
        components.forEachEntry((key, _) -> {
            if (key.startsWith("!") && oldId.equals(namespaced(key.substring(1))))
                markers.add(key);
        });
        for (var marker : markers) {
            var value = components.remove(marker);
            for (var newId : newIds) components.put("!" + newId, deepCopy(value));
        }

        if (!includeHidden) return;
        var hidden = components.get("minecraft:tooltip_display").get("hidden_components");
        if (!hidden.isListLike()) return;
        var fixed = Value.emptyList();
        boolean changed = false;
        for (var entry : hidden) {
            if (oldId.equals(namespaced(entry.as(String.class, null)))) {
                newIds.forEach(fixed::put);
                changed = true;
            } else {
                fixed.put(entry);
            }
        }
        if (changed) components.get("minecraft:tooltip_display").put("hidden_components", fixed);
    }

}
