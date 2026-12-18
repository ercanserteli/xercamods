package xerca.xercapaint.common.packets;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.NetworkEvent;
import xerca.xercapaint.common.XercaPaint;
import xerca.xercapaint.common.entity.EntityCanvas;
import xerca.xercapaint.common.item.ItemPalette;

import java.util.function.Supplier;

public class CanvasRotationLockPacketHandler {
    public static void handle(final CanvasRotationLockPacket message, Supplier<NetworkEvent.Context> ctx) {
        if (!message.isMessageValid()) {
            XercaPaint.LOGGER.error("Packet was invalid");
            return;
        }
        ServerPlayer sendingPlayer = ctx.get().getSender();
        if (sendingPlayer == null) {
            XercaPaint.LOGGER.error("Sending player was null when CanvasRotationLockPacket was received");
            return;
        }

        ctx.get().enqueueWork(() -> processMessage(message, sendingPlayer));
        ctx.get().setPacketHandled(true);
    }

    public static void processMessage(CanvasRotationLockPacket msg, ServerPlayer pl) {
        Entity entity = pl.level().getEntity(msg.getCanvasEntityId());
        if (!(entity instanceof EntityCanvas canvas) || !canvas.getCanvasType().isSquare()) {
            XercaPaint.LOGGER.warn("CanvasRotationLockPacket: Entity is not a square canvas. canvasEntityId: {}", msg.getCanvasEntityId());
            return;
        }
        // Only a player who could open the canvas's screens with a palette may change its lock, which spectators cannot
        boolean holdsPalette = pl.getMainHandItem().getItem() instanceof ItemPalette || pl.getOffhandItem().getItem() instanceof ItemPalette;
        if (!holdsPalette || pl.isSpectator() || pl.distanceToSqr(canvas) > 64.0D) {
            XercaPaint.LOGGER.warn("CanvasRotationLockPacket: Spectator, player without a palette or too far from canvas. canvasEntityId: {} player: {}", msg.getCanvasEntityId(), pl.getName().getString());
            return;
        }
        // An unsigned canvas is only locked from its editor, which needs the canvas's paint lock
        if (!canvas.isSigned() && !canvas.getPaintLock().isHeldBy(pl)) {
            XercaPaint.LOGGER.warn("CanvasRotationLockPacket: Player does not hold the paint lock of the unsigned canvas. canvasEntityId: {} player: {}", msg.getCanvasEntityId(), pl.getName().getString());
            return;
        }
        canvas.setRotationLocked(msg.isLocked());
    }
}
