package xerca.xercapaint.packets;

import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.network.FriendlyByteBuf;
import xerca.xercapaint.Mod;

public class CanvasRotationLockPacket {
    private int canvasEntityId;
    private boolean locked;

    public CanvasRotationLockPacket(int canvasEntityId, boolean locked) {
        this.canvasEntityId = canvasEntityId;
        this.locked = locked;
    }

    private CanvasRotationLockPacket() {
    }

    public FriendlyByteBuf encode() {
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeInt(canvasEntityId);
        buf.writeBoolean(locked);
        return buf;
    }

    public static CanvasRotationLockPacket decode(FriendlyByteBuf buf) {
        CanvasRotationLockPacket result = new CanvasRotationLockPacket();
        try {
            result.canvasEntityId = buf.readInt();
            result.locked = buf.readBoolean();
        } catch (IndexOutOfBoundsException ioe) {
            Mod.LOGGER.error("Exception while reading CanvasRotationLockPacket", ioe);
            return null;
        }
        return result;
    }

    public int getCanvasEntityId() {
        return canvasEntityId;
    }

    public boolean isLocked() {
        return locked;
    }
}
