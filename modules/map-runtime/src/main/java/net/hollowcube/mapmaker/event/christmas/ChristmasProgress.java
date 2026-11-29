package net.hollowcube.mapmaker.event.christmas;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import it.unimi.dsi.fastutil.ints.IntArraySet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.ints.IntSets;
import net.hollowcube.mapmaker.player.PlayerSetting;

import java.util.HashMap;
import java.util.Map;

public record ChristmasProgress(Map<String, IntSet> presents) {
    // 2025 wrote `{"christmas_2025": true, "presents": [...]}`.
    private static final String LEGACY_ID = "christmas_2025";

    public static final ChristmasProgress EMPTY = new ChristmasProgress(Map.of());
    public static final PlayerSetting<ChristmasProgress> SETTING = PlayerSetting.create(
        "hub.event",
        EMPTY,
        ChristmasProgress::toJson,
        ChristmasProgress::fromJson
    );

    public IntSet found(String eventId) {
        return presents.getOrDefault(eventId, IntSets.emptySet());
    }

    public ChristmasProgress withFound(String eventId, int day) {
        var days = new IntArraySet(found(eventId));
        days.add(day);
        var copy = new HashMap<>(presents);
        copy.put(eventId, days);
        return new ChristmasProgress(Map.copyOf(copy));
    }

    static ChristmasProgress fromJson(JsonElement element) {
        if (!(element instanceof JsonObject json)) return EMPTY;
        var presents = new HashMap<String, IntSet>();
        for (var entry : json.entrySet()) {
            if (entry.getValue() instanceof JsonObject event
                && event.get("presents") instanceof JsonArray days) {
                presents.put(entry.getKey(), readDays(days));
            }
        }
        if (json.has(LEGACY_ID)
            && json.get(LEGACY_ID).isJsonPrimitive()
            && json.get("presents") instanceof JsonArray days) {
            presents.put(LEGACY_ID, readDays(days));
        }
        return new ChristmasProgress(Map.copyOf(presents));
    }

    static JsonElement toJson(ChristmasProgress progress) {
        var json = new JsonObject();
        progress.presents.forEach((id, days) -> {
            var array = new JsonArray();
            days.forEach(array::add);
            var event = new JsonObject();
            event.add("presents", array);
            json.add(id, event);
        });
        return json;
    }

    private static IntSet readDays(JsonArray array) {
        var days = new IntArraySet();
        for (var day : array) days.add(day.getAsInt());
        return days;
    }
}
