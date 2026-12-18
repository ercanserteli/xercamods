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
import xerca.xercapaint.Mod;
import xerca.xercapaint.entity.CanvasHolder;
import xerca.xercapaint.item.ItemCanvas;
import xerca.xercapaint.item.ItemPalette;

public class CanvasMiniUpdatePacketHandler implements ServerPlayNetworking.PlayChannelHandler {
    public static void processMessage(CanvasMiniUpdatePacket msg, ServerPlayer pl) {
        ItemStack canvas;
        CanvasHolder holder = null;

        if (msg.getHolderId() > -1) {
            Entity entity = pl.level().getEntity(msg.getHolderId());
            if (entity == null) {
                Mod.LOGGER.error("CanvasMiniUpdatePacket: Canvas holder entity not found! holderId: {}", msg.getHolderId());
                return;
            }
            if (!(entity instanceof CanvasHolder canvasHolder)) {
                Mod.LOGGER.error("CanvasMiniUpdatePacket: Entity found is not a canvas holder! holderId: {}", msg.getHolderId());
                return;
            }
            if (!canvasHolder.getPaintLock().isHeldBy(pl)) {
                Mod.LOGGER.warn("CanvasMiniUpdatePacket: Unauthorized paint update. holderId: {} player: {}", msg.getHolderId(), pl.getName().getString());
                return;
            }
            if (pl.distanceToSqr(entity) > 64.0D) {
                Mod.LOGGER.warn("CanvasMiniUpdatePacket: Player too far from canvas holder. holderId: {} player: {}", msg.getHolderId(), pl.getName().getString());
                return;
            }
            // The editor only opens with a palette in hand, so strokes from a painter who put it away are dropped
            if (!(pl.getMainHandItem().getItem() instanceof ItemPalette) && !(pl.getOffhandItem().getItem() instanceof ItemPalette)) {
                Mod.LOGGER.warn("CanvasMiniUpdatePacket: Palette not found on player's hands. holderId: {} player: {}", msg.getHolderId(), pl.getName().getString());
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
            ItemStack offHandItem = pl.getOffhandItem();
            if (canvas.getItem() instanceof ItemPalette) {
                canvas = offHandItem;
            }
        }

        if (!canvas.isEmpty() && canvas.getItem() instanceof ItemCanvas itemCanvas) {
            if (!CanvasUpdatePacketHandler.fitsCanvas(itemCanvas.getCanvasType(), msg.getCanvasType(), msg.getPixels(), msg.getSidePixels())) {
                Mod.LOGGER.warn("CanvasMiniUpdatePacket: Painting does not fit the canvas. canvasId: {} player: {}", msg.getName(), pl.getName().getString());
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

            Mod.LOGGER.debug("Handling canvas update: Name: {} V: {}", msg.getName(), msg.getVersion());
        }
    }

    @Override
    public void receive(MinecraftServer server, ServerPlayer player, ServerGamePacketListenerImpl handler, FriendlyByteBuf buf, PacketSender responseSender) {
        CanvasMiniUpdatePacket packet = CanvasMiniUpdatePacket.decode(buf);
        if (packet != null) {
            server.execute(() -> processMessage(packet, player));
        }
    }
}
