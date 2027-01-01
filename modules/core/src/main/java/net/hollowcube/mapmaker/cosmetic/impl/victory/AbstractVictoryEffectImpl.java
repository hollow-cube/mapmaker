package net.hollowcube.mapmaker.cosmetic.impl.victory;

import net.hollowcube.mapmaker.cosmetic.Cosmetic;
import net.hollowcube.mapmaker.cosmetic.CosmeticType;
import net.hollowcube.mapmaker.cosmetic.impl.CosmeticImpl;
import net.minestom.server.coordinate.Point;
import net.minestom.server.entity.Player;
import org.jetbrains.annotations.NonBlocking;
import org.jetbrains.annotations.NotNull;

import static net.hollowcube.mapmaker.player.LocalPlayer.localPlayer;

public abstract class AbstractVictoryEffectImpl extends CosmeticImpl {
    /// Does nothing if the player has no victory effect on.
    @NonBlocking
    public static void trigger(@NotNull Player player) {
        var cosmetic = Cosmetic.byId(
            CosmeticType.VICTORY_EFFECT,
            localPlayer(player).getSetting(CosmeticType.VICTORY_EFFECT.setting())
        );
        if (cosmetic != null && cosmetic.impl() instanceof AbstractVictoryEffectImpl impl)
            impl.trigger(player, player.getPosition());
    }

    public AbstractVictoryEffectImpl(@NotNull Cosmetic cosmetic) {
        super(cosmetic);
    }

    @NonBlocking
    public abstract void trigger(@NotNull Player player, @NotNull Point position);

}
