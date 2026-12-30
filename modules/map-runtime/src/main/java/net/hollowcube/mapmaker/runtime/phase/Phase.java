package net.hollowcube.mapmaker.runtime.phase;

import net.minestom.server.event.EventFilter;
import net.minestom.server.event.EventNode;
import net.minestom.server.event.trait.InstanceEvent;
import net.minestom.server.timer.Scheduler;

import java.util.UUID;

/// One phase of a game. Phases manage game state, players may have their own states
/// in [net.hollowcube.mapmaker.map.PlayerState] which a phase may (or may not) manage.
///
/// Phases only start and end in the safe point, so player state changes made by either of those apply
/// in the same one. Scheduled tasks run in the instance tick, before any players, or at the start of
/// the safe point if they are [net.minestom.server.timer.ExecutionType#TICK_END].
///
/// Credit to [Minikloon/FSMgasm](https://github.com/Minikloon/FSMgasm).
public abstract class Phase {
    private final EventNode<InstanceEvent> eventNode = EventNode.type(
        UUID.randomUUID().toString(),
        EventFilter.INSTANCE
    );
    private final Scheduler scheduler = Scheduler.newScheduler();
    private volatile boolean finished;

    protected final EventNode<InstanceEvent> eventNode() {
        return eventNode;
    }

    protected final Scheduler scheduler() {
        return scheduler;
    }

    protected void start() {}

    protected void end() {}

    /// Ends this phase at the next safe point.
    protected final void finish() {
        finished = true;
    }

    final boolean isFinished() {
        return finished;
    }

    void processTick() {
        scheduler.processTick();
    }

    void processTickEnd() {
        scheduler.processTickEnd();
    }
}
