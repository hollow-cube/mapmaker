package net.hollowcube.ipc.obstacle;

import java.util.List;
import java.util.UUID;

public record ObstacleSubmission(
    UUID owner,
    String name,
    List<String> gameplayTags,
    int endX,
    int endY
) {}
