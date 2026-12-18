package xerca.xercapaint.common.packets;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.NetworkEvent;
import xerca.xercapaint.common.XercaPaint;
import xerca.xercapaint.common.entity.CanvasHolder;
import xerca.xercapaint.common.entity.PaintLock;

import java.util.function.Supplier;

public class EaselLeftPacketHandler {
    public static void handle(final EaselLeftPacket message, Supplier<NetworkEvent.Context> ctx) {
        if (!message.isMessageValid()) {
            XercaPaint.LOGGER.error("Packet was invalid");
            return;
        }
        ServerPlayer sendingPlayer = ctx.get().getSender();
        if (sendingPlayer == null) {
            XercaPaint.LOGGER.error("Sending player was null when EaselLeftPacket was received");
            return;
        }

        ctx.get().enqueueWork(() -> processMessage(message, sendingPlayer));
        ctx.get().setPacketHandled(true);
    }

    public static void processMessage(EaselLeftPacket msg, ServerPlayer pl) {
        if (msg.getHolderId() > -1) {
            Entity entity = pl.level().getEntity(msg.getHolderId());
            if (entity == null) {
                XercaPaint.LOGGER.error("EaselLeftPacket: Canvas holder entity not found! holderId: {}", msg.getHolderId());
                return;
            }
            if (!(entity instanceof CanvasHolder holder)) {
                XercaPaint.LOGGER.error("EaselLeftPacket: Entity found is not a canvas holder! holderId: {}", msg.getHolderId());
                return;
            }
            PaintLock lock = holder.getPaintLock();
            if (lock.getPainter() != null && !lock.isHeldBy(pl)) {
                XercaPaint.LOGGER.warn("EaselLeftPacket: Only the painter can leave the canvas holder. holderId: {} player: {}", msg.getHolderId(), pl.getName().getString());
                return;
            }
            lock.release();
        }
    }
}
