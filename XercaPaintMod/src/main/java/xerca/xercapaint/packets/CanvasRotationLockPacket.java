package xerca.xercapaint.packets;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import xerca.xercapaint.Mod;

public record CanvasRotationLockPacket(int canvasEntityId, boolean locked) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<CanvasRotationLockPacket> PACKET_ID = new CustomPacketPayload.Type<>(Mod.id("canvas_rotation_lock"));
    public static final StreamCodec<FriendlyByteBuf, CanvasRotationLockPacket> PACKET_CODEC = StreamCodec.ofMember(CanvasRotationLockPacket::encode, CanvasRotationLockPacket::decode);

    public void encode(FriendlyByteBuf buf) {
        buf.writeInt(canvasEntityId);
        buf.writeBoolean(locked);
    }

    public static CanvasRotationLockPacket decode(FriendlyByteBuf buf) {
        int canvasEntityId = buf.readInt();
        boolean locked = buf.readBoolean();
        return new CanvasRotationLockPacket(canvasEntityId, locked);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return PACKET_ID;
    }
}
