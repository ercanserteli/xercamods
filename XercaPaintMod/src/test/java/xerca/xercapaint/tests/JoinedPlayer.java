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
import net.minecraftforge.network.NetworkDirection;
import org.jetbrains.annotations.Nullable;
import xerca.xercapaint.common.XercaPaint;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/**
 * A joined player whose packets pile up in an in-memory channel instead of going out over the network
 */
record JoinedPlayer(ServerPlayer player, EmbeddedChannel channel) {
    private static final ResourceLocation MOD_CHANNEL = new ResourceLocation(XercaPaint.MODID, "main_channel");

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
     * The index the mod's channel writes before the message, which tells its type
     */
    static int messageIndex(Object message) {
        ClientboundCustomPayloadPacket packet = (ClientboundCustomPayloadPacket) XercaPaint.NETWORK_HANDLER.toVanillaPacket(message, NetworkDirection.PLAY_TO_CLIENT);
        return packet.getData().readUnsignedByte();
    }

    /**
     * The decoded message of a mod channel packet with the given message index, or null for any other packet
     */
    static <T> @Nullable T payload(Packet<?> packet, int messageIndex, Function<FriendlyByteBuf, T> decoder) {
        if (packet instanceof ClientboundCustomPayloadPacket custom && custom.getIdentifier().equals(MOD_CHANNEL)) {
            FriendlyByteBuf data = custom.getData();
            if (data.readUnsignedByte() == messageIndex) {
                return decoder.apply(data);
            }
        }
        return null;
    }
}
