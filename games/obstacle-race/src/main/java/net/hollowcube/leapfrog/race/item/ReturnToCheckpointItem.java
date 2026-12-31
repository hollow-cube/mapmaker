package net.hollowcube.leapfrog.race.item;

import net.hollowcube.leapfrog.race.RaceState;
import net.hollowcube.leapfrog.race.RaceWorld;
import net.hollowcube.mapmaker.map.MapWorld;
import net.hollowcube.mapmaker.map.item.handler.ItemHandler;
import net.hollowcube.mapmaker.to_be_refactored.BadSprite;
import net.kyori.adventure.key.Key;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.RelativeFlags;

public final class ReturnToCheckpointItem extends ItemHandler {
    private static final BadSprite SPRITE = BadSprite.require("hud/hotbar/return_to_checkpoint");

    public static final Key ID = Key.key("mapmaker:obstacle_race_checkpoint");
    public static final ReturnToCheckpointItem INSTANCE = new ReturnToCheckpointItem();

    private ReturnToCheckpointItem() {
        super(ID, RIGHT_CLICK_ANY);
    }

    @Override
    public BadSprite sprite() {
        return SPRITE;
    }

    @Override
    protected void rightClicked(Click click) {
        var player = click.player();
        if (!(MapWorld.forPlayer(player) instanceof RaceWorld world)) return;
        if (!(world.getPlayerState(player) instanceof RaceState.Racing racing)) return;

        var _ = player.teleport(
            racing.checkpoint().spawnPoint(),
            Vec.ZERO,
            null,
            RelativeFlags.NONE
        );
    }
}
