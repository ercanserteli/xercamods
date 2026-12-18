package xerca.xercapaint.tests;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import xerca.xercapaint.packets.CloseGuiPacket;
import xerca.xercapaint.packets.ExportPaintingPacket;
import xerca.xercapaint.packets.ImportPaintingPacket;
import xerca.xercapaint.packets.OpenGuiPacket;
import xerca.xercapaint.packets.PictureSendPacket;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A joined player whose packets pile up in an in-memory channel instead of going out over the network
 */
record JoinedPlayer(ServerPlayer player, EmbeddedChannel channel) {
    static JoinedPlayer join(GameTestHelper helper, String name, Vec3 pos) {
        ServerLevel level = helper.getLevel();
        GameProfile profile = new GameProfile(UUID.randomUUID(), name);
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
        ServerPlayer player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        // Opens the mod's clientbound channels, which a modded client agrees on before it joins
        NetworkRegistry.onMinecraftRegister(connection, Set.of(CloseGuiPacket.PACKET_ID.id(), OpenGuiPacket.PACKET_ID.id(),
                PictureSendPacket.PACKET_ID.id(), ExportPaintingPacket.PACKET_ID.id(), ImportPaintingPacket.PACKET_ID.id()));
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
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
}
