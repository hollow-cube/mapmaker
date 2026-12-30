package net.hollowcube.mapmaker.runtime.phase;

import net.hollowcube.common.util.FutureUtil;
import net.hollowcube.common.util.OpUtils;
import net.hollowcube.ipc.map.MapData;
import net.hollowcube.mapmaker.map.AbstractMapWorld;
import net.hollowcube.mapmaker.map.MapServer;
import net.hollowcube.mapmaker.map.PlayerState;
import net.hollowcube.mapmaker.runtime.MapWorlds;
import net.minestom.server.event.instance.InstanceTickEvent;
import net.minestom.server.timer.TaskSchedule;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.CompletableFuture;

public abstract class PhasedMapWorld<S extends PlayerState<S, W>, W extends PhasedMapWorld<S, W>> extends AbstractMapWorld<S, W> {

    private @Nullable Phase root;
    private boolean finished;

    protected PhasedMapWorld(MapServer server, MapData map, Class<S> stateClass) {
        super(server, map, makeMapInstance(map, 'g'), stateClass);
        MapWorlds.checkInitialized();

        eventNode().addListener(InstanceTickEvent.class, this::tick);
    }

    protected abstract Phase createRootPhase();

    private void tick(InstanceTickEvent event) {
        if (root == null) return;

        root.processTick();
    }

    @Override
    public TaskSchedule safePointTick() {
        if (!finished) {
            var root = OpUtils.or(this.root, this::startRoot);
            root.processTickEnd();
            if (root instanceof PhaseSeries series) series.advance();
            if (root.isFinished()) endRoot();
        }
        return super.safePointTick();
    }

    @Override
    public CompletableFuture<Void> close() {
        var closed = super.close();
        endRoot();
        return closed;
    }

    private Phase startRoot() {
        root = createRootPhase();
        eventNode().addChild(root.eventNode());
        root.start();
        return root;
    }

    private void endRoot() {
        finished = true;
        if (root == null) return;

        eventNode().removeChild(root.eventNode());
        root.end();
        root = null;

        for (var player : players()) {
            FutureUtil.submitVirtual(() -> server().bridge().joinHub(player));
        }
    }
}
