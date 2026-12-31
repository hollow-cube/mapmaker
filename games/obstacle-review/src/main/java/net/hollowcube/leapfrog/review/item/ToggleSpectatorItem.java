package net.hollowcube.leapfrog.review.item;

import net.hollowcube.leapfrog.review.ReviewSession;
import net.hollowcube.mapmaker.map.item.handler.ItemHandler;
import net.hollowcube.mapmaker.to_be_refactored.BadSprite;
import net.kyori.adventure.key.Key;

public final class ToggleSpectatorItem extends ItemHandler {
    private static final BadSprite SPRITE_ON = BadSprite.require("hud/hotbar/enter_spectator");
    private static final BadSprite SPRITE_OFF = BadSprite.require("hud/hotbar/exit_spectator");

    public static final Key ID_ON = Key.key("mapmaker:obstacle_spectate_on");
    public static final Key ID_OFF = Key.key("mapmaker:obstacle_spectate_off");
    public static final ToggleSpectatorItem INSTANCE_ON = new ToggleSpectatorItem(true);
    public static final ToggleSpectatorItem INSTANCE_OFF = new ToggleSpectatorItem(false);

    private final boolean spectate;

    private ToggleSpectatorItem(boolean spectate) {
        super(spectate ? ID_ON : ID_OFF, RIGHT_CLICK_ANY);
        this.spectate = spectate;
    }

    @Override
    public BadSprite sprite() {
        return spectate ? SPRITE_ON : SPRITE_OFF;
    }

    @Override
    protected void rightClicked(Click click) {
        var session = ReviewSession.forPlayer(click.player());
        if (spectate) session.spectate();
        else session.reset();
    }
}
