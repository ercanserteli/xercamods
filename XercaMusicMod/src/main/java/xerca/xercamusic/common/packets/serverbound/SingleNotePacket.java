package xerca.xercamusic.common.packets.serverbound;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.Nullable;
import xerca.xercamusic.common.Mod;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.Items;

// blockPos is the placed instrument being played, or null for a held one
public record SingleNotePacket(int note, IItemInstrument instrumentItem, boolean isStop,
                               float volume, @Nullable BlockPos blockPos) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<SingleNotePacket> PACKET_ID = new CustomPacketPayload.Type<>(Mod.id("single_note"));
    public static final StreamCodec<FriendlyByteBuf, SingleNotePacket> PACKET_CODEC = StreamCodec.ofMember(SingleNotePacket::encode, SingleNotePacket::decode);

    public static SingleNotePacket decode(FriendlyByteBuf buf) {
        int note = buf.readInt();
        int instrumentId = buf.readInt();
        boolean isStop = buf.readBoolean();
        float volume = buf.readFloat();
        BlockPos blockPos = buf.readNullable(BlockPos.STREAM_CODEC);
        if (instrumentId < 0 || instrumentId >= Items.INSTRUMENTS.size()) {
            throw new IndexOutOfBoundsException("Invalid instrumentId: " + instrumentId);
        }
        IItemInstrument instrumentItem = Items.INSTRUMENTS.get(instrumentId);
        return new SingleNotePacket(note, instrumentItem, isStop, volume, blockPos);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeInt(note);
        buf.writeInt(instrumentItem.getInstrumentId());
        buf.writeBoolean(isStop);
        buf.writeFloat(volume);
        buf.writeNullable(blockPos, BlockPos.STREAM_CODEC);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return PACKET_ID;
    }
}
