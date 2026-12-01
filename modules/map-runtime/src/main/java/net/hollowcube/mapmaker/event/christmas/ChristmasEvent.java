package net.hollowcube.mapmaker.event.christmas;

import net.hollowcube.command.CommandManager;
import net.hollowcube.command.dsl.SimpleCommand;
import net.hollowcube.mapmaker.config.EventsConfig;
import net.hollowcube.mapmaker.map.entity.object.ObjectEntityHandlerRegistry;
import net.hollowcube.mapmaker.map.runtime.AbstractMapServer;
import net.hollowcube.mapmaker.map.runtime.ServerBridge;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;

public final class ChristmasEvent {
    private record Loaded(int year, @Nullable ChristmasConfig config) {}

    private static volatile String key = "";
    private static volatile Duration clockOffset = Duration.ZERO;
    private static volatile @Nullable Loaded loaded;
    private static volatile @Nullable ServerBridge bridge;

    public static void init(AbstractMapServer server, CommandManager commandManager) {
        var config = server.config().get(EventsConfig.class);
        key = config.key();
        clockOffset = config.now().isEmpty()
            ? Duration.ZERO
            : Duration.between(Instant.now(), Instant.parse(config.now()));
        loaded = null;
        bridge = server.bridge();
        commandManager.register(
            SimpleCommand.of("advent")
                .description("Open the advent calendar GUI")
                .callback(AdventCalendarPanel::open)
                .build()
        );
    }

    public static void registerMarkers(ObjectEntityHandlerRegistry registry) {
        registry.registerForStaffMarkers(PresentMarkerHandler.ID, PresentMarkerHandler::new);
    }

    /// The running event's config, or null when there is no event right now (or none is configured).
    public static @Nullable ChristmasConfig current() {
        var now = now();
        if (!ChristmasTime.isActive(now)) return null;
        return configFor(ChristmasTime.eventYear(now));
    }

    public static boolean isHubDecorated() {
        var now = now();
        return ChristmasTime.isHubDecorated(now) && configFor(ChristmasTime.eventYear(now)) != null;
    }

    public static boolean isHubNight() {
        return ChristmasTime.isHubNight(now());
    }

    public static int day() {
        return ChristmasTime.day(now());
    }

    public static long secondsUntilDay(int day) {
        return ChristmasTime.secondsUntilDay(now(), day);
    }

    private static Instant now() {
        return Instant.now().plus(clockOffset);
    }

    static @Nullable ServerBridge bridge() {
        return bridge;
    }

    private static @Nullable ChristmasConfig configFor(int year) {
        var cached = loaded;
        if (cached == null || cached.year != year) {
            cached = new Loaded(year, ChristmasConfig.load(year, key));
            loaded = cached;
        }
        return cached.config;
    }

    private ChristmasEvent() {}
}
