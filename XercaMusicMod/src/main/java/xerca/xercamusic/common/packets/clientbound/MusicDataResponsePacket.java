package xerca.xercamusic.common.packets.clientbound;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import org.jspecify.annotations.Nullable;
import xerca.xercamusic.common.Mod;
import xerca.xercamusic.common.NoteEvent;
import xerca.xercamusic.common.VolumeMarker;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public record MusicDataResponsePacket(UUID id, int version, List<NoteEvent> notes,
                                      @Nullable List<VolumeMarker> volumeMarkers) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<MusicDataResponsePacket> PACKET_ID = new CustomPacketPayload.Type<>(Mod.id("music_data_response"));
    public static final StreamCodec<FriendlyByteBuf, MusicDataResponsePacket> PACKET_CODEC = StreamCodec.ofMember(MusicDataResponsePacket::encode, MusicDataResponsePacket::decode);
    // A note takes at least its fixed fields and its waypoint count byte
    private static final int MIN_NOTE_BYTES = 7;

    // Whether the song can still be sent to a client that does not have it
    public static boolean fitsInPayload(UUID id, int version, List<NoteEvent> notes, @Nullable List<VolumeMarker> volumeMarkers) {
        // Clients reject more markers than this, which sheet files from older versions can hold
        if (volumeMarkers != null && volumeMarkers.size() > Mod.MAX_VOLUME_MARKERS_IN_PACKET) {
            return false;
        }
        ByteBuf raw = Unpooled.buffer();
        try {
            new MusicDataResponsePacket(id, version, notes, volumeMarkers).encode(new FriendlyByteBuf(raw));
            return raw.writerIndex() <= Mod.MAX_MUSIC_DATA_PAYLOAD_BYTES;
        } finally {
            raw.release();
        }
    }

    public static MusicDataResponsePacket decode(FriendlyByteBuf buf) {
        UUID id = buf.readUUID();
        int version = buf.readInt();
        int eventCount = buf.readInt();
        if (eventCount < 0 || eventCount > buf.readableBytes() / MIN_NOTE_BYTES) {
            Mod.LOGGER.error("Invalid note count in MusicDataResponsePacket: {}", eventCount);
            buf.skipBytes(buf.readableBytes());
            return new MusicDataResponsePacket(id, version, List.of(), null);
        }
        List<NoteEvent> notes = new ArrayList<>(eventCount);
        for (int i = 0; i < eventCount; i++) {
            notes.add(NoteEvent.fromBuffer(buf));
        }
        try {
            return new MusicDataResponsePacket(id, version, notes, readVolumeMarkers(buf));
        } catch (IllegalArgumentException e) {
            Mod.LOGGER.error("Invalid MusicDataResponsePacket volume markers", e);
            // Unread bytes would make the connection drop the player
            buf.skipBytes(buf.readableBytes());
            return new MusicDataResponsePacket(id, version, notes, null);
        }
    }

    private static @Nullable List<VolumeMarker> readVolumeMarkers(FriendlyByteBuf buf) {
        if (!buf.readBoolean()) {
            return null;
        }
        int markerCount = buf.readInt();
        if (markerCount < 0 || markerCount > Mod.MAX_VOLUME_MARKERS_IN_PACKET) {
            throw new IllegalArgumentException("markerCount=" + markerCount);
        }
        List<VolumeMarker> volumeMarkers = new ArrayList<>(markerCount);
        for (int i = 0; i < markerCount; i++) {
            volumeMarkers.add(VolumeMarker.fromBuffer(buf));
        }
        return volumeMarkers;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUUID(id);
        buf.writeInt(version);
        buf.writeInt(notes.size());
        for (NoteEvent event : notes) {
            event.encodeToBuffer(buf);
        }
        buf.writeBoolean(volumeMarkers != null);
        if (volumeMarkers != null) {
            buf.writeInt(volumeMarkers.size());
            for (VolumeMarker marker : volumeMarkers) {
                marker.encodeToBuffer(buf);
            }
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return PACKET_ID;
    }
}
