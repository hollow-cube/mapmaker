package net.hollowcube.leapfrog.race;

import net.hollowcube.common.hud.HudText;
import net.hollowcube.common.lang.LanguageProviderV2;
import net.hollowcube.common.util.FontUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;

import java.time.Duration;
import java.util.Objects;

import static net.kyori.adventure.text.Component.text;

final class RaceHud {
    private static final int TOP_Y = -60;
    private static final int BOTTOM_Y = -40;

    private static final int UNKNOWN_GLYPH_WIDTH = 6;

    /// Never fades, since that changes the alpha which the shader finds the text by.
    static Title title(Component top, Component bottom, Duration duration) {
        return Title.title(
            Component.empty(),
            Component.textOfChildren(line(top, TOP_Y), line(bottom, BOTTOM_Y)),
            Title.Times.times(Duration.ZERO, duration, Duration.ZERO)
        );
    }

    /// The offsets add up to 0, so the client centers every line on the same point.
    private static Component line(Component text, int y) {
        var resolved = Objects.requireNonNull(LanguageProviderV2.translate(text));
        int width = measure(resolved);
        int left = width / 2;
        return Component.textOfChildren(
            text(FontUtil.computeOffset(1 - left)),
            // Shifted text has no shadow of its own. One pixel of a subtitle is 2 on screen
            HudText.buildRelativeShadowMarker(resolved, y + 2, RaceHud::darken),
            text(FontUtil.computeOffset(-width - 1)),
            HudText.buildRelativeShadowMarker(resolved, y),
            text(FontUtil.computeOffset(left - width))
        );
    }

    /// Obstacle names can have characters which we don't know the width of.
    private static int measure(Component text) {
        try {
            return FontUtil.measureText(text);
        } catch (RuntimeException _) {
            return UNKNOWN_GLYPH_WIDTH
                * PlainTextComponentSerializer.plainText().serialize(text).length();
        }
    }

    private static TextColor darken(TextColor color) {
        return TextColor.color(color.red() / 4, color.green() / 4, color.blue() / 4);
    }

    static String ordinal(int value) {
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

    private RaceHud() {}
}
