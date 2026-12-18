package xerca.xercapaint.common.packets;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;
import xerca.xercapaint.common.XercaPaint;
import xerca.xercapaint.common.entity.CanvasHolder;
import xerca.xercapaint.common.item.ItemCanvas;
import xerca.xercapaint.common.item.ItemPalette;

import java.util.function.Supplier;

public class CanvasMiniUpdatePacketHandler {
    private static final double MAX_EASEL_DISTANCE_SQR = 64.0D;

    public static void handle(final CanvasMiniUpdatePacket message, Supplier<NetworkEvent.Context> ctx) {
        if (!message.isMessageValid()) {
            XercaPaint.LOGGER.error("Packet was invalid");
            return;
        }
        ServerPlayer sendingPlayer = ctx.get().getSender();
        if (sendingPlayer == null) {
            XercaPaint.LOGGER.error("Sending player was null when CanvasUpdatePacket was received");
            return;
        }

        ctx.get().enqueueWork(() -> processMessage(message, sendingPlayer));
        ctx.get().setPacketHandled(true);
    }

    public static void processMessage(CanvasMiniUpdatePacket msg, ServerPlayer pl) {
        ItemStack canvas;
        CanvasHolder holder = null;

        if (msg.getHolderId() > -1) {
            Entity entity = pl.level().getEntity(msg.getHolderId());
            if (entity == null) {
                XercaPaint.LOGGER.error("CanvasMiniUpdatePacket: Canvas holder entity not found! holderId: {}", msg.getHolderId());
                return;
            }
            if (!(entity instanceof CanvasHolder canvasHolder)) {
                XercaPaint.LOGGER.error("CanvasMiniUpdatePacket: Entity found is not a canvas holder! holderId: {}", msg.getHolderId());
                return;
            }
            if (!canvasHolder.getPaintLock().isHeldBy(pl)) {
                XercaPaint.LOGGER.warn("CanvasMiniUpdatePacket: Unauthorized paint update. holderId: {} player: {}", msg.getHolderId(), pl.getName().getString());
                return;
            }
            if (pl.distanceToSqr(entity) > MAX_EASEL_DISTANCE_SQR) {
                XercaPaint.LOGGER.warn("CanvasMiniUpdatePacket: Player too far from canvas holder. holderId: {} player: {}", msg.getHolderId(), pl.getName().getString());
                return;
            }
            // The editor only opens with a palette in hand, so strokes from a painter who put it away are dropped
            if (!(pl.getMainHandItem().getItem() instanceof ItemPalette) && !(pl.getOffhandItem().getItem() instanceof ItemPalette)) {
                XercaPaint.LOGGER.warn("CanvasMiniUpdatePacket: Palette not found on player's hands. holderId: {} player: {}", msg.getHolderId(), pl.getName().getString());
                return;
            }
            holder = canvasHolder;
            canvas = holder.getItem();
            if (!(canvas.getItem() instanceof ItemCanvas)) {
                XercaPaint.LOGGER.error("CanvasMiniUpdatePacket: Canvas not found inside canvas holder!");
                return;
            }
        } else {
            canvas = pl.getMainHandItem();
            ItemStack offHandItem = pl.getOffhandItem();
            if (canvas.getItem() instanceof ItemPalette) {
                canvas = offHandItem;
            }
        }

        if (!canvas.isEmpty() && canvas.getItem() instanceof ItemCanvas itemCanvas) {
            if (!CanvasUpdatePacketHandler.fitsCanvas(itemCanvas.getCanvasType(), msg.getCanvasType(), msg.getPixels(), msg.getSidePixels())) {
                XercaPaint.LOGGER.warn("CanvasMiniUpdatePacket: Painting does not fit the canvas. canvasId: {} player: {}", msg.getName(), pl.getName().getString());
                return;
            }
            CompoundTag comp = canvas.getOrCreateTag();

            comp.putIntArray(ItemCanvas.TAG_PIXELS, msg.getPixels());
            comp.putString(ItemCanvas.TAG_CANVAS_ID, msg.getName());
            comp.putInt(ItemCanvas.TAG_VERSION, msg.getVersion());
            comp.putInt(ItemCanvas.TAG_GENERATION, 0);
            comp.putBoolean(ItemCanvas.TAG_SIDES_ACTIVE, msg.isSidesActive());
            if (msg.getSidePixels().length > 0) {
                comp.putIntArray(ItemCanvas.TAG_SIDE_PIXELS, msg.getSidePixels());
            }

            if (holder != null) {
                holder.savePainting(canvas);
            }

            XercaPaint.LOGGER.debug("Handling canvas update: Name: {} V: {}", msg.getName(), msg.getVersion());
        }
    }
}
