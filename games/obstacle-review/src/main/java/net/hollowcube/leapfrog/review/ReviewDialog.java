package net.hollowcube.leapfrog.review;

import net.hollowcube.common.dialogs.DialogBuilder;
import net.hollowcube.common.dialogs.DialogButtons;
import net.hollowcube.common.util.FontUtil;
import net.hollowcube.ipc.map.MapDifficulty;
import net.hollowcube.ipc.map.MapQuality;
import net.hollowcube.ipc.obstacle.ObstacleAttempt;
import net.hollowcube.ipc.obstacle.ObstacleReview.Verdict;
import net.hollowcube.leapfrog.Obstacle;
import net.hollowcube.mapmaker.to_be_refactored.BadSprite;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.minestom.server.dialog.Dialog;
import net.minestom.server.dialog.DialogActionButton;
import net.minestom.server.dialog.DialogAfterAction;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/// This dialog kinda sucks we should either do it in world or with only text in the dialog,
/// however we dont have a good system to do either at time of writing so will defer it.
final class ReviewDialog {
    static final Key KEY = Key.key("mapmaker:obstacle_review");

    private static final List<MapQuality> QUALITIES = Arrays.stream(MapQuality.values())
        .filter(quality -> quality != MapQuality.UNKNOWN)
        .toList();
    private static final List<MapDifficulty> DIFFICULTIES = Arrays.stream(MapDifficulty.values())
        .filter(difficulty -> difficulty != MapDifficulty.UNKNOWN)
        .toList();
    private static final List<Verdict> VERDICTS = List.of(
        Verdict.ACCEPT,
        Verdict.DENY,
        Verdict.SKIP
    );

    private static final int COLUMNS = 6;
    private static final int ICON_SIZE = 20;
    private static final int BUTTON_SPACING = 2;
    private static final int ROW_WIDTH = COLUMNS * (ICON_SIZE + BUTTON_SPACING) - BUTTON_SPACING;
    private static final int CLOSE_WIDTH = 150;

    private static final TextColor SELECTED = NamedTextColor.WHITE;
    private static final TextColor UNSELECTED = TextColor.color(0x505050);

    sealed interface Response {
        int obstacleId();

        record Quality(int obstacleId, MapQuality quality) implements Response {}

        record Difficulty(int obstacleId, MapDifficulty difficulty) implements Response {}

        record Submit(int obstacleId, Verdict verdict) implements Response {}
    }

    static Dialog create(
        Obstacle obstacle,
        @Nullable ObstacleAttempt attempt,
        MapQuality quality,
        MapDifficulty difficulty
    ) {
        boolean completed = attempt != null && attempt.completed();
        String summary;
        if (attempt == null) summary = "Not attempted";
        else if (completed)
            summary = "Completed in %ds".formatted(Math.round(attempt.completionTicks() / 20.0));
        else summary = "Reached %d%%".formatted((int) (attempt.progress() * 100));

        var buttons = new ArrayList<DialogActionButton>();
        for (var value : QUALITIES)
            buttons.add(icon("quality", value, value == quality, obstacle.id()));
        for (var value : DIFFICULTIES)
            buttons.add(icon("difficulty", value, value == difficulty, obstacle.id()));
        var verdicts = completed ? List.of(Verdict.ACCEPT, Verdict.DENY) : VERDICTS;
        int verdictWidth = (ROW_WIDTH + BUTTON_SPACING) / verdicts.size() - BUTTON_SPACING;
        for (var verdict : verdicts) {
            var payload = payload("verdict", verdict, obstacle.id());
            buttons.add(
                DialogButtons.button(Component.text(name(verdict)), verdictWidth, KEY, payload)
            );
        }

        return DialogBuilder.create()
            .title(Component.text("Review " + obstacle.name()))
            .closeOnEscape()
            .body(body -> body.text(Component.text(summary)))
            .buildActions(
                buttons,
                DialogButtons.close(Component.translatable("dialog.generic.close"), CLOSE_WIDTH),
                COLUMNS,
                DialogAfterAction.NONE
            );
    }

    /// Null if the payload is not one the dialog could have sent.
    static @Nullable Response parse(CompoundBinaryTag payload) {
        int obstacleId = payload.getInt("obstacle", -1);
        var value = payload.getString("value");
        return switch (payload.getString("action")) {
            case "quality" -> {
                var quality = find(value, QUALITIES);
                yield quality == null ? null : new Response.Quality(obstacleId, quality);
            }
            case "difficulty" -> {
                var difficulty = find(value, DIFFICULTIES);
                yield difficulty == null ? null : new Response.Difficulty(obstacleId, difficulty);
            }
            case "verdict" -> {
                var verdict = find(value, VERDICTS);
                yield verdict == null ? null : new Response.Submit(obstacleId, verdict);
            }
            default -> null;
        };
    }

    private static DialogActionButton icon(
        String action,
        Enum<?> value,
        boolean selected,
        int obstacleId
    ) {
        var sprite = BadSprite.SPRITE_MAP.get(
            "icon/obstacle_review/" + action + "_" + value.name().toLowerCase(Locale.ROOT)
        );
        var label = sprite == null ? value.name().substring(0, 1) : centered(sprite);
        return DialogButtons.button(
            Component.text(label, selected ? SELECTED : UNSELECTED).shadowColor(ShadowColor.none()),
            Component.text(name(value)),
            ICON_SIZE,
            KEY,
            payload(action, value, obstacleId)
        );
    }

    private static String centered(BadSprite sprite) {
        int left = (ICON_SIZE + 2 - sprite.width()) / 2;
        int advance = sprite.width() + 1;
        return sprite.fontChar() + FontUtil.computeOffset(ICON_SIZE - 2 * left - advance);
    }

    private static CompoundBinaryTag payload(String action, Enum<?> value, int obstacleId) {
        return CompoundBinaryTag.builder()
            .putString("action", action)
            .putString("value", value.name())
            .putInt("obstacle", obstacleId)
            .build();
    }

    private static String name(Enum<?> value) {
        return value.name().charAt(0) + value.name().substring(1).toLowerCase(Locale.ROOT);
    }

    private static <E extends Enum<E>> @Nullable E find(String name, List<E> values) {
        for (var value : values) {
            if (!value.name().equals(name)) continue;
            return value;
        }
        return null;
    }

}
