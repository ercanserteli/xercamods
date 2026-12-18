package xerca.xercapaint.packets;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import xerca.xercapaint.Mod;
import xerca.xercapaint.client.ModClient;
import xerca.xercapaint.entity.EntityCanvas;
import xerca.xercapaint.entity.EntityEasel;
import xerca.xercapaint.item.ItemPalette;

public final class OpenGuiPacketHandler {
    private OpenGuiPacketHandler() {
    }

    private static void processMessage(OpenGuiPacket msg) {
        Player player = Minecraft.getInstance().player;
        if (player != null) {
            if (msg.allowed()) {
                Entity entity = player.level().getEntity(msg.holderId());
                // Replacing the open editor of this holder would make it release the paint lock under the new one
                if (entity != null && ModClient.isEditing(entity)) {
                    return;
                }
                ItemStack itemInHand = player.getItemInHand(msg.hand());
                boolean handHoldsPalette = itemInHand.getItem() instanceof ItemPalette;
                if (entity instanceof EntityEasel easel) {
                    if (msg.edit()) {
                        if (handHoldsPalette) {
                            ModClient.showCanvasGui(easel, itemInHand);
                        } else {
                            Mod.LOGGER.error("Could not find palette in hand for editing painting");
                        }
                    } else {
                        ModClient.showCanvasGui(easel, ItemStack.EMPTY);
                    }
                } else if (entity instanceof EntityCanvas canvas) {
                    if (!msg.edit()) {
                        ModClient.showCanvasGui(canvas, ItemStack.EMPTY);
                    } else if (handHoldsPalette) {
                        ModClient.showCanvasGui(canvas, itemInHand);
                    } else {
                        Mod.LOGGER.error("Could not find palette in hand for editing painting");
                    }
                } else {
                    Mod.LOGGER.error("Could not find canvas holder");
                }
                // The server holds the paint lock for this player, so an editor that did not open gives it back
                if (msg.edit() && (entity == null || !ModClient.isEditing(entity))) {
                    net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(new EaselLeftPacket(msg.holderId()));
                }
            } else {
                player.sendSystemMessage(Component.translatable("easel.deny").withStyle(ChatFormatting.RED));
            }
        }
    }

    public static void handle(OpenGuiPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> processMessage(packet));
    }
}
