package net.hollowcube.mapmaker.command;

import net.hollowcube.command.dsl.CommandDsl;
import net.hollowcube.common.lang.LanguageProviderV2;
import net.hollowcube.common.util.FontUtil;
import net.hollowcube.common.util.FutureUtil;
import net.hollowcube.mapmaker.ExceptionReporter;
import net.hollowcube.mapmaker.misc.Emoji;
import net.hollowcube.mapmaker.player.AccountService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.minestom.server.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Set;

public class EmojisCommand extends CommandDsl {
    private static final String SPACE_1PX = FontUtil.computeOffset(1);

    private final AccountService accounts;
    private final Component emojiList;

    public EmojisCommand(@NotNull AccountService accounts) {
        super("emojis");

        this.description = "Lists all of our emojis that you can use in chat";
        this.category = CommandCategories.SOCIAL;

        this.accounts = accounts;
        this.emojiList = buildMessage();

        addSyntax((sender, ignored) -> {
            if (sender instanceof Player player) FutureUtil.submitVirtual(() -> sendWithUnlocked(player));
            else sender.sendMessage(emojiList);
        });
    }

    private void sendWithUnlocked(@NotNull Player player) {
        Set<String> unlocked;
        try {
            unlocked = accounts.getUnlockedCosmetics(player.getUuid().toString());
        } catch (Exception e) {
            ExceptionReporter.reportException(e, player);
            unlocked = Set.of();
        }

        var unlockedMsg = Component.text();
        boolean any = false;
        for (var emoji : Emoji.values()) {
            if (!emoji.showInHelp() || emoji.unlock() == null || !unlocked.contains(emoji.unlock().path()))
                continue;
            unlockedMsg.append(emoji.get(null)).append(Component.text(SPACE_1PX));
            any = true;
        }

        if (!any) {
            player.sendMessage(emojiList);
            return;
        }
        player.sendMessage(Component.text()
                .append(emojiList)
                .appendNewline().appendNewline()
                .append(LanguageProviderV2.translateMultiMerged("command.emojis.header.unlocked", List.of()))
                .appendNewline()
                .append(unlockedMsg)
                .build());
    }

    private static @NotNull Component buildMessage() {
        TextComponent.Builder publicMsg = Component.text(), hypercubeMsg = Component.text();
        publicMsg.append(LanguageProviderV2.translateMultiMerged("command.emojis.header.public", List.of())).appendNewline();
        hypercubeMsg.append(LanguageProviderV2.translateMultiMerged("command.emojis.header.hypercube", List.of())).appendNewline();

        for (var emoji : Emoji.values()) {
            if (!emoji.showInHelp() || emoji.unlock() != null) continue;
            (emoji.isPublic() ? publicMsg : hypercubeMsg)
                    .append(emoji.get(null))
                    .append(Component.text(SPACE_1PX));
        }

        return publicMsg.appendNewline().appendNewline().append(hypercubeMsg).build();
    }
}
