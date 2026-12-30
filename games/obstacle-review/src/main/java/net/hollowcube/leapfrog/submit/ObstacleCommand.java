package net.hollowcube.leapfrog.submit;

import net.hollowcube.command.dsl.CommandDsl;
import net.hollowcube.ipc.obstacle.ObstacleService;
import net.hollowcube.ipc.player.PlayerService;

public final class ObstacleCommand extends CommandDsl {

    public ObstacleCommand(PlayerService players, ObstacleService obstacles) {
        super("obstacle");

        description = "Manage obstacles";

        addSubcommand(new ObstacleSubmitCommand(players, obstacles));
    }
}
