package net.hollowcube.mapmaker.event.christmas;

import it.unimi.dsi.fastutil.ints.IntSet;
import net.hollowcube.common.lang.LanguageProviderV2;
import net.hollowcube.ipc.map.MapData;
import net.hollowcube.mapmaker.map.MapWorld;
import net.hollowcube.mapmaker.map.runtime.ServerBridge;
import net.hollowcube.mapmaker.panels.Button;
import net.hollowcube.mapmaker.panels.Panel;
import net.hollowcube.mapmaker.to_be_refactored.BadSprite;
import net.hollowcube.mapmaker.util.NumberUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.minestom.server.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static net.hollowcube.mapmaker.gui.common.ExtraPanels.backOrClose;
import static net.hollowcube.mapmaker.gui.common.ExtraPanels.info;
import static net.hollowcube.mapmaker.player.LocalPlayer.localPlayer;

public final class AdventCalendarPanel extends Panel {
    private static final int DAYS = 25;
    private static final Component COLLECTED = Component.text(" ")
        .append(
            Component.text(BadSprite.require("icon/map_tooltip/completed").fontChar())
                .color(NamedTextColor.WHITE)
                .shadowColor(ShadowColor.none())
        );

    private final ChristmasConfig config;
    private final IntSet found;
    private final int today;
    private final @Nullable String currentMapId;

    private AdventCalendarPanel(Player player, ChristmasConfig config) {
        super(9, 6);
        this.config = config;
        this.found = localPlayer(player).getSetting(ChristmasProgress.SETTING).found(config.id());
        this.today = ChristmasEvent.day();
        var world = MapWorld.forPlayer(player);
        this.currentMapId = world != null ? world.map().id().toString() : null;

        background("event/advent", -15, -34);

        add(0, 0, backOrClose());
        add(1, 0, info("advent"));

        int x = 3;
        int y = 2;
        for (int day = 1; day <= DAYS; day++) {
            add(x, y, create(day));
            x++;
            if (x > 7) {
                x = 1;
                y++;
            }
        }
    }

    public static void open(Player player) {
        var config = ChristmasEvent.current();
        if (config == null) {
            player.sendMessage(Component.translatable("advent.not_available"));
            return;
        }
        Panel.open(player, new AdventCalendarPanel(player, config));
    }

    private Button create(int day) {
        var entry = config.day(day);
        var rewards = config.rewardsFor(day);
        var reward = rewards.isEmpty() ? null : rewards.getFirst();
        var isAvailable = today >= day;
        var claimed = found.contains(day);

        var button = new Button(null, 1, 1);
        if (reward != null && isAvailable) {
            button.sprite(claimed ? "event/advent_claimed" : "event/advent_available");
            button.from(reward.iconItem());
        } else if (reward != null) {
            button.sprite("event/advent_locked");
        } else if (claimed) {
            button.sprite("event/advent_cross");
        }

        var title = LanguageProviderV2.translate(
            Component.translatable("gui.advent.day.name", Component.text(day))
        );
        if (claimed) title = title.append(COLLECTED);

        if (!isAvailable || entry == null) {
            var lore = isAvailable
                ? List.<Component>of()
                : LanguageProviderV2.translateMulti(
                    "gui.advent.day.locked",
                    List.of(formatTime(ChristmasEvent.secondsUntilDay(day)))
                );
            return button.text(title, lore);
        }

        var hint = entry.hint().lines().map(MiniMessage.miniMessage()::deserialize).toList();
        var lore = new ArrayList<>(
            LanguageProviderV2.translateMulti(
                "gui.advent.day.hint.lore",
                List.of(hint.isEmpty() ? Component.empty() : hint.getFirst())
            )
        );
        if (hint.size() > 1) lore.addAll(hint.subList(1, hint.size()));

        lore.add(Component.empty());
        if (today > day || claimed) {
            lore.addAll(
                LanguageProviderV2.translateMulti(
                    "gui.advent.day.map.lore",
                    List.of(Component.text(entry.mapName()))
                )
            );
            if (!entry.mapId().equals(currentMapId)) {
                var isHub = MapData.SPAWN_MAP_ID.equals(entry.mapId());
                var postfix = new ArrayList<Component>();
                postfix.add(Component.empty());
                postfix.addAll(
                    LanguageProviderV2.translateMulti(
                        isHub ? "gui.advent.day.map.return_to_hub" : "gui.advent.day.map.join",
                        List.of()
                    )
                );
                button.lorePostfix(postfix);
                button.onLeftClickAsync(() -> join(entry));
            }
        } else {
            lore.addAll(
                LanguageProviderV2.translateMulti(
                    "gui.advent.day.map.hidden",
                    List.of(formatTime(ChristmasEvent.secondsUntilDay(day + 1)))
                )
            );
        }

        if (!rewards.isEmpty()) {
            lore.add(Component.empty());
            lore.add(
                LanguageProviderV2.translate(
                    Component.translatable(
                        rewards.size() == 1
                            ? "gui.advent.day.rewards.header"
                            : "gui.advent.day.rewards.header.plural"
                    )
                )
            );
            for (var each : rewards) {
                lore.add(
                    LanguageProviderV2.translate(
                        Component.translatable("gui.advent.day.rewards.entry", each.displayName())
                    )
                );
            }
            if (day > 1) {
                lore.add(Component.empty());
                lore.add(
                    LanguageProviderV2.translate(
                        Component.translatable(
                            "gui.advent.day.rewards.requires",
                            Component.text(day)
                        )
                    )
                );
            }
        }

        return button.text(title, lore);
    }

    private void join(ChristmasConfig.Day entry) {
        var bridge = ChristmasEvent.bridge();
        var player = host.player();
        player.closeInventory();
        if (bridge == null) return;

        if (MapData.SPAWN_MAP_ID.equals(entry.mapId())) {
            bridge.joinHub(player);
        } else {
            bridge.joinMap(
                player,
                entry.mapId(),
                ServerBridge.JoinMapState.PLAYING,
                "advent_calendar"
            );
        }
    }

    private static Component formatTime(long seconds) {
        return Component.text(
            NumberUtil.formatDuration(Instant.ofEpochSecond(seconds), Instant.EPOCH).strip()
        );
    }
}
