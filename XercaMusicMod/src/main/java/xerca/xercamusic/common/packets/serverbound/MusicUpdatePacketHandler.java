package xerca.xercamusic.common.packets.serverbound;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import xerca.xercamusic.common.Mod;
import xerca.xercamusic.common.MusicManager;
import xerca.xercamusic.common.NoteEvent;
import xerca.xercamusic.common.Triggers;
import xerca.xercamusic.common.VolumeMarker;
import xerca.xercamusic.common.item.ItemMusicSheet;
import xerca.xercamusic.common.item.Items;
import xerca.xercamusic.common.packets.clientbound.MusicDataResponsePacket;

import java.util.List;
import java.util.UUID;

public class MusicUpdatePacketHandler implements ServerPlayNetworking.PlayPayloadHandler<MusicUpdatePacket> {
    private static byte sanitizeBps(byte bps) {
        return (byte) Math.clamp(bps & 0xFF, 1, 50);
    }

    private static float sanitizeVolume(float volume) {
        return Math.clamp(volume, 0.0f, 1.0f);
    }

    private static byte sanitizeHighlightInterval(byte interval) {
        return (byte) Math.clamp(interval & 0xFF, 1, 24);
    }

    private static void processMessage(MusicUpdatePacket msg, ServerPlayer pl, MinecraftServer server) {
        ItemStack note = pl.getMainHandItem();
        if (note.isEmpty() || note.getItem() != Items.MUSIC_SHEET) {
            return;
        }
        MusicUpdatePacket.FieldFlag flag = msg.availability();
        UUID heldId = note.get(Items.SHEET_ID);
        int generation = note.getOrDefault(Items.SHEET_GENERATION, 0);
        // Signed music is final, so only the sheet's own playback settings may still change
        boolean signed = generation > 0;
        // A signed original keeps its author's settings, while copies are the holder's to adjust
        boolean settingsLocked = generation == 1 && !pl.getName().getString().equals(note.get(Items.SHEET_AUTHOR));
        boolean signing = flag.hasSigned && msg.signed() && !signed;
        String title = msg.title();
        if (signing && (!flag.hasTitle || title == null || title.isBlank())) {
            return;
        }
        UUID id = heldId;
        if (flag.hasId) {
            id = msg.id();
            // A save that arrives after the player switched to another sheet must not land on that sheet
            if (id == null || (heldId != null && !heldId.equals(id))) {
                return;
            }
            // A blank sheet starts a new song, so it cannot take over the id of one that already exists
            if (heldId == null && MusicManager.getMusicData(id, 0, server) != null) {
                return;
            }
        }
        List<NoteEvent> notes = null;
        if (flag.hasNotes && !signed) {
            if (id == null) {
                return;
            }
            notes = msg.notes();
            if (notes == null) {
                // Get if a large sheet was sent in parts
                notes = MusicManager.getFinishedNotesFromBuffer(pl.getUUID(), id);
                if (notes.isEmpty()) {
                    return;
                }
            }
            List<VolumeMarker> volumeMarkers = flag.hasVolumeMarkers ? msg.volumeMarkers() : null;
            if (!MusicDataResponsePacket.fitsInPayload(id, msg.version(), notes, volumeMarkers)) {
                Mod.LOGGER.warn("Music sheet {} is too large to send back to clients, so it was not saved", id);
                return;
            }
        }

        if (flag.hasId) note.set(Items.SHEET_ID, id);
        if (flag.hasVersion && !signed) note.set(Items.SHEET_VERSION, msg.version());
        if (flag.hasLength && !signed) note.set(Items.SHEET_LENGTH, (int) msg.lengthBeats());
        if (!settingsLocked) {
            if (flag.hasBps) note.set(Items.SHEET_BPS, sanitizeBps(msg.bps()));
            if (flag.hasVolume) note.set(Items.SHEET_VOLUME, sanitizeVolume(msg.volume()));
            if (flag.hasPrevIns) note.set(Items.SHEET_PREV_INSTRUMENT, msg.prevInstrument());
            if (flag.hasPrevInsLocked) note.set(Items.SHEET_PREV_INSTRUMENT_LOCKED, msg.prevInsLocked());
            if (flag.hasHlInterval) note.set(Items.SHEET_HIGHLIGHT_INTERVAL, sanitizeHighlightInterval(msg.highlightInterval()));
        }
        if (signing) {
            note.set(Items.SHEET_TITLE, title.trim());
            note.set(Items.SHEET_AUTHOR, pl.getName().getString());
            note.set(Items.SHEET_GENERATION, 1);
            ItemMusicSheet.updateStackSize(note);
            Triggers.BECOME_MUSICIAN.trigger(pl);
        }
        if (notes != null) {
            List<VolumeMarker> volumeMarkers = flag.hasVolumeMarkers ? msg.volumeMarkers() : null;
            MusicManager.setMusicData(id, note.getOrDefault(Items.SHEET_VERSION, 0), notes, volumeMarkers, server);
            if (note.get(Items.SHEET_BPS) == null) {
                note.set(Items.SHEET_BPS, (byte) 8);
            }
        }
    }

    @Override
    public void receive(MusicUpdatePacket packet, ServerPlayNetworking.Context context) {
        context.server().execute(() -> processMessage(packet, context.player(), context.server()));
    }
}
