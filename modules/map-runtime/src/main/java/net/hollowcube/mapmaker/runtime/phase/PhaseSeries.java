package net.hollowcube.mapmaker.runtime.phase;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Queue;

/// Runs the set of phases sequentially
public class PhaseSeries extends Phase {
    private final Queue<Phase> remaining = new ArrayDeque<>();
    private @Nullable Phase current;

    public final void add(Phase phase) {
        remaining.add(phase);
    }

    @Override
    protected void start() {
        next();
    }

    @Override
    final void processTick() {
        super.processTick();
        if (current != null) current.processTick();
    }

    @Override
    final void processTickEnd() {
        super.processTickEnd();
        if (current != null) current.processTickEnd();
    }

    @Override
    protected void end() {
        endCurrent();
    }

    final void advance() {
        if (isFinished()) return;

        if (current != null) {
            if (current instanceof PhaseSeries series) series.advance();
            if (current.isFinished()) next();
        }
        if (current == null) finish();
    }

    private void next() {
        endCurrent();
        current = remaining.poll();
        if (current == null) return;

        eventNode().addChild(current.eventNode());
        current.start();
    }

    private void endCurrent() {
        if (current == null) return;

        eventNode().removeChild(current.eventNode());
        current.end();
        current = null;
    }
}
