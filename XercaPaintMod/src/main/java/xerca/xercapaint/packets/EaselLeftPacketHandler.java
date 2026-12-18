package xerca.xercapaint.packets;

import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import xerca.xercapaint.Mod;
import xerca.xercapaint.entity.CanvasHolder;
import xerca.xercapaint.entity.PaintLock;

public class EaselLeftPacketHandler implements ServerPlayNetworking.PlayChannelHandler {
    public static void processMessage(EaselLeftPacket msg, ServerPlayer pl) {
        if (msg.getHolderId() > -1) {
            Entity entity = pl.level().getEntity(msg.getHolderId());
            if (entity == null) {
                Mod.LOGGER.error("EaselLeftPacket: Canvas holder entity not found! holderId: {}", msg.getHolderId());
                return;
            }
            if (!(entity instanceof CanvasHolder holder)) {
                Mod.LOGGER.error("EaselLeftPacket: Entity found is not a canvas holder! holderId: {}", msg.getHolderId());
                return;
            }
            PaintLock lock = holder.getPaintLock();
            if (lock.getPainter() != null && !lock.isHeldBy(pl)) {
                Mod.LOGGER.warn("EaselLeftPacket: Only the painter can leave the canvas holder. holderId: {} player: {}", msg.getHolderId(), pl.getName().getString());
                return;
            }
            lock.release();
        }
    }

    @Override
    public void receive(MinecraftServer server, ServerPlayer player, ServerGamePacketListenerImpl handler, FriendlyByteBuf buf, PacketSender responseSender) {
        EaselLeftPacket packet = EaselLeftPacket.decode(buf);
        if (packet != null) {
            server.execute(() -> processMessage(packet, player));
        }
    }
}
