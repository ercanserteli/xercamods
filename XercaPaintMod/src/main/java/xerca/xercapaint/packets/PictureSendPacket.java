package xerca.xercapaint.packets;

import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.network.FriendlyByteBuf;

import xerca.xercapaint.CanvasSides;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.Mod;

import java.util.Arrays;

public class PictureSendPacket {
    private static final int MAX_SIDE_PIXELS = Arrays.stream(CanvasType.values()).mapToInt(CanvasSides::count).max().orElseThrow();
    private String name;
    private int version;
    private int[] pixels;
    private boolean sidesActive;
    private int[] sidePixels;
    private boolean messageIsValid;

    public PictureSendPacket(String name, int version, int[] pixels, boolean sidesActive, int[] sidePixels) {
        this.name = name;
        this.version = version;
        this.pixels = Arrays.copyOfRange(pixels, 0, pixels.length);
        this.sidesActive = sidesActive;
        this.sidePixels = Arrays.copyOfRange(sidePixels, 0, sidePixels.length);
    }

    public PictureSendPacket() {
        this.messageIsValid = false;
    }

    public FriendlyByteBuf encode() {
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeUtf(name);
        buf.writeInt(version);
        buf.writeVarIntArray(pixels);
        buf.writeBoolean(sidesActive);
        buf.writeVarIntArray(sidePixels);
        return buf;
    }

    public static PictureSendPacket decode(FriendlyByteBuf buf) {
        PictureSendPacket result = new PictureSendPacket();
        try {
            result.name = buf.readUtf(64);
            result.version = buf.readInt();
            result.pixels = buf.readVarIntArray(CanvasType.MAX_AREA);
            result.sidesActive = buf.readBoolean();
            result.sidePixels = buf.readVarIntArray(MAX_SIDE_PIXELS);
        } catch (RuntimeException ioe) {
            Mod.LOGGER.error("Exception while reading PictureSendPacket", ioe);
            return null;
        }
        result.messageIsValid = true;
        return result;
    }

    public String getName() {
        return name;
    }

    public int getVersion() {
        return version;
    }

    public int[] getPixels() {
        return pixels;
    }

    public boolean isMessageValid() {
        return messageIsValid;
    }

    public boolean isSidesActive() {
        return sidesActive;
    }

    public int[] getSidePixels() {
        return sidePixels;
    }
}
