package xerca.xercapaint.common.packets;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;
import xerca.xercapaint.common.CanvasSides;
import xerca.xercapaint.common.CanvasType;
import xerca.xercapaint.common.XercaPaint;
import xerca.xercapaint.common.entity.CanvasHolder;
import xerca.xercapaint.common.item.ItemCanvas;
import xerca.xercapaint.common.item.ItemPalette;
import xerca.xercapaint.common.item.Items;

import java.util.function.Supplier;

import static xerca.xercapaint.common.PaletteUtil.writeCustomColorArrayToNBT;

public class CanvasUpdatePacketHandler {
    private static final double MAX_EASEL_DISTANCE_SQR = 64.0D;

    public static void handle(final CanvasUpdatePacket message, Supplier<NetworkEvent.Context> ctx) {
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

    public static void processMessage(CanvasUpdatePacket msg, ServerPlayer pl) {
        ItemStack canvas;
        ItemStack palette;
        CanvasHolder holder = null;

        if (msg.getHolderId() > -1) {
            Entity entity = pl.level().getEntity(msg.getHolderId());
            if (entity == null) {
                XercaPaint.LOGGER.error("CanvasUpdatePacketHandler: Canvas holder entity not found! holderId: {}", msg.getHolderId());
                return;
            }
            if (!(entity instanceof CanvasHolder canvasHolder)) {
                XercaPaint.LOGGER.error("CanvasUpdatePacketHandler: Entity found is not a canvas holder! holderId: {}", msg.getHolderId());
                return;
            }
            if (!canvasHolder.getPaintLock().isHeldBy(pl)) {
                XercaPaint.LOGGER.warn("CanvasUpdatePacketHandler: Unauthorized paint update. holderId: {} player: {}", msg.getHolderId(), pl.getName().getString());
                return;
            }
            if (pl.distanceToSqr(entity) > MAX_EASEL_DISTANCE_SQR) {
                XercaPaint.LOGGER.warn("CanvasUpdatePacketHandler: Player too far from canvas holder. holderId: {} player: {}", msg.getHolderId(), pl.getName().getString());
                return;
            }
            holder = canvasHolder;
            canvas = holder.getItem();
            if (!(canvas.getItem() instanceof ItemCanvas)) {
                XercaPaint.LOGGER.error("CanvasUpdatePacketHandler: Canvas not found inside canvas holder!");
                return;
            }
            ItemStack mainHandItem = pl.getMainHandItem();
            ItemStack offHandItem = pl.getOffhandItem();
            if (mainHandItem.getItem() instanceof ItemPalette) {
                palette = mainHandItem;
            } else if (offHandItem.getItem() instanceof ItemPalette) {
                palette = offHandItem;
            } else {
                XercaPaint.LOGGER.error("CanvasUpdatePacketHandler: Palette not found on player's hands!");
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
            if (!fitsCanvas(itemCanvas.getCanvasType(), msg.getCanvasType(), msg.getPixels(), msg.getSidePixels())) {
                XercaPaint.LOGGER.warn("CanvasUpdatePacketHandler: Painting does not fit the canvas. canvasId: {} player: {}", msg.getName(), pl.getName().getString());
                if (holder != null) {
                    holder.getPaintLock().release();
                }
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
            if (msg.getSigned()) {
                comp.putString(ItemCanvas.TAG_AUTHOR, pl.getName().getString());
                comp.putString(ItemCanvas.TAG_TITLE, msg.getTitle().trim());
                comp.putInt(ItemCanvas.TAG_GENERATION, 1);
            }

            if (!palette.isEmpty() && palette.getItem() == Items.ITEM_PALETTE.get()) {
                CompoundTag paletteComp = palette.getOrCreateTag();
                writeCustomColorArrayToNBT(paletteComp, msg.getPaletteColors());
            }

            if (holder != null) {
                holder.savePainting(canvas);
                holder.getPaintLock().release();
            }

            XercaPaint.LOGGER.debug("Handling canvas update: Name: {} V: {}", msg.getName(), msg.getVersion());
        }
    }

    /**
     * Whether painted pixels and side pixels have the sizes of the canvas they are saved into
     */
    static boolean fitsCanvas(CanvasType canvasType, CanvasType paintedType, int[] pixels, int[] sidePixels) {
        return canvasType == paintedType && pixels.length == CanvasType.getWidth(canvasType) * CanvasType.getHeight(canvasType)
                && (sidePixels.length == 0 || sidePixels.length == CanvasSides.count(canvasType));
    }
}
