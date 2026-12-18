package xerca.xercapaint.packets;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import xerca.xercapaint.Mod;
import xerca.xercapaint.client.ModClient;
import xerca.xercapaint.entity.EntityCanvas;
import xerca.xercapaint.entity.EntityEasel;
import xerca.xercapaint.item.ItemPalette;

public class OpenGuiPacketHandler implements ClientPlayNetworking.PlayChannelHandler {
    private static void processMessage(OpenGuiPacket msg) {
        Player player = Minecraft.getInstance().player;
        if (player != null) {
            if (msg.isAllowed()) {
                Entity entity = player.level().getEntity(msg.getHolderId());
                // Replacing the open editor of this holder would make it release the paint lock under the new one
                if (entity != null && ModClient.isEditing(entity)) {
                    return;
                }
                ItemStack itemInHand = player.getItemInHand(msg.getHand());
                boolean handHoldsPalette = itemInHand.getItem() instanceof ItemPalette;
                if (entity instanceof EntityEasel easel) {
                    if (msg.isEdit()) {
                        if (handHoldsPalette) {
                            ModClient.showCanvasGui(easel, itemInHand);
                        } else {
                            Mod.LOGGER.error("Could not find palette in hand for editing painting");
                        }
                    } else {
                        ModClient.showCanvasGui(easel, ItemStack.EMPTY);
                    }
                } else if (entity instanceof EntityCanvas canvas) {
                    if (!msg.isEdit()) {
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
                if (msg.isEdit() && (entity == null || !ModClient.isEditing(entity))) {
                    ClientPlayNetworking.send(Mod.EASEL_LEFT_PACKET_ID, new EaselLeftPacket(msg.getHolderId()).encode());
                }
            } else {
                player.sendSystemMessage(Component.translatable("easel.deny").withStyle(ChatFormatting.RED));
            }
        }
    }

    @Override
    public void receive(Minecraft client, ClientPacketListener handler, FriendlyByteBuf buf, PacketSender responseSender) {
        OpenGuiPacket packet = OpenGuiPacket.decode(buf);
        if (packet != null) {
            client.execute(() -> processMessage(packet));
        }
    }
}
