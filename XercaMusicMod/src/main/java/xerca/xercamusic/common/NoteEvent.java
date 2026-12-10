package xerca.xercamusic.common;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;
import xerca.xercamusic.common.item.IItemInstrument;

import java.io.Serial;
import java.io.Serializable;
import java.util.Comparator;
import java.util.List;

import static xerca.xercamusic.common.item.ItemMusicSheet.KEY_NOTES;

public class NoteEvent implements Serializable {
    // Articulation flags (bit flags)
    public static final byte FLAG_NONE = 0;
    public static final byte FLAG_GLISSANDO = 1;    // Smooth pitch slide to target note
    public static final byte FLAG_VIBRATO = 1 << 1; // Periodic pitch modulation around the note
    public static final byte DEFAULT_VIBRATO_DEPTH_CENTS = 25;
    public static final byte DEFAULT_VIBRATO_RATE_TENTHS_HZ = 50;
    public static final byte DEFAULT_VIBRATO_DELAY_PERCENT = 20;
    public static final byte DEFAULT_VIBRATO_FADE_PERCENT = 40;
    public static final int MIN_VIBRATO_DEPTH_CENTS = 5;
    public static final int MAX_VIBRATO_DEPTH_CENTS = 100;
    public static final int MIN_VIBRATO_RATE_TENTHS_HZ = 20;
    public static final int MAX_VIBRATO_RATE_TENTHS_HZ = 80;
    public static final int MAX_VIBRATO_ENVELOPE_PERCENT = 100;
    public static final int VIBRATO_BUFFER_BYTES = 4;
    // The buffer encoding stores the waypoint count in 7 bits
    public static final int MAX_GLISSANDO_WAYPOINTS = 0x7F;
    @Serial
    private static final long serialVersionUID = 1L;

    public byte note;
    public short time;
    public byte volume;
    public byte length;
    public byte flags;              // Articulation flags (see FLAG_* constants)
    public byte glissandoInterval;  // Signed semitones to slide for glissando (+up, -down); used for single-point
    public byte @Nullable [] glissandoWaypoints; // Multi-point glissando: array of semitone offsets. null = use glissandoInterval
    public byte @Nullable [] glissandoWaypointPositions; // Parallel to glissandoWaypoints: beat position as % of note length (1-100). null = evenly spaced.
    private byte vibratoDepthCents;
    private byte vibratoRateTenthsHz;
    private byte vibratoDelayPercent;
    private byte vibratoFadePercent;

    public NoteEvent(byte note, short time, byte volume, byte length) {
        this(note, time, volume, length, FLAG_NONE, (byte) 0);
    }

    public NoteEvent(byte note, short time, byte volume, byte length, byte flags, byte glissandoInterval) {
        this.note = note;
        this.time = time;
        this.volume = volume;
        this.length = length;
        this.flags = flags;
        this.glissandoInterval = glissandoInterval;
        this.glissandoWaypoints = null;
        this.glissandoWaypointPositions = null;
        resetVibratoSettings();
    }

    public NoteEvent() {
        resetVibratoSettings();
    }

    public NoteEvent(NoteEvent noteEvent) {
        this.note = noteEvent.note;
        this.time = noteEvent.time;
        this.volume = noteEvent.volume;
        this.length = noteEvent.length;
        this.flags = noteEvent.flags;
        this.glissandoInterval = noteEvent.glissandoInterval;
        this.glissandoWaypoints = noteEvent.glissandoWaypoints != null
                ? noteEvent.glissandoWaypoints.clone()
                : null;
        this.glissandoWaypointPositions = noteEvent.glissandoWaypointPositions != null
                ? noteEvent.glissandoWaypointPositions.clone()
                : null;
        this.vibratoDepthCents = noteEvent.vibratoDepthCents;
        this.vibratoRateTenthsHz = noteEvent.vibratoRateTenthsHz;
        this.vibratoDelayPercent = noteEvent.vibratoDelayPercent;
        this.vibratoFadePercent = noteEvent.vibratoFadePercent;
    }

    public static NoteEvent fromNBT(CompoundTag tag) {
        NoteEvent noteEvent = new NoteEvent();
        noteEvent.deserializeNBT(tag);
        return noteEvent;
    }

    public static NoteEvent fromBuffer(FriendlyByteBuf buf) {
        NoteEvent noteEvent = new NoteEvent();
        noteEvent.decodeFromBuffer(buf);
        return noteEvent;
    }

    public static void fillArrayFromNBT(List<NoteEvent> noteEvents, CompoundTag tag) {
        ListTag notesTag = tag.getListOrEmpty(KEY_NOTES);
        for (int i = 0; i < notesTag.size(); i++) {
            noteEvents.add(fromNBT(notesTag.getCompoundOrEmpty(i)));
        }
        sortNotes(noteEvents);
        removeDuplicates(noteEvents);
    }

    public static void fillArrayFromNBT(List<NoteEvent> noteEvents, ValueInput input) {
        for (CompoundTag noteTag : input.listOrEmpty(KEY_NOTES, CompoundTag.CODEC)) {
            noteEvents.add(fromNBT(noteTag));
        }
        sortNotes(noteEvents);
        removeDuplicates(noteEvents);
    }

    public static void sortNotes(List<NoteEvent> notes) {
        notes.sort(Comparator.comparingInt(NoteEvent::startTime));
    }

    public static void removeDuplicates(List<NoteEvent> notes) {
        if (notes.isEmpty()) {
            return;
        }

        short currentTime = notes.getFirst().time;
        long seenLo = 0L; // 0..63
        long seenHi = 0L; // 64..127

        int i = 0;
        while (i < notes.size()) {  // NOSONAR
            NoteEvent e = notes.get(i);

            if (e.note < IItemInstrument.MIN_NOTE || e.note > IItemInstrument.MAX_NOTE) {
                // invalid note
                notes.remove(i);
                continue;
            }

            // new time group -> reset bitsets
            if (e.time != currentTime) {
                currentTime = e.time;
                seenLo = 0L;
                seenHi = 0L;
            }

            int note = e.note & 0xFF;
            if (note < 64) {
                long bit = 1L << note;
                if ((seenLo & bit) != 0L) {
                    // duplicate found
                    notes.remove(i);
                    continue;
                }
                seenLo |= bit;
            } else {
                long bit = 1L << (note - 64);
                if ((seenHi & bit) != 0L) {
                    // duplicate found
                    notes.remove(i);
                    continue;
                }
                seenHi |= bit;
            }

            i++;
        }
    }

    public static void fillNBTFromArray(List<NoteEvent> noteEvents, CompoundTag tag) {
        ListTag noteList = new ListTag();
        for (NoteEvent event : noteEvents) {
            noteList.add(event.serializeNBT());
        }
        tag.put(KEY_NOTES, noteList);
    }

    public static void fillNBTFromArray(List<NoteEvent> noteEvents, ValueOutput output) {
        ValueOutput.TypedOutputList<CompoundTag> noteList = output.list(KEY_NOTES, CompoundTag.CODEC);
        for (NoteEvent event : noteEvents) {
            noteList.add(event.serializeNBT());
        }
    }

    public short endTime() {
        return (short) (time + length - 1);
    }

    public short startTime() {
        return time;
    }

    public boolean hasGlissando() {
        return (flags & FLAG_GLISSANDO) != 0;
    }

    public boolean hasVibrato() {
        return (flags & FLAG_VIBRATO) != 0;
    }

    public void setVibratoEnabled(boolean enabled) {
        if (enabled) {
            flags |= FLAG_VIBRATO;
            sanitizeVibratoSettings();
        } else {
            flags &= ~FLAG_VIBRATO;
        }
    }

    // Gives this note the vibrato of source, on or off, along with all its settings
    public void copyVibratoFrom(NoteEvent source) {
        flags = (byte) ((flags & ~FLAG_VIBRATO) | (source.flags & FLAG_VIBRATO));
        vibratoDepthCents = source.vibratoDepthCents;
        vibratoRateTenthsHz = source.vibratoRateTenthsHz;
        vibratoDelayPercent = source.vibratoDelayPercent;
        vibratoFadePercent = source.vibratoFadePercent;
    }

    public void setVibratoDepthCents(int cents) {
        vibratoDepthCents = (byte) Math.max(MIN_VIBRATO_DEPTH_CENTS, Math.min(MAX_VIBRATO_DEPTH_CENTS, cents));
    }

    public void setVibratoRateTenthsHz(int tenthsHz) {
        vibratoRateTenthsHz = (byte) Math.max(MIN_VIBRATO_RATE_TENTHS_HZ, Math.min(MAX_VIBRATO_RATE_TENTHS_HZ, tenthsHz));
    }

    public void setVibratoDelayPercent(int percent) {
        vibratoDelayPercent = (byte) Math.max(0, Math.min(MAX_VIBRATO_ENVELOPE_PERCENT, percent));
    }

    public void setVibratoFadePercent(int percent) {
        vibratoFadePercent = (byte) Math.max(0, Math.min(MAX_VIBRATO_ENVELOPE_PERCENT, percent));
    }

    public float vibratoDepthSemitones() {
        return (vibratoDepthCents & 0xFF) / 100.0f;
    }

    public int vibratoDepthCents() {
        return vibratoDepthCents & 0xFF;
    }

    public float vibratoRateHz() {
        return (vibratoRateTenthsHz & 0xFF) / 10.0f;
    }

    // Share of the note's length that stays steady before the vibrato starts
    public int vibratoDelayPercent() {
        return vibratoDelayPercent & 0xFF;
    }

    // Share of the note's length the vibrato takes to grow to full depth after the delay
    public int vibratoFadePercent() {
        return vibratoFadePercent & 0xFF;
    }

    private void resetVibratoSettings() {
        vibratoDepthCents = DEFAULT_VIBRATO_DEPTH_CENTS;
        vibratoRateTenthsHz = DEFAULT_VIBRATO_RATE_TENTHS_HZ;
        vibratoDelayPercent = DEFAULT_VIBRATO_DELAY_PERCENT;
        vibratoFadePercent = DEFAULT_VIBRATO_FADE_PERCENT;
    }

    private void sanitizeVibratoSettings() {
        int depth = vibratoDepthCents & 0xFF;
        int rate = vibratoRateTenthsHz & 0xFF;
        int delay = vibratoDelayPercent & 0xFF;
        int fade = vibratoFadePercent & 0xFF;
        setVibratoDepthCents(depth == 0 ? DEFAULT_VIBRATO_DEPTH_CENTS : depth);
        setVibratoRateTenthsHz(rate == 0 ? DEFAULT_VIBRATO_RATE_TENTHS_HZ : rate);
        setVibratoDelayPercent(delay);
        setVibratoFadePercent(fade);
    }

    public void setGlissando(boolean enabled, byte interval) {
        if (enabled) {
            flags |= FLAG_GLISSANDO;
            glissandoInterval = interval;
        } else {
            flags &= ~FLAG_GLISSANDO;
            glissandoInterval = 0;
        }
        glissandoWaypoints = null; // Clear multi-point
        glissandoWaypointPositions = null;
    }

    /**
     * Set multi-point glissando with optional custom timing positions.
     * @param waypoints  semitone offsets from the note; null to clear
     * @param positions  parallel array of beat positions as % of note length (1-100); null = evenly spaced
     */
    public void setGlissandoWaypoints(byte @Nullable [] waypoints, byte @Nullable [] positions) {
        if (waypoints != null && waypoints.length > 0) {
            flags |= FLAG_GLISSANDO;
            glissandoWaypoints = waypoints;
            glissandoInterval = waypoints[waypoints.length - 1]; // Last waypoint for compat
            glissandoWaypointPositions = (positions != null && positions.length == waypoints.length) ? positions : null;
        } else {
            flags &= ~FLAG_GLISSANDO;
            glissandoInterval = 0;
            glissandoWaypoints = null;
            glissandoWaypointPositions = null;
        }
    }

    /**
     * Returns the effective waypoints for glissando playback.
     * If multi-point waypoints exist, returns those; otherwise wraps glissandoInterval in a single-element array.
     * Returns null if no glissando.
     */
    public byte @Nullable [] getEffectiveWaypoints() {
        if (glissandoWaypoints != null && glissandoWaypoints.length > 0) {
            return glissandoWaypoints;
        }
        if (hasGlissando() && glissandoInterval != 0) {
            return new byte[] { glissandoInterval };
        }
        return null;
    }

    /**
     * Returns the waypoint position fractions (1-100) if custom positioned, or null for even distribution.
     * Only meaningful when glissandoWaypoints is non-null.
     */
    public byte @Nullable [] getEffectivePositions() {
        if (glissandoWaypointPositions != null && glissandoWaypoints != null
                && glissandoWaypointPositions.length == glissandoWaypoints.length) {
            return glissandoWaypointPositions;
        }
        return null;
    }

    public CompoundTag serializeNBT() {
        CompoundTag tag = new CompoundTag();
        tag.putByte("n", note);
        tag.putShort("d", time);
        tag.putByte("v", volume);
        tag.putByte("l", length);
        // Only save flags and glissandoInterval if they have non-default values (backwards compatibility)
        if (flags != FLAG_NONE) {
            tag.putByte("f", flags);
        }
        if (glissandoWaypoints != null && glissandoWaypoints.length > 0) {
            tag.putByteArray("gw", glissandoWaypoints);
            if (glissandoWaypointPositions != null && glissandoWaypointPositions.length == glissandoWaypoints.length) {
                tag.putByteArray("gp", glissandoWaypointPositions);
            }
        } else if (glissandoInterval != 0) {
            tag.putByte("ti", glissandoInterval);
        }
        if (hasVibrato()) {
            tag.putByte("vd", vibratoDepthCents);
            tag.putByte("vr", vibratoRateTenthsHz);
            tag.putByte("vy", vibratoDelayPercent);
            tag.putByte("vf", vibratoFadePercent);
        }
        return tag;
    }

    public void deserializeNBT(CompoundTag tag) {
        this.note = tag.getByteOr("n", (byte) 0);
        this.time = tag.getShortOr("d", (short) 0);
        this.volume = tag.getByteOr("v", (byte) 0);
        this.length = tag.getByteOr("l", (byte) 0);
        // Load flags and glissandoInterval with defaults for backwards compatibility
        this.flags = tag.getByteOr("f", FLAG_NONE);
        byte[] gw = tag.getByteArray("gw").orElse(null);
        if (gw != null) {
            this.glissandoWaypoints = gw;
            this.glissandoInterval = gw.length > 0 ? gw[gw.length - 1] : 0;
            byte[] gp = tag.getByteArray("gp").orElse(null);
            this.glissandoWaypointPositions = (gp != null && gp.length == gw.length) ? gp : null;
        } else {
            this.glissandoInterval = tag.getByteOr("ti", (byte) 0);
            this.glissandoWaypoints = null;
            this.glissandoWaypointPositions = null;
        }
        resetVibratoSettings();
        if (hasVibrato()) {
            this.vibratoDepthCents = tag.getByteOr("vd", this.vibratoDepthCents);
            this.vibratoRateTenthsHz = tag.getByteOr("vr", this.vibratoRateTenthsHz);
            this.vibratoDelayPercent = tag.getByteOr("vy", this.vibratoDelayPercent);
            this.vibratoFadePercent = tag.getByteOr("vf", this.vibratoFadePercent);
            sanitizeVibratoSettings();
        }
    }

    public void encodeToBuffer(FriendlyByteBuf buf) {
        buf.writeByte(note);
        buf.writeShort(time);
        buf.writeByte(volume);
        buf.writeByte(length);
        buf.writeByte(flags);
        // Write waypoints: count followed by bytes
        byte[] wps = getEffectiveWaypoints();
        byte[] pos = getEffectivePositions();
        boolean hasPositions = pos != null && wps != null && pos.length == wps.length;
        // Encode count with high bit indicating positions are present
        int wpCount = wps != null ? wps.length : 0;
        buf.writeByte(hasPositions ? (wpCount | 0x80) : wpCount);
        if (wps != null) {
            for (byte wp : wps) {
                buf.writeByte(wp);
            }
        }
        if (hasPositions) {
            for (byte p : pos) {
                buf.writeByte(p);
            }
        }
        if (hasVibrato()) {
            buf.writeByte(vibratoDepthCents);
            buf.writeByte(vibratoRateTenthsHz);
            buf.writeByte(vibratoDelayPercent);
            buf.writeByte(vibratoFadePercent);
        }
    }

    public void decodeFromBuffer(FriendlyByteBuf buf) {
        this.note = buf.readByte();
        this.time = buf.readShort();
        this.volume = buf.readByte();
        this.length = buf.readByte();
        this.flags = buf.readByte();
        int rawCount = buf.readByte() & 0xFF;
        boolean hasPositions = (rawCount & 0x80) != 0;
        int wpCount = rawCount & 0x7F;
        if (wpCount > 0) {
            this.glissandoWaypoints = new byte[wpCount];
            for (int i = 0; i < wpCount; i++) {
                this.glissandoWaypoints[i] = buf.readByte();
            }
            this.glissandoInterval = this.glissandoWaypoints[wpCount - 1];
            if (hasPositions) {
                this.glissandoWaypointPositions = new byte[wpCount];
                for (int i = 0; i < wpCount; i++) {
                    this.glissandoWaypointPositions[i] = buf.readByte();
                }
            } else {
                this.glissandoWaypointPositions = null;
            }
        } else {
            this.glissandoWaypoints = null;
            this.glissandoInterval = 0;
            this.glissandoWaypointPositions = null;
        }
        resetVibratoSettings();
        if (hasVibrato()) {
            decodeVibratoFromBuffer(buf);
        }
    }

    // Reads the VIBRATO_BUFFER_BYTES trailing bytes written by encodeToBuffer for vibrato notes
    void decodeVibratoFromBuffer(FriendlyByteBuf buf) {
        this.vibratoDepthCents = buf.readByte();
        this.vibratoRateTenthsHz = buf.readByte();
        this.vibratoDelayPercent = buf.readByte();
        this.vibratoFadePercent = buf.readByte();
        sanitizeVibratoSettings();
    }

    public float floatVolume() {
        return volume/127.0f;
    }

}
