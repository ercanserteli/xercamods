package xerca.xercapaint.packets;

import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.network.FriendlyByteBuf;
import xerca.xercapaint.Mod;
import net.minecraft.world.InteractionHand;

public class OpenGuiPacket {
    private int holderId;
    private boolean allowed;
    private boolean edit;
    private InteractionHand hand;
    private boolean messageIsValid;

    public OpenGuiPacket(int holderId, boolean allowed, boolean edit, InteractionHand hand) {
        this.holderId = holderId;
        this.allowed = allowed;
        this.edit = edit;
        this.hand = hand;
    }

    public OpenGuiPacket() {
        this.messageIsValid = false;
    }

    public FriendlyByteBuf encode() {
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeInt(holderId);
        buf.writeBoolean(allowed);
        buf.writeBoolean(edit);
        buf.writeByte(hand.ordinal());
        return buf;
    }

    public static OpenGuiPacket decode(FriendlyByteBuf buf) {
        OpenGuiPacket result = new OpenGuiPacket();
        try {
            result.holderId = buf.readInt();
            result.allowed = buf.readBoolean();
            result.edit = buf.readBoolean();
            int handOrdinal = buf.readByte();
            if (handOrdinal >= 0 && InteractionHand.values().length > handOrdinal) {
                result.hand = InteractionHand.values()[handOrdinal];
            } else {
                result.hand = InteractionHand.MAIN_HAND;
            }
        } catch (IndexOutOfBoundsException ioe) {
            Mod.LOGGER.error("Exception while reading OpenGuiPacket: " + ioe);
            return null;
        }
        result.messageIsValid = true;
        return result;
    }

    public int getHolderId() {
        return holderId;
    }

    public boolean isAllowed() {
        return allowed;
    }

    public boolean isEdit() {
        return edit;
    }

    public InteractionHand getHand() {
        return hand;
    }

    public boolean isMessageValid() {
        return messageIsValid;
    }
}
