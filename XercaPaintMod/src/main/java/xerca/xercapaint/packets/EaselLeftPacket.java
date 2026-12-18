package xerca.xercapaint.packets;

import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.network.FriendlyByteBuf;
import xerca.xercapaint.Mod;

public class EaselLeftPacket {
    private int holderId;
    private boolean messageIsValid;

    public EaselLeftPacket(int holderId) {
        this.holderId = holderId;
    }

    public EaselLeftPacket() {
        this.messageIsValid = false;
    }

    public FriendlyByteBuf encode() {
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeInt(holderId);
        return buf;
    }

    public static EaselLeftPacket decode(FriendlyByteBuf buf) {
        EaselLeftPacket result = new EaselLeftPacket();
        try {
            result.holderId = buf.readInt();
        } catch (IndexOutOfBoundsException ioe) {
            Mod.LOGGER.error("Exception while reading CanvasUpdatePacket: " + ioe);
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
