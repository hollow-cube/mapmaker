package net.hollowcube.leapfrog.race;

import net.hollowcube.mapmaker.map.MapPlayer;
import net.hollowcube.mapmaker.map.MapWorld;
import net.hollowcube.mapmaker.map.event.trait.Map2PlayerEvent;

public record PlayerEliminatedEvent(MapWorld world, MapPlayer player) implements Map2PlayerEvent {}
