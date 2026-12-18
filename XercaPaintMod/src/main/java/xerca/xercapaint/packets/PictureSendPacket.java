package xerca.xercapaint.packets;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import xerca.xercapaint.CanvasSides;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.Mod;

import java.util.Arrays;

public record PictureSendPacket(String canvasId, int version, int[] pixels, boolean sidesActive,
                                int[] sidePixels) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<PictureSendPacket> PACKET_ID = new CustomPacketPayload.Type<>(Mod.id("picture_send"));
    public static final StreamCodec<FriendlyByteBuf, PictureSendPacket> PACKET_CODEC = StreamCodec.ofMember(PictureSendPacket::encode, PictureSendPacket::decode);
    private static final int MAX_SIDE_PIXELS = Arrays.stream(CanvasType.values()).mapToInt(CanvasSides::count).max().orElseThrow();

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(canvasId);
        buf.writeInt(version);
        buf.writeVarIntArray(pixels);
        buf.writeBoolean(sidesActive);
        buf.writeVarIntArray(sidePixels);
    }

    public static PictureSendPacket decode(FriendlyByteBuf buf) {
        String canvasId = buf.readUtf(64);
        int version = buf.readInt();
        int[] pixels = buf.readVarIntArray(CanvasType.MAX_AREA);
        boolean sidesActive = buf.readBoolean();
        int[] sidePixels = buf.readVarIntArray(MAX_SIDE_PIXELS);
        return new PictureSendPacket(canvasId, version, pixels, sidesActive, sidePixels);
    }

    public PictureSendPacket {
        pixels = pixels.clone();
        sidePixels = sidePixels.clone();
    }

    @Override
    public int[] pixels() {
        return pixels.clone();
    }

    @Override
    public int[] sidePixels() {
        return sidePixels.clone();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return PACKET_ID;
    }
}

