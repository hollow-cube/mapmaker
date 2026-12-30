package net.hollowcube.mapmaker.runtime.freeform;

import net.hollowcube.mapmaker.map.MapWorld;

public interface FreeformRuntimeLoader {
    FreeformRuntimeLoader NONE = new FreeformRuntimeLoader() {
        @Override
        public String name() {
            return "";
        }

        @Override
        public FreeformRuntime create(FreeformMapWorld world) {
            return FreeformRuntime.NONE;
        }
    };

    String name();

    FreeformRuntime create(FreeformMapWorld world);

    default void configureEditor(MapWorld world) {}
}
