package net.hollowcube.mapmaker.cosmetic;

import net.hollowcube.mapmaker.backpack.Rarity;
import org.jetbrains.annotations.NotNull;

/// Unlockable chat emojis, see [net.hollowcube.mapmaker.misc.Emoji].
public final class Emojis {

    // Christmas Event
    public static Cosmetic PRESENT = builder("present")
            .hidden()
            .rarity(Rarity.RARE)
            .tags(CosmeticTag.LIMITED_TIME)
            .build();
    public static Cosmetic COAL = builder("coal")
            .hidden()
            .rarity(Rarity.RARE)
            .tags(CosmeticTag.LIMITED_TIME)
            .build();

    public static @NotNull Cosmetic.Builder builder(@NotNull String id) {
        return new Cosmetic.Builder(CosmeticType.EMOJI, id);
    }
}
