package xerca.xercapaint.common.packets;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.network.NetworkEvent;
import xerca.xercapaint.client.ClientStuff;
import xerca.xercapaint.common.XercaPaint;
import xerca.xercapaint.common.entity.EntityCanvas;
import xerca.xercapaint.common.entity.EntityEasel;
import xerca.xercapaint.common.item.ItemPalette;

import java.util.function.Supplier;

public class OpenGuiPacketHandler {
    public static void handle(final OpenGuiPacket message, Supplier<NetworkEvent.Context> ctx) {
        if (!message.isMessageValid()) {
            XercaPaint.LOGGER.error("Packet was invalid");
            return;
        }

        ctx.get().enqueueWork(() -> processMessage(message));
        ctx.get().setPacketHandled(true);
    }

    @OnlyIn(Dist.CLIENT)
    private static void processMessage(OpenGuiPacket msg) {
        Player player = Minecraft.getInstance().player;
        if (player != null) {
            if (msg.isAllowed()) {
                Entity entity = player.level().getEntity(msg.getHolderId());
                // Replacing the open editor of this holder would make it release the paint lock under the new one
                if (entity != null && ClientStuff.isEditing(entity)) {
                    return;
                }
                ItemStack itemInHand = player.getItemInHand(msg.getHand());
                boolean handHoldsPalette = itemInHand.getItem() instanceof ItemPalette;
                if (entity instanceof EntityEasel easel) {
                    if (msg.isEdit()) {
                        if (handHoldsPalette) {
                            ClientStuff.showCanvasGui(easel, itemInHand);
                        } else {
                            XercaPaint.LOGGER.error("Could not find palette in hand for editing painting");
                        }
                    } else {
                        ClientStuff.showCanvasGui(easel, ItemStack.EMPTY);
                    }
                } else if (entity instanceof EntityCanvas canvas) {
                    if (!msg.isEdit()) {
                        ClientStuff.showCanvasGui(canvas, ItemStack.EMPTY);
                    } else if (handHoldsPalette) {
                        ClientStuff.showCanvasGui(canvas, itemInHand);
                    } else {
                        XercaPaint.LOGGER.error("Could not find palette in hand for editing painting");
                    }
                } else {
                    XercaPaint.LOGGER.error("Could not find canvas holder");
                }
                // The server holds the paint lock for this player, so an editor that did not open gives it back
                if (msg.isEdit() && (entity == null || !ClientStuff.isEditing(entity))) {
                    XercaPaint.NETWORK_HANDLER.sendToServer(new EaselLeftPacket(msg.getHolderId()));
                }
            } else {
                player.sendSystemMessage(Component.translatable("easel.deny").withStyle(ChatFormatting.RED));
            }
        }
    }
}
