package net.hollowcube.ipc.obstacle;

import java.util.List;

public record RaceLayout(List<Round> rounds, int countdownSeconds, int resultsSeconds) {
    public record Round(List<ObstacleInfo> obstacles) {}
}
