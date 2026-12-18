package xerca.xercapaint.common.packets;

import net.minecraft.network.FriendlyByteBuf;
import xerca.xercapaint.common.XercaPaint;

public class CanvasRotationLockPacket {
    private int canvasEntityId;
    private boolean locked;
    private boolean messageIsValid;

    public CanvasRotationLockPacket(int canvasEntityId, boolean locked) {
        this.canvasEntityId = canvasEntityId;
        this.locked = locked;
        this.messageIsValid = true;
    }

    private CanvasRotationLockPacket() {
        this.messageIsValid = false;
    }

    public static void encode(CanvasRotationLockPacket pkt, FriendlyByteBuf buf) {
        buf.writeInt(pkt.canvasEntityId);
        buf.writeBoolean(pkt.locked);
    }

    public static CanvasRotationLockPacket decode(FriendlyByteBuf buf) {
        CanvasRotationLockPacket result = new CanvasRotationLockPacket();
        try {
            result.canvasEntityId = buf.readInt();
            result.locked = buf.readBoolean();
        } catch (RuntimeException ioe) {
            XercaPaint.LOGGER.error("Exception while reading CanvasRotationLockPacket", ioe);
            return null;
        }
        result.messageIsValid = true;
        return result;
    }

    public int getCanvasEntityId() {
        return canvasEntityId;
    }

    public boolean isLocked() {
        return locked;
    }

    public boolean isMessageValid() {
        return messageIsValid;
    }
}
