package net.hollowcube.proxy.anticheat;

import com.velocitypowered.api.proxy.messages.ChannelIdentifier;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import io.netty.channel.Channel;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.util.Collection;
import java.util.List;

public class VelocityInternalsTest {
    /// Shaped like ConnectedPlayer -> MinecraftConnection -> Channel.
    public record FakePlayer(FakeConnection getConnection) {
    }

    public record FakeConnection(Channel getChannel) {
    }

    /// A velocity that renamed or dropped MinecraftConnection#getChannel.
    public record ChannellessPlayer(Channelless getConnection) {
    }

    public record Channelless() {
    }

    /// A velocity where getChannel no longer returns a netty channel.
    public record OtherChannelPlayer(OtherChannel getConnection) {
    }

    public record OtherChannel(String getChannel) {
    }

    /// Shaped like VelocityServer#isShuttingDown.
    public record FakeProxy(boolean isShuttingDown) {
    }

    /// A velocity whose internals moved reads as having no channel rather than failing the tap.
    @Test
    void testResolvesChannel() {
        var channel = new EmbeddedChannel();
        var player = new FakePlayer(new FakeConnection(channel));

        assertSame(channel, VelocityInternals.channelOf(player));
        assertSame(channel, VelocityInternals.channelOf(player)); // cached handles

        assertNull(VelocityInternals.channelOf(new Object()));
        assertNull(VelocityInternals.channelOf(new FakePlayer(null)));
        assertNull(VelocityInternals.channelOf(new ChannellessPlayer(new Channelless())));
        assertNull(VelocityInternals.channelOf(new OtherChannelPlayer(new OtherChannel("nope"))));
    }

    /// A velocity without the method is not a proxy that is shutting down: every disconnect then
    /// reads the way it did before, rather than every one of them reading as a shutdown.
    @Test
    void testShuttingDown() {
        assertTrue(VelocityInternals.isShuttingDown(new FakeProxy(true)));
        assertFalse(VelocityInternals.isShuttingDown(new FakeProxy(false)));
        assertFalse(VelocityInternals.isShuttingDown(new Object()));
    }

    public record ChannelledPlayer(FakeConnection getConnection, Collection<ChannelIdentifier> getClientsideChannels) {
    }

    @Test
    void testKnownChannelsComeFromConnectedPlayerOrNowhere() {
        var channel = new EmbeddedChannel();
        assertEquals(List.of("minecraft:brand", "noxesium-v3:client_settings"),
            VelocityInternals.knownChannelsOf(new ChannelledPlayer(new FakeConnection(channel), List.of(
                MinecraftChannelIdentifier.from("minecraft:brand"),
                MinecraftChannelIdentifier.from("noxesium-v3:client_settings")))));
        assertEquals(List.of(), VelocityInternals.knownChannelsOf(new FakePlayer(new FakeConnection(channel))), "a build without the getter");
    }
}
