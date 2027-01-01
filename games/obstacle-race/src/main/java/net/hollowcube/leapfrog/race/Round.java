package net.hollowcube.leapfrog.race;

import net.hollowcube.leapfrog.Obstacle;

import java.util.List;

record Round(List<Obstacle> obstacles, int seconds, int requiredPercent) {}
