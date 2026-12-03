package net.hollowcube.ipc.chat;

import net.hollowcube.ipc.util.Payload;
import net.hollowcube.ipc.util.Publishable;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/// A message that passed every check, as every server receives it.
///
/// @param mapId  where the sender was, on [ChatChannel#LOCAL]. A recipient compares it with its own
///               world, which is exact on both ends — unlike the session presence both sides used
///               to look the sender up in. Null from a server old enough to only send its map
///               alongside `[map]`, which is why a `LOCAL` message without one is still forwarded.
/// @param seed   seeds the randomness in rendering, so a message that picks a random emoji picks the
///               same one everywhere
/// @param senderEmojis the ids of the emoji cosmetics the sender owns. Null from an api-server too old
///               to send them, which reads as owning none.
@Payload(ChatMessage.SUBJECT)
public record ChatMessage(
    String senderId,
    ChatChannel channel,
    @Nullable String targetId,
    @Nullable String mapId,
    List<MessagePart> parts,
    long seed,
    boolean senderHasHypercube,
    @Nullable List<String> senderEmojis
) implements Publishable {
    public static final String SUBJECT = "chat.message";
    @Override
    public String subject() {
        return SUBJECT;
    }
}
