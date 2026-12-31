package net.hollowcube.leapfrog.race;

import net.hollowcube.mapmaker.map.MapPlayer;
import net.hollowcube.mapmaker.map.MapWorld;
import net.hollowcube.mapmaker.map.event.trait.Map2PlayerEvent;

record PlatformReachedEvent(
    MapWorld world,
    MapPlayer player,
    Platform platform
) implements Map2PlayerEvent {}
