package net.hollowcube.mapmaker.chat.components;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import net.hollowcube.common.lang.LanguageProviderV2;
import net.hollowcube.common.util.FontUtil;
import net.hollowcube.common.util.ProtocolVersions;
import net.hollowcube.ipc.chat.ChatMessage;
import net.hollowcube.ipc.chat.MessagePart;
import net.hollowcube.ipc.map.MapData;
import net.hollowcube.mapmaker.PlayerSettings;
import net.hollowcube.mapmaker.api.ApiClient;
import net.hollowcube.mapmaker.map.MapPresentation;
import net.hollowcube.mapmaker.misc.Emoji;
import net.hollowcube.mapmaker.to_be_refactored.BadSprite;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.minestom.server.entity.Player;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static net.hollowcube.mapmaker.player.LocalPlayer.localPlayer;

public class MessageComponents {

    private static final TextColor PING_COLOR = TextColor.color(0xffe59e);
    private static final TextColor MAP_COLOR = TextColor.color(0x15ADD3);

    private static final Component HYPERCUBE_ONLY_EMOJI = Component.translatable("chat.emoji.no_hypercube");
    private static final Component LOCKED_EMOJI = Component.translatable("chat.emoji.locked");

    private final Cache<String, MapData> mapDataCache = Caffeine.newBuilder()
            .maximumSize(25)
            .expireAfterWrite(15, TimeUnit.MINUTES)
            .build();

    private final Cache<String, Component> usernameCache = Caffeine.newBuilder()
            .maximumSize(100)
            .expireAfterWrite(1, TimeUnit.HOURS)
            .build();

    private final @NotNull ApiClient api;

    public MessageComponents(@NotNull ApiClient api) {
        this.api = api;
    }

    // region Component Parts

    @Blocking
    private void map(@NotNull MessageComponent.Builder builder, @NotNull String mapId, @NotNull Player player) {
        var map = mapDataCache.get(mapId, api.maps::get);
        var author = usernameCache.get(map.owner().toString(), id -> api.players.displayName(UUID.fromString(id)).render());
        var progress = api.mapService.progress(player.getUuid(), List.of(map.id()));

        var playerProtocolVersion = ProtocolVersions.getProtocolVersion(player);
        var components = MapPresentation.createHoverComponents(
            map, author, progress.isEmpty() ? null : progress.getFirst(), playerProtocolVersion);

        var lore = components.getValue();
        if (playerProtocolVersion >= map.protocolVersion()) {
            lore.addAll(LanguageProviderV2.translateMulti("gui.play_maps.map_display_headless.footer", List.of()));
        }

        var result = Component.text().append(components.getKey());
        for (var line : lore) {
            result = result.appendNewline().append(LanguageProviderV2.translate(line));
        }

        builder.append(
                Component.text(map.name(), MAP_COLOR)
                        .hoverEvent(HoverEvent.showText(result.build()))
                        .clickEvent(ClickEvent.runCommand("/play " + map.publishedId()))
        );
    }

    private void emoji(@NotNull MessageComponent.Builder builder, @NotNull ChatMessage message, @NotNull String name, @NotNull Random random) {
        var hasHypercube = message.senderHasHypercube();
        var emoji = Emoji.findByName(name);
        if (emoji == null) {
            builder.append(Component.text(":%s:".formatted(name)));
        } else if (emoji.unlock() != null && (message.senderEmojis() == null
                || !message.senderEmojis().contains(emoji.unlock().id()))) {
            builder.appendError("emoji_locked", LOCKED_EMOJI);
            builder.append(Component.text(":%s:".formatted(name)));
        } else if (!emoji.isPublic() && !hasHypercube && !emoji.isRandom()) {
            builder.appendError("hypercube_only", HYPERCUBE_ONLY_EMOJI);
            builder.append(Component.text(":%s:".formatted(name)));
        } else {
            // Random emojis can be used by anyone but only hypercube members can actually get the random emoji,
            // non-hypercube members will get a fixed emoji.
            builder.append(emoji.get(hasHypercube ? random : null));
        }
    }

    private void link(@NotNull MessageComponent.Builder builder, @NotNull String url) {
        url = "https://%s".formatted(url.replaceFirst("^https?://", ""));

        try {
            var uri = new URI(url);

            builder.append(
                Component.text(url, NamedTextColor.BLUE)
                    .append(Component.text(FontUtil.computeOffset(2)))
                    .append(Component.text(BadSprite.require("icon/chat/external_link").fontChar(), NamedTextColor.BLUE))
                    .hoverEvent(HoverEvent.showText(Component.text("Click to open link")))
                    .clickEvent(ClickEvent.openUrl(uri.toString()))
            );
        } catch (URISyntaxException e) {
            builder.append(Component.text(url));
        }
    }

    // endregion

    public @NotNull MessageComponent createGlobalMessage(@NotNull Player player, @NotNull ChatMessage message) {
        Random random = new Random(message.seed());
        var shouldUwuify = localPlayer(player).getSetting(PlayerSettings.CHAT_LANGUAGE) == ChatLanguage.UWU;

        var builder = MessageComponent.builder();

        for (var part : message.parts()) {
            switch (part) {
                case MessagePart.Raw raw -> {
                    Component component = Component.text(shouldUwuify ? uwuify(raw.text(), random) : raw.text());

                    var namePattern = Pattern.compile(String.format("(?:^|\\s)(%s)", player.getUsername()), Pattern.CASE_INSENSITIVE);
                    if (namePattern.matcher(raw.text()).find()) {
                        builder.ping(!player.getUuid().toString().equals(message.senderId()));

                        if (!shouldUwuify) {
                            component = component.replaceText(
                                TextReplacementConfig.builder()
                                    .match(namePattern)
                                    .replacement((match, _) -> Component.text(match.group(), PING_COLOR)).build()
                            );
                        }
                    }

                    builder.append(component);
                }
                case MessagePart.Emoji emoji -> this.emoji(builder, message, emoji.name(), random);
                case MessagePart.Map map -> this.map(builder, map.mapId(), player);
                case MessagePart.Url url -> this.link(builder, url.text());
                // A part written by an api newer than this build. Rendering nothing is the only
                // honest thing to do with it.
                case MessagePart.Unknown _ -> {
                }
            }
        }

        return builder.build();
    }

    public @NotNull MessageComponent createDirectMessage(@NotNull Player player, @NotNull ChatMessage message) {
        Random random = new Random(message.seed());
        var shouldUwuify = localPlayer(player).getSetting(PlayerSettings.CHAT_LANGUAGE) == ChatLanguage.UWU;

        var builder = MessageComponent.builder();

        for (var part : message.parts()) {
            switch (part) {
                case MessagePart.Raw raw -> builder.append(Component.text(shouldUwuify ? uwuify(raw.text(), random) : raw.text()));
                case MessagePart.Emoji emoji -> this.emoji(builder, message, emoji.name(), random);
                case MessagePart.Map map -> this.map(builder, map.mapId(), player);
                case MessagePart.Url url -> this.link(builder, url.text());
                case MessagePart.Unknown _ -> {
                }
            }
        }

        return builder.build();
    }

    private static String uwuify(String input, Random random) {
        var parts = input.split(" ");
        var output = new ArrayList<String>();
        var index = 0;
        for (var part : parts) {
            if (part.startsWith("@")) {
                output.add(part);
            } else {
                var uwuified = part;
                if (random.nextInt(5) == 0 && part.length() >= 3) {
                    var character = uwuified.charAt(0);
                    var stutterCount = random.nextInt(1) + 1;
                    for (var i = 0; i < stutterCount; i++) {
                        uwuified = "%s-%s".formatted(character, uwuified);
                    }
                }

                uwuified = uwuified.replaceAll("[rl]", "w");
                uwuified = uwuified.replaceAll("[RL]", "W");
                uwuified = uwuified.replaceAll("n([aeiou])", "ny$1");
                uwuified = uwuified.replaceAll("N([aeiouAEIOU])", "Ny$1");
                uwuified = uwuified.replaceAll("(?i)ove", "uv");

                if (uwuified.endsWith("!") || uwuified.endsWith("?") || uwuified.endsWith(".")) {
                    if (random.nextInt(4) == 0) {
                        var extraPunctuationCount = random.nextInt(3) + 1;
                        var extraPunctuation = new StringBuilder();
                        for (var i = 0; i < extraPunctuationCount; i++) {
                            extraPunctuation.append(random.nextBoolean() ? "!" : "?");
                        }
                        uwuified += extraPunctuation;
                    }
                }

                output.add(uwuified);
            }

            if (index < parts.length - 1 && parts.length > 5 && random.nextInt(10) == 0) {
                if (random.nextInt(10) == 0) {
                    output.add("owo");
                } else if (random.nextInt(10) == 0) {
                    output.add("uwu");
                } else if (random.nextInt(10) == 0) {
                    output.add("rawr");
                } else if (random.nextInt(10) == 0) {
                    output.add("nya~");
                }
            }
            index++;
        }

        return String.join(" ", output);
    }
}
