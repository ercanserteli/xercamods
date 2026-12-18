package xerca.xercapaint.packets;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import xerca.xercapaint.Mod;
import xerca.xercapaint.entity.CanvasHolder;
import xerca.xercapaint.item.ItemCanvas;
import xerca.xercapaint.item.ItemPalette;
import xerca.xercapaint.item.Items;

import java.util.Arrays;

public class CanvasMiniUpdatePacketHandler implements ServerPlayNetworking.PlayPayloadHandler<CanvasMiniUpdatePacket> {
    public static void processMessage(CanvasMiniUpdatePacket msg, ServerPlayer pl) {
        ItemStack canvas;
        ItemStack palette;
        CanvasHolder holder = null;

        if (msg.holderId() > -1) {
            Entity entity = pl.level().getEntity(msg.holderId());
            if (entity == null) {
                Mod.LOGGER.error("CanvasMiniUpdatePacket: Canvas holder entity not found! holderId: {}", msg.holderId());
                return;
            }
            if (!(entity instanceof CanvasHolder canvasHolder)) {
                Mod.LOGGER.error("CanvasMiniUpdatePacket: Entity found is not a canvas holder! holderId: {}", msg.holderId());
                return;
            }
            if (!canvasHolder.getPaintLock().isHeldBy(pl)) {
                Mod.LOGGER.warn("CanvasMiniUpdatePacket: Unauthorized paint update. holderId: {} player: {}", msg.holderId(), pl.getName().getString());
                return;
            }
            if (pl.distanceToSqr(entity) > 64.0D) {
                Mod.LOGGER.warn("CanvasMiniUpdatePacket: Player too far from canvas holder. holderId: {} player: {}", msg.holderId(), pl.getName().getString());
                return;
            }
            // The editor only opens with a palette in hand, so strokes from a painter who put it away are dropped
            if (!(pl.getMainHandItem().getItem() instanceof ItemPalette) && !(pl.getOffhandItem().getItem() instanceof ItemPalette)) {
                Mod.LOGGER.warn("CanvasMiniUpdatePacket: Palette not found on player's hands. holderId: {} player: {}", msg.holderId(), pl.getName().getString());
                return;
            }
            holder = canvasHolder;
            canvas = holder.getItem();
            if (!(canvas.getItem() instanceof ItemCanvas)) {
                Mod.LOGGER.error("CanvasMiniUpdatePacket: Canvas not found inside canvas holder!");
                return;
            }
        } else {
            canvas = pl.getMainHandItem();
            palette = pl.getOffhandItem();
            if (canvas.getItem() instanceof ItemPalette) {
                canvas = palette;
            }
        }

        if (!canvas.isEmpty() && canvas.getItem() instanceof ItemCanvas itemCanvas) {
            if (!CanvasUpdatePacketHandler.fitsCanvas(itemCanvas.getCanvasType(), msg.canvasType(), msg.pixels(), msg.sidePixels())) {
                Mod.LOGGER.warn("CanvasMiniUpdatePacket: Painting does not fit the canvas. canvasId: {} player: {}", msg.canvasId(), pl.getName().getString());
                return;
            }
            canvas.set(Items.CANVAS_PIXELS, Arrays.stream(msg.pixels()).boxed().toList());
            canvas.set(Items.CANVAS_ID, msg.canvasId());
            canvas.set(Items.CANVAS_VERSION, msg.version());
            canvas.set(Items.CANVAS_GENERATION, 0);
            canvas.set(Items.CANVAS_SIDES_ACTIVE, msg.sidesActive());
            if (msg.sidePixels().length > 0) {
                canvas.set(Items.CANVAS_SIDE_PIXELS, Arrays.stream(msg.sidePixels()).boxed().toList());
            }

            if (holder != null) {
                holder.savePainting(canvas);
            }

            Mod.LOGGER.debug("Handling canvas update: Name: {} V: {}", msg.canvasId(), msg.version());
        }
    }

    @Override
    public void receive(CanvasMiniUpdatePacket packet, ServerPlayNetworking.Context context) {
        context.server().execute(() -> processMessage(packet, context.player()));
    }
}
