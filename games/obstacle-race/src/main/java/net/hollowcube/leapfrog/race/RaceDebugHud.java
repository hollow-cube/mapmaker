package net.hollowcube.leapfrog.race;

import net.hollowcube.common.hud.HudAnchor;
import net.hollowcube.common.hud.HudNode;
import net.hollowcube.common.hud.PlayerHud;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.minestom.server.entity.Player;

import java.util.ArrayList;

/// TODO: Replace with a real hud
final class RaceDebugHud implements PlayerHud.Module {
    private static final int OFFSET = 5;

    private final RaceWorld world;
    private final MatchPhase match;

    RaceDebugHud(RaceWorld world, MatchPhase match) {
        this.world = world;
        this.match = match;
    }

    @Override
    public HudNode.Anchored render(Player player) {
        var lines = new ArrayList<HudNode>();
        lines.add(line("Round", match.round() + "/" + match.totalRounds(), NamedTextColor.WHITE));

        int seconds = Math.ceilDiv(match.ticksLeft(player), 20);
        if (seconds > 0) {
            var time = String.format("%d:%02d", seconds / 60, seconds % 60);
            lines.add(
                line("Time", time, seconds <= 10 ? NamedTextColor.RED : NamedTextColor.WHITE)
            );
        }

        if (match.required() > 0) {
            boolean full = match.arrived() >= match.required();
            lines.add(
                line(
                    "Safe",
                    match.arrived() + "/" + match.required(),
                    full ? NamedTextColor.RED : NamedTextColor.GREEN
                )
            );
        }
        var racingCount = String.valueOf(match.countRacing());
        if (world.getPlayerState(player) instanceof RacingState racing)
            racingCount += " (" + ordinal(match.place(racing, player)) + ")";
        lines.add(line("Racing", racingCount, NamedTextColor.WHITE));

        if (world.getPlayerState(player) instanceof RacingState racing) {
            lines.add(
                line(
                    "Platform",
                    racing.checkpoint().index() + "/" + world.course().last().index(),
                    NamedTextColor.WHITE
                )
            );
            var hearts = racing.hearts() + "/" + racing.maxHearts();
            lines.add(
                racing.fragile()
                    ? line("Hearts", hearts + " fragile", NamedTextColor.RED)
                    : line("Hearts", hearts, NamedTextColor.WHITE)
            );
            if (match.isLate(player))
                lines.add(HudNode.text(Component.text("LATE", NamedTextColor.RED)));
        }

        return HudNode.vstack(0, HudNode.Align.LEFT, lines)
            .shadow()
            .offset(OFFSET, OFFSET)
            .anchored(HudAnchor.TOP_LEFT);
    }

    private static String ordinal(int value) {
        int tens = value % 100;
        if (tens >= 11 && tens <= 13) return value + "th";

        var suffix = switch (value % 10) {
            case 1 -> "st";
            case 2 -> "nd";
            case 3 -> "rd";
            default -> "th";
        };
        return value + suffix;
    }

    private static HudNode line(String label, String value, TextColor color) {
        return HudNode.text(
            Component.text()
                .append(Component.text(label + ": ", NamedTextColor.YELLOW))
                .append(Component.text(value, color))
                .build()
        );
    }
}
