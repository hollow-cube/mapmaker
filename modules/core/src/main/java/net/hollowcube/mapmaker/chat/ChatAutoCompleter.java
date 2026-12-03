package net.hollowcube.mapmaker.chat;

import net.hollowcube.common.util.FutureUtil;
import net.hollowcube.mapmaker.ExceptionReporter;
import net.hollowcube.mapmaker.misc.Emoji;
import net.hollowcube.mapmaker.player.AccountService;
import net.minestom.server.entity.Player;
import net.minestom.server.network.packet.server.play.CustomChatCompletionPacket;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class ChatAutoCompleter {

    private static final List<String> CONSTANT_COMPLETIONS = List.of(
            "[map]"
    );

    public static void sendSuggestions(@NotNull Player player, @NotNull AccountService accounts) {
        List<String> completions = new ArrayList<>(CONSTANT_COMPLETIONS);

        // TODO in the future may be can make it so that it only sends the emojis that the player has access to.
        for (Emoji value : Emoji.values()) {
            if (value.unlock() == null) completions.add(":" + value.name() + ":");
        }

        player.sendPacket(new CustomChatCompletionPacket(CustomChatCompletionPacket.Action.ADD, completions));

        FutureUtil.submitVirtual(() -> {
            try {
                addUnlocked(player, accounts.getUnlockedCosmetics(player.getUuid().toString()));
            } catch (Exception e) {
                ExceptionReporter.reportException(e, player);
            }
        });
    }

    /// Adds the unlockable emojis among `cosmeticPaths` to the player's chat suggestions.
    public static void addUnlocked(@NotNull Player player, @NotNull Collection<String> cosmeticPaths) {
        List<String> completions = new ArrayList<>();
        for (Emoji value : Emoji.values()) {
            if (value.unlock() != null && cosmeticPaths.contains(value.unlock().path()))
                completions.add(":" + value.name() + ":");
        }
        if (!completions.isEmpty())
            player.sendPacket(new CustomChatCompletionPacket(CustomChatCompletionPacket.Action.ADD, completions));
    }
}
