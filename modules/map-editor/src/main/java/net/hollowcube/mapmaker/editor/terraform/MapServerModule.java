package net.hollowcube.mapmaker.editor.terraform;

import net.hollowcube.mapmaker.map.block.handler.BlockHandlers;
import net.hollowcube.mapmaker.map.entity.MapEntityType;
import net.hollowcube.mapmaker.map.instance.ChunkExt;
import net.hollowcube.terraform.apply.HeightmapView;
import net.hollowcube.terraform.legacy.TerraformModule;
import net.hollowcube.terraform.legacy.event.TerraformPreSpawnEntityEvent;
import net.hollowcube.terraform.legacy.storage.TerraformStorage;
import net.minestom.server.event.EventFilter;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.trait.InstanceEvent;
import net.minestom.server.instance.Chunk;
import net.minestom.server.instance.block.Block;

import java.util.*;
import java.util.function.Function;

public class MapServerModule implements TerraformModule {

    private final EventNode<InstanceEvent> eventNode = EventNode.type("map-terraform", EventFilter.INSTANCE)
            .addListener(TerraformPreSpawnEntityEvent.class, this::handleSpawnEntity);

    @Override
    public Set<TerraformStorage> storageTypes() {
        return Set.of(new TerraformStorageHttp());
    }

    @Override
    public Set<EventNode<InstanceEvent>> eventNodes() {
        return Set.of(eventNode);
    }

    @Override
    public Map<Integer, Block> blockStateOverrides() {
        var overrides = new HashMap<Integer, Block>();

        BlockHandlers.byBlock().forEach((key, handler) -> {
            for (var state : Objects.requireNonNull(Block.fromKey(key)).possibleStates()) {
                overrides.put(state.stateId(), state.withHandler(handler));
            }
        });

        return overrides;
    }

    @Override
    public Function<Chunk, Collection<HeightmapView>> heightmaps() {
        return chunk -> chunk instanceof ChunkExt ext
                ? ext.heightmaps().asTerraformViews()
                : List.of();
    }

    private void handleSpawnEntity(TerraformPreSpawnEntityEvent event) {
        event.setConstructor(MapEntityType::create);
    }

}
