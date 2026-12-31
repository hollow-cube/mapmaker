package net.hollowcube.leapfrog.race.item;

import net.hollowcube.leapfrog.race.StartMatchEvent;
import net.hollowcube.mapmaker.map.MapPlayer;
import net.hollowcube.mapmaker.map.MapWorld;
import net.hollowcube.mapmaker.map.item.handler.ItemHandler;
import net.hollowcube.mapmaker.to_be_refactored.BadSprite;
import net.kyori.adventure.key.Key;

public final class StartMatchItem extends ItemHandler {
    private static final BadSprite SPRITE = BadSprite.require("hud/hotbar/gameplay_on");

    public static final Key ID = Key.key("mapmaker:obstacle_race_start");
    public static final StartMatchItem INSTANCE = new StartMatchItem();

    private StartMatchItem() {
        super(ID, RIGHT_CLICK_ANY);
    }

    @Override
    public BadSprite sprite() {
        return SPRITE;
    }

    @Override
    protected void rightClicked(Click click) {
        var player = click.player();
        var world = MapWorld.forPlayer(player);
        if (world == null) return;

        world.callEvent(new StartMatchEvent(world, (MapPlayer) player));
    }
}
