package xerca.xercapaint.packets;

import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import xerca.xercapaint.CanvasSides;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.Mod;
import xerca.xercapaint.entity.CanvasHolder;
import xerca.xercapaint.item.ItemCanvas;
import xerca.xercapaint.item.ItemPalette;
import xerca.xercapaint.item.Items;

import static xerca.xercapaint.PaletteUtil.writeCustomColorArrayToNBT;

public class CanvasUpdatePacketHandler implements ServerPlayNetworking.PlayChannelHandler {

    public static void processMessage(CanvasUpdatePacket msg, ServerPlayer pl) {
        ItemStack canvas;
        ItemStack palette;
        CanvasHolder holder = null;

        if (msg.getHolderId() > -1) {
            Entity entity = pl.level().getEntity(msg.getHolderId());
            if (entity == null) {
                Mod.LOGGER.error("CanvasUpdatePacketHandler: Canvas holder entity not found! holderId: {}", msg.getHolderId());
                return;
            }
            if (!(entity instanceof CanvasHolder canvasHolder)) {
                Mod.LOGGER.error("CanvasUpdatePacketHandler: Entity found is not a canvas holder! holderId: {}", msg.getHolderId());
                return;
            }
            if (!canvasHolder.getPaintLock().isHeldBy(pl)) {
                Mod.LOGGER.warn("CanvasUpdatePacketHandler: Unauthorized paint update. holderId: {} player: {}", msg.getHolderId(), pl.getName().getString());
                return;
            }
            if (pl.distanceToSqr(entity) > 64.0D) {
                Mod.LOGGER.warn("CanvasUpdatePacketHandler: Player too far from canvas holder. holderId: {} player: {}", msg.getHolderId(), pl.getName().getString());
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
            if (!fitsCanvas(itemCanvas.getCanvasType(), msg.getCanvasType(), msg.getPixels(), msg.getSidePixels())) {
                Mod.LOGGER.warn("CanvasUpdatePacketHandler: Painting does not fit the canvas. canvasId: {} player: {}", msg.getName(), pl.getName().getString());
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

            if (!palette.isEmpty() && palette.getItem() == Items.ITEM_PALETTE) {
                CompoundTag paletteComp = palette.getOrCreateTag();
                writeCustomColorArrayToNBT(paletteComp, msg.getPaletteColors());
            }

            if (holder != null) {
                holder.savePainting(canvas);
                holder.getPaintLock().release();
            }

            Mod.LOGGER.debug("Handling canvas update: Name: {} V: {}", msg.getName(), msg.getVersion());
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
    public void receive(MinecraftServer server, ServerPlayer player, ServerGamePacketListenerImpl handler, FriendlyByteBuf buf, PacketSender responseSender) {
        CanvasUpdatePacket packet = CanvasUpdatePacket.decode(buf);
        if (packet != null) {
            server.execute(() -> processMessage(packet, player));
        }
    }
}
