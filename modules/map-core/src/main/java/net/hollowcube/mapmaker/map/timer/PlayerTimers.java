package net.hollowcube.mapmaker.map.timer;

import net.hollowcube.common.util.dfu.ExtraCodecs;
import net.hollowcube.mapmaker.map.block.vanilla.BrittleIceBlock;
import net.hollowcube.mapmaker.map.block.vanilla.DripleafBlock;
import net.kyori.adventure.key.Key;
import net.minestom.server.codec.Codec;
import net.minestom.server.codec.Result;
import net.minestom.server.codec.StructCodec;
import net.minestom.server.codec.Transcoder;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.registry.DynamicRegistry;
import net.minestom.server.tag.Tag;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.function.Predicate;

/// Timed tasks associated with a run. Time only ticks while actively playing and resets along with checkpoints.
///
/// Exists to solve the dripleaf reset problem where you could exit playing (eg spec, disconnect) to reset a dripleaf.
@NotNullByDefault
@SuppressWarnings("UnstableApiUsage")
public final class PlayerTimers {
    private static final DynamicRegistry<StructCodec<? extends PlayerTimer>> REGISTRY =
        DynamicRegistry.create(Key.key("mapmaker", "player_timer"));
    private static final StructCodec<PlayerTimer> TIMER_CODEC = ExtraCodecs.ExtRegistryCodec(
        REGISTRY,
        PlayerTimer::codec,
        "type"
    );

    static {
        REGISTRY.register("mapmaker:dripleaf_tilt", DripleafBlock.TiltTimer.CODEC);
        REGISTRY.register("mapmaker:brittle_ice_cooldown", BrittleIceBlock.Cooldown.CODEC);
    }

    public static void init() {
        // this exists just for the class load since minestom freezes registries
    }

    private static final Tag<PlayerTimers> TAG = Tag.Transient("mapmaker:player_timers");

    public static @Nullable PlayerTimers forPlayerOptional(Player player) {
        var existing = player.getTag(TAG);
        if (existing == null) return null;

        var instance = player.getInstance();
        if (instance == null || existing.instance.equals(instance)) return existing;

        existing.clear();
        player.removeTag(TAG);
        return null;
    }

    public static PlayerTimers forPlayer(Player player) {
        var existing = forPlayerOptional(player);
        if (existing != null) return existing;

        var timers = new PlayerTimers(player);
        player.setTag(TAG, timers);
        return timers;
    }

    public static void clear(Player player, boolean delete) {
        var timers = forPlayerOptional(player);
        if (timers == null) return;
        timers.clear();
        if (delete) player.removeTag(TAG);
    }

    private final Player player;
    private final Instance instance;

    private final Map<Object, Running> running = new LinkedHashMap<>();
    private long now = 0;

    private PlayerTimers(Player player) {
        this.player = player;
        this.instance = player.getInstance();
    }

    /// Starts `timer` after `delay` ticks (0 runs immediately).
    ///
    /// @param replace whether to replace a running timer with the same key, otherwise this one is dropped
    public void start(PlayerTimer timer, int delay, boolean replace) {
        if (!replace && running.containsKey(timer.key())) return;
        running.remove(timer.key());

        if (delay > 0) {
            running.put(timer.key(), new Running(timer, now + delay));
        } else {
            runAndReschedule(timer);
        }
    }

    public @Nullable PlayerTimer get(Object key) {
        var entry = running.get(key);
        return entry == null ? null : entry.timer;
    }

    public Snapshot snapshot() {
        var entries = new ArrayList<Snapshot.Entry>(running.size());
        for (var entry : running.values())
            entries.add(new Snapshot.Entry(entry.timer, (int) (entry.dueTick - now)));
        return new Snapshot(entries);
    }

    public void load(Snapshot snapshot) {
        clear();
        for (var entry : snapshot.entries()) {
            running.put(
                entry.timer().key(),
                new Running(entry.timer(), now + Math.max(1, entry.remainingTicks()))
            );
        }
    }

    public void clear() {
        running.clear();
    }

    /// Advances the clock by one tick, running every timer that is now due in the order they became due.
    public void tick() {
        now++;
        var due = new ArrayList<Running>();
        for (var entry : running.values()) {
            if (entry.dueTick <= now) due.add(entry);
        }
        due.sort(Comparator.comparingLong(Running::dueTick));

        for (var entry : due) {
            // An earlier timer this tick may have replaced or removed this one.
            if (running.get(entry.timer.key()) != entry) continue;
            running.remove(entry.timer.key());
            runAndReschedule(entry.timer);
        }
    }

    private void runAndReschedule(PlayerTimer timer) {
        var next = timer.run(player);
        if (next == null) return;
        if (next.delay() > 0) {
            running.put(next.timer().key(), new Running(next.timer(), now + next.delay()));
        } else {
            runAndReschedule(next.timer());
        }
    }

    private record Running(PlayerTimer timer, long dueTick) {
    }

    public record Snapshot(List<Entry> entries) {
        public record Entry(PlayerTimer timer, int remainingTicks) {
            public static final StructCodec<Entry> CODEC = StructCodec.struct(
                    "timer", TIMER_CODEC, Entry::timer,
                    "remainingTicks", Codec.INT, Entry::remainingTicks,
                    Entry::new
            );
        }

        public static final Snapshot EMPTY = new Snapshot(List.of());

        public static final Codec<Snapshot> CODEC = new Codec<>() {
            @Override
            public <D> Result<Snapshot> decode(Transcoder<D> coder, D value) {
                if (!(coder.getList(value) instanceof Result.Ok<List<D>>(var items)))
                    return new Result.Error<>("expected a list of timers");

                var entries = new ArrayList<Entry>(items.size());
                for (var item : items) {
                    // this impl exists specifically to ignore entries that fail to decode, probably
                    // could deal with this issue somewhere more generic.
                    if (Entry.CODEC.decode(coder, item) instanceof Result.Ok<Entry>(var entry))
                        entries.add(entry);
                }
                return new Result.Ok<>(new Snapshot(entries));
            }

            @Override
            public <D> Result<D> encode(Transcoder<D> coder, @Nullable Snapshot value) {
                if (value == null) return new Result.Error<>("null");
                var list = coder.createList(value.entries.size());
                for (var entry : value.entries) {
                    var result = Entry.CODEC.encode(coder, entry);
                    if (!(result instanceof Result.Ok<D>(var encoded))) return result;
                    list.add(encoded);
                }
                return new Result.Ok<>(list.build());
            }
        };

        public Snapshot {
            entries = List.copyOf(entries);
        }

        public boolean isEmpty() {
            return entries.isEmpty();
        }

        public Snapshot without(Predicate<PlayerTimer> filter) {
            return new Snapshot(entries.stream().filter(entry -> !filter.test(entry.timer())).toList());
        }
    }

}
