package xerca.xercapaint.packets;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import xerca.xercapaint.Mod;
import xerca.xercapaint.entity.EntityCanvas;
import xerca.xercapaint.item.ItemPalette;

public final class CanvasRotationLockPacketHandler {
    private CanvasRotationLockPacketHandler() {
    }

    public static void processMessage(CanvasRotationLockPacket msg, ServerPlayer pl) {
        Entity entity = pl.level().getEntity(msg.canvasEntityId());
        if (!(entity instanceof EntityCanvas canvas) || !canvas.getCanvasType().isSquare()) {
            Mod.LOGGER.warn("CanvasRotationLockPacket: Entity is not a square canvas. canvasEntityId: {}", msg.canvasEntityId());
            return;
        }
        // Only a player who could open the canvas's screens with a palette may change its lock, which spectators cannot
        boolean holdsPalette = pl.getMainHandItem().getItem() instanceof ItemPalette || pl.getOffhandItem().getItem() instanceof ItemPalette;
        if (!holdsPalette || pl.isSpectator() || pl.distanceToSqr(canvas) > 64.0D) {
            Mod.LOGGER.warn("CanvasRotationLockPacket: Spectator, player without a palette or too far from canvas. canvasEntityId: {} player: {}", msg.canvasEntityId(), pl.getName().getString());
            return;
        }
        // An unsigned canvas is only locked from its editor, which needs the canvas's paint lock
        if (!canvas.isSigned() && !canvas.getPaintLock().isHeldBy(pl)) {
            Mod.LOGGER.warn("CanvasRotationLockPacket: Player does not hold the paint lock of the unsigned canvas. canvasEntityId: {} player: {}", msg.canvasEntityId(), pl.getName().getString());
            return;
        }
        canvas.setRotationLocked(msg.locked());
    }

    public static void handle(CanvasRotationLockPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> processMessage(packet, (ServerPlayer) context.player()));
    }
}
