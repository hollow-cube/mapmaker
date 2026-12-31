package net.hollowcube.leapfrog.race;

import net.hollowcube.mapmaker.runtime.phase.Phase;
import org.jetbrains.annotations.Nullable;

final class RoundPhase extends Phase {
    private final RaceWorld world;
    private final MatchPhase match;
    private @Nullable Platform end;

    RoundPhase(RaceWorld world, MatchPhase match) {
        this.world = world;
        this.match = match;

        eventNode().addListener(PlatformReachedEvent.class, this::handlePlatformReached);
    }

    @Override
    protected void start() {
        end = world.course().last();
        match.startRacing();
    }

    private void handlePlatformReached(PlatformReachedEvent event) {
        var platform = event.platform();
        if (platform.type() == Platform.Type.SAFE_ZONE && platform.equals(end)) finish();
    }
}
