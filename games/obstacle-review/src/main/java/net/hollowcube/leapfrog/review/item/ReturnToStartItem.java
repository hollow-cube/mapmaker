package net.hollowcube.leapfrog.review.item;

import net.hollowcube.leapfrog.review.ReviewSession;
import net.hollowcube.mapmaker.map.item.handler.ItemHandler;
import net.hollowcube.mapmaker.to_be_refactored.BadSprite;
import net.kyori.adventure.key.Key;

public final class ReturnToStartItem extends ItemHandler {
    private static final BadSprite SPRITE = BadSprite.require("hud/hotbar/return_to_checkpoint");

    public static final Key ID = Key.key("mapmaker:obstacle_reset");
    public static final ReturnToStartItem INSTANCE = new ReturnToStartItem();

    private ReturnToStartItem() {
        super(ID, RIGHT_CLICK_ANY);
    }

    @Override
    public BadSprite sprite() {
        return SPRITE;
    }

    @Override
    protected void rightClicked(Click click) {
        ReviewSession.forPlayer(click.player()).reset();
    }
}
