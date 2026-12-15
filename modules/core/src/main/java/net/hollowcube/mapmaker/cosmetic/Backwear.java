package net.hollowcube.mapmaker.cosmetic;

import net.hollowcube.mapmaker.backpack.Rarity;
import net.hollowcube.mapmaker.cosmetic.impl.ModelCosmeticImpl;
import org.jetbrains.annotations.NotNull;

public final class Backwear {

    // Christmas Event
    public static Cosmetic GINGERBREAD_BACKPACK = builder("gingerbread_backpack")
            .hidden()
            .rarity(Rarity.RARE)
            .tags(CosmeticTag.LIMITED_TIME)
            .build();

    public static @NotNull Cosmetic.Builder builder(@NotNull String id) {
        return new Cosmetic.Builder(CosmeticType.BACKWEAR, id)
                .impl(ModelCosmeticImpl::new);
    }
}
