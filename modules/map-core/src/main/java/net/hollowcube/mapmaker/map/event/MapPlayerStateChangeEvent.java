package net.hollowcube.mapmaker.map.event;

import net.hollowcube.mapmaker.map.MapWorld;
import net.hollowcube.mapmaker.map.event.trait.Map2PlayerEvent;
import net.minestom.server.entity.Player;

/// Called once a player has been moved into a new state of the world (not on join or leave).
public record MapPlayerStateChangeEvent(MapWorld world, Player player) implements Map2PlayerEvent {
}
