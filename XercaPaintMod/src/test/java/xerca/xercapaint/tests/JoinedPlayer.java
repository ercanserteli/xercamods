package xerca.xercapaint.tests;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

/**
 * A joined player whose packets pile up in an in-memory channel instead of going out over the network
 */
record JoinedPlayer(ServerPlayer player, EmbeddedChannel channel) {
    static JoinedPlayer join(GameTestHelper helper, String name, Vec3 pos) {
        ServerLevel level = helper.getLevel();
        GameProfile profile = new GameProfile(UUID.randomUUID(), name);
        ServerPlayer player = new ServerPlayer(level.getServer(), level, profile);
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player);
        player.moveTo(pos);
        return new JoinedPlayer(player, channel);
    }

    /**
     * Adds the packets sent since the last read to the list, with bundles unpacked
     */
    void readSentPackets(List<Packet<?>> sent) {
        for (Object message = channel.readOutbound(); message != null; message = channel.readOutbound()) {
            if (message instanceof ClientboundBundlePacket bundle) {
                bundle.subPackets().forEach(sent::add);
            } else if (message instanceof Packet<?> packet) {
                sent.add(packet);
            }
        }
    }

    /**
     * The mod packets sent on the channel, decoded, from those sent since the last read
     */
    <T> List<T> readSentPayloads(ResourceLocation channelName, Function<FriendlyByteBuf, T> decoder) {
        List<Packet<?>> sent = new ArrayList<>();
        readSentPackets(sent);
        return sent.stream().map(packet -> payload(packet, channelName, decoder)).filter(Objects::nonNull).toList();
    }

    /**
     * The decoded payload of a mod packet sent on the channel, or null for any other packet
     */
    static <T> @Nullable T payload(Packet<?> packet, ResourceLocation channelName, Function<FriendlyByteBuf, T> decoder) {
        if (packet instanceof ClientboundCustomPayloadPacket custom && custom.getIdentifier().equals(channelName)) {
            return decoder.apply(custom.getData());
        }
        return null;
    }
}
