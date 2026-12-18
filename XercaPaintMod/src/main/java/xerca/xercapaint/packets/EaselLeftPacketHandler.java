package xerca.xercapaint.packets;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import xerca.xercapaint.Mod;
import xerca.xercapaint.entity.CanvasHolder;
import xerca.xercapaint.entity.PaintLock;

public class EaselLeftPacketHandler implements ServerPlayNetworking.PlayPayloadHandler<EaselLeftPacket> {
    public static void processMessage(EaselLeftPacket msg, ServerPlayer pl) {
        if (msg.holderId() > -1) {
            Entity entity = pl.level().getEntity(msg.holderId());
            if (entity == null) {
                Mod.LOGGER.error("EaselLeftPacket: Canvas holder entity not found! holderId: {}", msg.holderId());
                return;
            }
            if (!(entity instanceof CanvasHolder holder)) {
                Mod.LOGGER.error("EaselLeftPacket: Entity found is not a canvas holder! holderId: {}", msg.holderId());
                return;
            }
            PaintLock lock = holder.getPaintLock();
            if (lock.getPainter() != null && !lock.isHeldBy(pl)) {
                Mod.LOGGER.warn("EaselLeftPacket: Only the painter can leave the canvas holder. holderId: {} player: {}", msg.holderId(), pl.getName().getString());
                return;
            }
            lock.release();
        }
    }

    @Override
    public void receive(EaselLeftPacket packet, ServerPlayNetworking.Context context) {
        context.server().execute(() -> processMessage(packet, context.player()));
    }
}
