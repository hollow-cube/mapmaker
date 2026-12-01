package net.hollowcube.mapmaker.event.christmas;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

public final class ChristmasTime {
    private static final ZoneOffset DAY_ZONE = ZoneOffset.ofHours(-17);
    private static final ZoneOffset END_ZONE = ZoneOffset.ofHours(-5);
    private static final Duration HUB_LEAD = Duration.ofDays(10);

    public static int eventYear(Instant now) {
        var date = LocalDate.ofInstant(now, DAY_ZONE);
        return date.getMonthValue() >= 7 ? date.getYear() : date.getYear() - 1;
    }

    public static boolean isActive(Instant now) {
        var year = eventYear(now);
        return !now.isBefore(dayStart(year, 1)) && now.isBefore(end(year));
    }

    public static boolean isHubDecorated(Instant now) {
        var year = eventYear(now);
        return !now.isBefore(dayStart(year, 1).minus(HUB_LEAD)) && now.isBefore(end(year));
    }

    public static boolean isHubNight(Instant now) {
        var year = eventYear(now);
        return !now.isBefore(dayStart(year, 0)) && now.isBefore(end(year));
    }

    public static int day(Instant now) {
        if (!isActive(now)) return 0;
        var date = LocalDate.ofInstant(now, DAY_ZONE);
        return date.getMonthValue() == 12 ? date.getDayOfMonth() : 31 + date.getDayOfMonth();
    }

    public static long secondsUntilDay(Instant now, int day) {
        return dayStart(eventYear(now), day).getEpochSecond() - now.getEpochSecond();
    }

    private static Instant end(int year) {
        return LocalDate.of(year + 1, 1, 11).atStartOfDay(END_ZONE).toInstant();
    }

    private static Instant dayStart(int year, int day) {
        return LocalDate.of(year, 12, 1).plusDays(day - 1).atStartOfDay(DAY_ZONE).toInstant();
    }

    private ChristmasTime() {}
}
