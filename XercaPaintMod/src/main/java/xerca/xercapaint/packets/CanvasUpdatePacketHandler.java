package xerca.xercapaint.packets;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import xerca.xercapaint.CanvasSides;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.Mod;
import xerca.xercapaint.entity.CanvasHolder;
import xerca.xercapaint.item.ItemCanvas;
import xerca.xercapaint.item.ItemPalette;
import xerca.xercapaint.item.Items;

import java.util.Arrays;

public class CanvasUpdatePacketHandler implements ServerPlayNetworking.PlayPayloadHandler<CanvasUpdatePacket> {

    public static void processMessage(CanvasUpdatePacket msg, ServerPlayer pl) {
        ItemStack canvas;
        ItemStack palette;
        CanvasHolder holder = null;

        if (msg.holderId() > -1) {
            Entity entity = pl.level().getEntity(msg.holderId());
            if (entity == null) {
                Mod.LOGGER.error("CanvasUpdatePacketHandler: Canvas holder entity not found! holderId: {}", msg.holderId());
                return;
            }
            if (!(entity instanceof CanvasHolder canvasHolder)) {
                Mod.LOGGER.error("CanvasUpdatePacketHandler: Entity found is not a canvas holder! holderId: {}", msg.holderId());
                return;
            }
            if (!canvasHolder.getPaintLock().isHeldBy(pl)) {
                Mod.LOGGER.warn("CanvasUpdatePacketHandler: Unauthorized paint update. holderId: {} player: {}", msg.holderId(), pl.getName().getString());
                return;
            }
            if (pl.distanceToSqr(entity) > 64.0D) {
                Mod.LOGGER.warn("CanvasUpdatePacketHandler: Player too far from canvas holder. holderId: {} player: {}", msg.holderId(), pl.getName().getString());
                return;
            }
            holder = canvasHolder;
            canvas = holder.getItem();
            if (!(canvas.getItem() instanceof ItemCanvas)) {
                Mod.LOGGER.error("CanvasUpdatePacketHandler: Canvas not found inside canvas holder!");
                return;
            }
            ItemStack mainHandItem = pl.getMainHandItem();
            ItemStack offHandItem = pl.getOffhandItem();
            if (mainHandItem.getItem() instanceof ItemPalette) {
                palette = mainHandItem;
            } else if (offHandItem.getItem() instanceof ItemPalette) {
                palette = offHandItem;
            } else {
                Mod.LOGGER.error("CanvasUpdatePacketHandler: Palette not found on player's hands!");
                // This update comes from a closing editor, so its lock must not outlive the rejection
                canvasHolder.getPaintLock().release();
                return;
            }
        } else {
            canvas = pl.getMainHandItem();
            palette = pl.getOffhandItem();
            if (canvas.getItem() instanceof ItemPalette) {
                ItemStack temp = canvas;
                canvas = palette;
                palette = temp;
            }
        }

        if (!canvas.isEmpty() && canvas.getItem() instanceof ItemCanvas itemCanvas) {
            if (!fitsCanvas(itemCanvas.getCanvasType(), msg.canvasType(), msg.pixels(), msg.sidePixels())) {
                Mod.LOGGER.warn("CanvasUpdatePacketHandler: Painting does not fit the canvas. canvasId: {} player: {}", msg.canvasId(), pl.getName().getString());
                if (holder != null) {
                    holder.getPaintLock().release();
                }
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
            if (msg.signed()) {
                canvas.set(Items.CANVAS_AUTHOR, pl.getName().getString());
                canvas.set(Items.CANVAS_TITLE, msg.title().trim());
                canvas.set(Items.CANVAS_GENERATION, 1);
            }
            ItemCanvas.updateStackSize(canvas);

            if (!palette.isEmpty() && palette.getItem() == Items.ITEM_PALETTE) {
                palette.set(Items.PALETTE_CUSTOM_COLORS, new ItemPalette.ComponentCustomColor(msg.paletteColors()));
            }

            if (holder != null) {
                holder.savePainting(canvas);
                holder.getPaintLock().release();
            }

            Mod.LOGGER.debug("Handling canvas update: Name: {} V: {}", msg.canvasId(), msg.version());
        }
    }

    /**
     * Whether painted pixels and side pixels have the sizes of the canvas they are saved into
     */
    static boolean fitsCanvas(CanvasType canvasType, CanvasType paintedType, int[] pixels, int[] sidePixels) {
        return canvasType == paintedType && pixels.length == CanvasType.getWidth(canvasType) * CanvasType.getHeight(canvasType)
                && (sidePixels.length == 0 || sidePixels.length == CanvasSides.count(canvasType));
    }

    @Override
    public void receive(CanvasUpdatePacket packet, ServerPlayNetworking.Context context) {
        context.server().execute(() -> processMessage(packet, context.player()));
    }
}
