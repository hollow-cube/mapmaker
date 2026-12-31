package net.hollowcube.ipc.obstacle;

import net.hollowcube.ipc.player.PlayerStub;

/// An obstacle without its blocks.
public record ObstacleInfo(int id, PlayerStub owner, String name, int endX, int endY) {}
