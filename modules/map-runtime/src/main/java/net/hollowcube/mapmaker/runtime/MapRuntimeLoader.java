package net.hollowcube.mapmaker.runtime;

import net.hollowcube.ipc.map.MapData;
import net.hollowcube.mapmaker.map.AbstractMapWorld;
import net.hollowcube.mapmaker.map.MapServer;
import net.hollowcube.mapmaker.map.MapWorld;
import net.hollowcube.mapmaker.runtime.freeform.FreeformMapWorld;
import net.hollowcube.mapmaker.runtime.freeform.FreeformRuntime;

public interface MapRuntimeLoader {
    MapRuntimeLoader NONE = new MapRuntimeLoader() {
        @Override
        public String name() {
            return "";
        }

        @Override
        public AbstractMapWorld<?, ?> create(MapServer server, MapData map) {
            return new FreeformMapWorld(server, map, _ -> FreeformRuntime.NONE);
        }
    };

    String name();

    AbstractMapWorld<?, ?> create(MapServer server, MapData map);

    default void configureEditor(MapWorld world) {}
}
