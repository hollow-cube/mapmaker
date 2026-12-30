package net.hollowcube.leapfrog.review;

import net.hollowcube.mapmaker.map.item.handler.ItemHandler;
import net.hollowcube.mapmaker.to_be_refactored.BadSprite;
import net.kyori.adventure.key.Key;
import net.minestom.server.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

final class ReviewItem extends ItemHandler {
    static final Key RESET = Key.key("mapmaker:obstacle_reset");
    static final Key SPECTATE_ON = Key.key("mapmaker:obstacle_spectate_on");
    static final Key SPECTATE_OFF = Key.key("mapmaker:obstacle_spectate_off");
    static final Key REVIEW = Key.key("mapmaker:obstacle_review");

    private final @Nullable BadSprite sprite;
    private final Consumer<Player> onUse;

    ReviewItem(Key key, String sprite, Consumer<Player> onUse) {
        super(key, RIGHT_CLICK_ANY);
        this.sprite = BadSprite.SPRITE_MAP.get(sprite);
        this.onUse = onUse;
    }

    @Override
    public @Nullable BadSprite sprite() {
        return sprite;
    }

    @Override
    protected void rightClicked(Click click) {
        onUse.accept(click.player());
    }
}
