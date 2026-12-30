package net.hollowcube.ipc.obstacle;

import net.hollowcube.ipc.Blob;
import net.hollowcube.ipc.player.PlayerStub;

/// @param blocks zstd compressed `EditBuffer`
public record ObstacleData(
    int id,
    PlayerStub owner,
    String name,
    Blob blocks,
    int endX,
    int endY
) {}
