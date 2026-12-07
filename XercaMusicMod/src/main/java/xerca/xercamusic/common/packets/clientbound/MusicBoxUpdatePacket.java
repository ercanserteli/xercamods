package xerca.xercamusic.common.packets.clientbound;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import xerca.xercamusic.common.Mod;
import xerca.xercamusic.common.item.Items;

import java.util.Objects;
import java.util.UUID;


public record MusicBoxUpdatePacket(BlockPos pos, String instrumentId, boolean sheetSent, boolean noSheet,
                                   @Nullable UUID sheetId,
                                   int version, byte bps, int length, float volume,
                                   @Nullable String title) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<MusicBoxUpdatePacket> PACKET_ID = new CustomPacketPayload.Type<>(Mod.id("music_box_update"));
    public static final StreamCodec<FriendlyByteBuf, MusicBoxUpdatePacket> PACKET_CODEC = StreamCodec.ofMember(MusicBoxUpdatePacket::encode, MusicBoxUpdatePacket::decode);

    public static MusicBoxUpdatePacket create(BlockPos pos, @Nullable ItemStack sheetStack, @Nullable Item itemInstrument) {
        String instrumentId = "";
        if (itemInstrument != null) {
            Identifier resourcelocation = BuiltInRegistries.ITEM.getKey(itemInstrument);
            instrumentId = resourcelocation.toString();
        }

        if (sheetStack != null) {
            UUID sheetId = sheetStack.get(Items.SHEET_ID);
            int version = sheetStack.getOrDefault(Items.SHEET_VERSION, -1);
            byte bps = sheetStack.getOrDefault(Items.SHEET_BPS, (byte) 0);
            int length = sheetStack.getOrDefault(Items.SHEET_LENGTH, 0);
            float volume = sheetStack.getOrDefault(Items.SHEET_VOLUME, 1.f);
            String title = sheetStack.get(Items.SHEET_TITLE);
            if (sheetId != null && version >= 0 && bps > 0 && length > 0) {
                return new MusicBoxUpdatePacket(pos, instrumentId, true, false, sheetId, version, bps, length, volume, title);
            } else {
                return new MusicBoxUpdatePacket(pos, instrumentId, true, true, sheetId, version, bps, length, volume, title);
            }
        }
        return new MusicBoxUpdatePacket(pos, instrumentId, false, false, null, 0, (byte) 0, 0, 0, null);
    }

    public static MusicBoxUpdatePacket decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        String instrumentId = buf.readUtf(255);
        boolean noSheet = buf.readBoolean();
        boolean sheetSent = buf.readBoolean();
        if (sheetSent) {
            if (!noSheet) {
                UUID sheetId = buf.readUUID();
                int version = buf.readInt();
                byte bps = buf.readByte();
                int length = buf.readInt();
                float volume = buf.readFloat();
                String title = buf.readNullable(FriendlyByteBuf::readUtf);
                return new MusicBoxUpdatePacket(pos, instrumentId, true, false, sheetId, version, bps, length, volume, title);
            } else {
                return new MusicBoxUpdatePacket(pos, instrumentId, true, true, null, 0, (byte) 0, 0, 0, null);
            }
        } else {
            return new MusicBoxUpdatePacket(pos, instrumentId, false, noSheet, null, 0, (byte) 0, 0, 0, null);
        }
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        buf.writeUtf(instrumentId);
        buf.writeBoolean(noSheet);
        buf.writeBoolean(sheetSent);
        if (sheetSent && !noSheet) {
            buf.writeUUID(Objects.requireNonNull(sheetId, "sheetId"));
            buf.writeInt(version);
            buf.writeByte(bps);
            buf.writeInt(length);
            buf.writeFloat(volume);
            buf.writeNullable(title, FriendlyByteBuf::writeUtf);
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return PACKET_ID;
    }
}
