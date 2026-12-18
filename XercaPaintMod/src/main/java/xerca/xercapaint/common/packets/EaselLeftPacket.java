package xerca.xercapaint.common.packets;

import net.minecraft.network.FriendlyByteBuf;
import xerca.xercapaint.common.XercaPaint;

public class EaselLeftPacket {
    private int holderId;
    private boolean messageIsValid;

    public EaselLeftPacket(int holderId) {
        this.holderId = holderId;
    }

    public EaselLeftPacket() {
        this.messageIsValid = false;
    }

    public static void encode(EaselLeftPacket pkt, FriendlyByteBuf buf) {
        buf.writeInt(pkt.holderId);
    }

    public static EaselLeftPacket decode(FriendlyByteBuf buf) {
        EaselLeftPacket result = new EaselLeftPacket();
        try {
            result.holderId = buf.readInt();
        } catch (RuntimeException ioe) {
            XercaPaint.LOGGER.error("Exception while reading CanvasUpdatePacket", ioe);
            return null;
        }
        result.messageIsValid = true;
        return result;
    }

    public int getHolderId() {
        return holderId;
    }

    public boolean isMessageValid() {
        return messageIsValid;
    }
}
