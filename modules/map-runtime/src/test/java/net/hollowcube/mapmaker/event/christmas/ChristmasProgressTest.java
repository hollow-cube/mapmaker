package net.hollowcube.mapmaker.event.christmas;

import com.google.gson.JsonParser;
import it.unimi.dsi.fastutil.ints.IntSet;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChristmasProgressTest {

    @Test
    void the2025ShapeIsReadAsThatYearAndKeptWhenAnotherYearIsAdded() {
        var legacy = JsonParser.parseString("{\"christmas_2025\": true, \"presents\": [1, 4]}");
        var progress = ChristmasProgress.fromJson(legacy);
        assertEquals(IntSet.of(1, 4), progress.found("christmas_2025"));

        var updated = ChristmasProgress.fromJson(
            ChristmasProgress.toJson(progress.withFound("christmas_2026", 3))
        );
        assertEquals(IntSet.of(1, 4), updated.found("christmas_2025"));
        assertEquals(IntSet.of(3), updated.found("christmas_2026"));
    }
}
