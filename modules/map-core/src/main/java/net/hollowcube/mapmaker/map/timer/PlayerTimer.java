package net.hollowcube.mapmaker.map.timer;

import net.minestom.server.codec.StructCodec;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.entity.Player;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A timed effect on one player, run by {@link PlayerTimers} and saved with their play state.
///
/// Timers are immutable: all progress lives in the timer value, and each run returns the timer to run next.
@NotNullByDefault
public interface PlayerTimer {

    /// Timers with equal keys are the same effect, at most one of them runs at a time.
    Object key();

    /// Must be registered in {@link PlayerTimers}.
    StructCodec<? extends PlayerTimer> codec();

    /// Runs the timer, returning what to run next or null if it is finished.
    @Nullable Next run(Player player);

    record Next(int delay, PlayerTimer timer) {
    }

    /// A timer that changes the player's ghost block at {@link #position()}, so at most one runs per block.
    interface GhostBlock extends PlayerTimer {

        BlockVec position();

        @Override
        default Object key() {
            return position();
        }

    }

}
