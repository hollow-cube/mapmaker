package net.hollowcube.mapmaker.invite;

import net.hollowcube.ipc.map.MapData;
import net.hollowcube.mapmaker.invite.types.InviteType;
import net.hollowcube.mapmaker.session.SessionManager;
import org.jetbrains.annotations.NotNull;

final class InviteUtil {

    static @NotNull String messageKey(
        @NotNull SessionManager sessionManager, @NotNull MapData map, @NotNull InviteType type,
        @NotNull String senderId, @NotNull String recipientId, @NotNull String suffix
    ) {
        var isInvite = type == InviteType.INVITE;
        var playBuild = isPlaying(sessionManager, map, isInvite ? senderId : recipientId) ? "play" : "build";
        return "map." + playBuild + "." + (isInvite ? "invite" : "request") + "." + suffix;
    }

    static boolean isPlaying(@NotNull SessionManager sessionManager, @NotNull MapData map, @NotNull String hostId) {
        if (map.isPublished()) return true;
        var presence = sessionManager.getPresence(hostId);
        return presence != null && presence.state().equals("playing") && map.id().toString().equals(presence.mapId());
    }

}
