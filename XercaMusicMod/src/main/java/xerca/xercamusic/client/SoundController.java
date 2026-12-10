package xerca.xercamusic.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundSource;
import org.jspecify.annotations.Nullable;
import xerca.xercamusic.common.Mod;
import xerca.xercamusic.common.NoteEvent;
import xerca.xercamusic.common.VolumeMarker;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.tile_entity.TileEntityMusicBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

public class SoundController extends Thread {
    // The song clock looks for a pause this often while it waits for a beat
    private static final long PAUSE_CHECK_MILLIS = 20;
    private static final long PAUSE_CHECK_NANOS = 30_000_000L;
    private final List<NoteEvent> notes;
    private final List<VolumeMarker> volumeMarkers;
    private final IItemInstrument instrument;
    private final byte bps;
    private final int spiritID;
    private final int performerID;
    private final float volume;
    private volatile boolean doStop;
    private volatile double x;
    private volatile double y;
    private volatile double z;
    private @Nullable TileEntityMusicBox musicBox;
    // The level playback started in, since switching levels does not remove the music boxes and spirits of the old one
    private final @Nullable ClientLevel originLevel;
    private int elapsedTicks;
    private long songStartNanos;
    private long nanosPerBeat;
    private long pausedNanos;
    private static final AtomicInteger CONTROLLER_COUNTER = new AtomicInteger();
    // Every note this controller started, so cancelling playback can silence the ones still sounding
    private final List<NoteSound> startedSounds = new ArrayList<>();

    // Tracks sustained notes inside volume markers for dynamic volume updates
    private final List<ActiveSound> activeSounds = new ArrayList<>();

    private record ActiveSound(NoteSound sound, NoteEvent event, VolumeMarker marker, int endBeat) {}

    public SoundController(List<NoteEvent> notes, @Nullable List<VolumeMarker> volumeMarkers, double x, double y, double z, IItemInstrument instrument, byte bps, float volume, int spiritID, int performerID) {
        this.notes = notes;
        this.volumeMarkers = volumeMarkers != null ? volumeMarkers : Collections.emptyList();
        this.x = x;
        this.y = y;
        this.z = z;
        this.instrument = instrument;
        this.bps = bps;
        this.volume = volume;
        this.spiritID = spiritID;
        this.performerID = performerID;
        this.originLevel = Minecraft.getInstance().level;
        setDaemon(true);
        setName("XercaMusic-SoundController-" + CONTROLLER_COUNTER.incrementAndGet());
    }

    public SoundController(List<NoteEvent> notes, @Nullable List<VolumeMarker> volumeMarkers, double x, double y, double z, IItemInstrument instrument, byte bps, float volume, TileEntityMusicBox musicBox, int elapsedTicks) {
        this(notes, volumeMarkers, x, y, z, instrument, bps, volume, -1, -1);
        this.musicBox = musicBox;
        setElapsedTicks(elapsedTicks);
    }

    // Starts the song this far in, so a client that joins a performance hears it in step with the others
    public void setElapsedTicks(int elapsedTicks) {
        this.elapsedTicks = Math.max(0, elapsedTicks);
    }

    private int beatsToTicks(int beats) {
        return Math.max(1, Math.round(beats * 20.0f / bps));
    }

    @Override
    @SuppressWarnings("PMD.UselessPureMethodCall")
    public void run() {
        if (bps == 0) {
            Mod.LOGGER.error("BPS is 0! This should not happen!");
            return;
        }

        nanosPerBeat = Math.round(1_000_000_000.0 / bps);
        long elapsedNanos = elapsedTicks * 50_000_000L;
        int startBeat = (int) (elapsedNanos / nanosPerBeat);
        songStartNanos = System.nanoTime() - elapsedNanos;
        int currentBeat = startBeat;
        int noteIdx = 0;
        int endBeat = 0;
        for (NoteEvent note : notes) {
            endBeat = Math.max(endBeat, note.time + note.length);
            if (note.time < startBeat) {
                noteIdx++;
            }
        }

        Minecraft minecraft = Minecraft.getInstance();
        while (noteIdx < notes.size()) {
            if (doStop) {
                return;
            }

            NoteEvent firstEvent = notes.get(noteIdx);
            while (firstEvent.time > currentBeat) {
                currentBeat++;
                if (!waitForBeat(minecraft, currentBeat)) {
                    return;
                }
            }

            // Collect all notes at this beat into a single batch
            int batchEnd = noteIdx + 1;
            while (batchEnd < notes.size() && notes.get(batchEnd).time == firstEvent.time) {
                batchEnd++;
            }

            playNotes(noteIdx, batchEnd);
            noteIdx = batchEnd;
        }

        // The last notes sound on to their ends, with their volume still following the markers
        while (currentBeat < endBeat) {
            currentBeat++;
            if (!waitForBeat(minecraft, currentBeat)) {
                return;
            }
        }

        // Music over
        if (spiritID >= 0 && minecraft.player != null) {
            minecraft.submit(() -> ModClient.endMusic(spiritID, performerID))
                    .whenComplete((v, t) -> {
                        if (t != null) Mod.LOGGER.error("Failed to end music", t);
                    }).isDone();
        }
    }

    /**
     * Play all notes from index fromIdx (inclusive) to toIdx (exclusive) in a single
     * main-thread submission. Only spawns one particle per batch to reduce overhead.
     */
    @SuppressWarnings("PMD.UselessPureMethodCall")
    private void playNotes(int fromIdx, int toIdx) {
        Minecraft.getInstance().submit(() -> {
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null || level != originLevel || doStop) return;
            // The engine drops a sound once its sample ends, which its own timer does not notice
            SoundManager soundManager = Minecraft.getInstance().getSoundManager();
            synchronized (startedSounds) {
                startedSounds.removeIf(sound -> sound.isStopped() || !soundManager.isActive(sound));
            }

            boolean particleSpawned = false;
            for (int i = fromIdx; i < toIdx; i++) {
                NoteEvent event = notes.get(i);
                if (event.note >= IItemInstrument.MIN_NOTE && event.note <= IItemInstrument.MAX_NOTE) {
                    IItemInstrument.InsSound insSound = instrument.getSound(event.note);
                    if (insSound != null) {
                        // Check if any volume marker fully contains this note
                        float noteVolume = event.floatVolume();
                        VolumeMarker activeMarker = null;
                        for (VolumeMarker marker : volumeMarkers) {
                            if (marker.fullyContains(event.time, event.length, event.note)) {
                                noteVolume = marker.getVolumeAt(event.time);
                                activeMarker = marker;
                                break;  // First matching marker wins
                            }
                        }

                        SoundSource category = musicBox == null ? SoundSource.PLAYERS : SoundSource.RECORDS;
                        NoteSound sound = ModClient.playNoteInRange(insSound.sound(), x, y, z, category, volume * noteVolume, insSound.pitch(), beatsToTicks(event.length));

                        // Spawn at most one particle per beat per controller
                        if (!particleSpawned) {
                            if (musicBox == null) {
                                level.addParticle(ParticleTypes.NOTE, x, y + 2.2D, z, event.note / 24.0D, 0.0D, 0.0D);
                            } else {
                                level.addParticle(ParticleTypes.NOTE, x + 0.5D, y + 2.2D, z + 0.5D, event.note / 24.0D, 0.0D, 0.0D);
                            }
                            particleSpawned = true;
                        }

                        if (sound != null) {
                            sound.applyEffects(event, insSound.pitch(), beatsToTicks(event.length));
                            synchronized (startedSounds) {
                                startedSounds.add(sound);
                            }
                            // Track sustained notes inside volume markers for dynamic volume
                            if (activeMarker != null && event.length > 1) {
                                synchronized (activeSounds) {
                                    activeSounds.add(new ActiveSound(sound, event, activeMarker, event.time + event.length));
                                }
                            }
                        }
                    }
                }
            }
        }).whenComplete((v, t) -> {
            if (t != null) Mod.LOGGER.error("Failed to play notes", t);
        }).isDone();
    }

    @SuppressWarnings("PMD.UselessPureMethodCall")
    private void updateActiveSounds(int currentBeat) {
        if (activeSounds.isEmpty()) return;
        final int beat = currentBeat;
        Minecraft.getInstance().submit(() -> {
            synchronized (activeSounds) {
                Iterator<ActiveSound> it = activeSounds.iterator();
                while (it.hasNext()) {
                    ActiveSound as = it.next();
                    if (beat >= as.endBeat || as.sound.isStopped()) {
                        it.remove();
                    } else {
                        float vol = as.marker.getVolumeAt((short) beat);
                        if (vol >= 0f) {
                            as.sound.setDynamicVolume(volume * vol);
                        }
                    }
                }
            }
        }).whenComplete((v, t) -> {
            if (t != null) Mod.LOGGER.error("Failed to update active sounds", t);
        }).isDone();
    }

    public void setStop() {
        doStop = true;
        synchronized (startedSounds) {
            for (NoteSound sound : startedSounds) {
                if (!sound.isStopped()) {
                    sound.stopSound();
                }
            }
            startedSounds.clear();
        }
    }

    public void setPos(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    // Sleeps until the given beat, holding the song clock still while the game is paused; false once playback should end
    private boolean waitForBeat(Minecraft minecraft, int beat) {
        while (true) {
            if (minecraft.isPaused()) {
                long pauseStart = System.nanoTime();
                while (minecraft.isPaused() && !doStop) {
                    inaccurateSleep(1);
                }
                pausedNanos += System.nanoTime() - pauseStart;
            }
            if (doStop || minecraft.level == null || minecraft.level != originLevel) {
                return false;
            }
            long targetNanos = songStartNanos + beat * nanosPerBeat + pausedNanos;
            if (targetNanos - System.nanoTime() <= PAUSE_CHECK_NANOS) {
                sleepUntil(targetNanos);
                break;
            }
            inaccurateSleep(PAUSE_CHECK_MILLIS);
        }
        updateActiveSounds(beat);
        return !doStop && minecraft.level != null && minecraft.level == originLevel;
    }

    /**
     * Sleep until the specified absolute nanoTime. Uses Thread.sleep for the bulk,
     * LockSupport.parkNanos for the penultimate millisecond, and hot-spin for the
     * final ~1ms to achieve precise timing without cumulative drift.
     */
    private void sleepUntil(long targetNanos) {
        long remaining = targetNanos - System.nanoTime();
        if (remaining <= 0) return;

        // Sleep the bulk of the time using Thread.sleep
        long remainingMs = remaining / 1_000_000L;
        if (remainingMs > 8) {
            try {
                sleep(remainingMs - 8);
            } catch (InterruptedException e) {
                Mod.LOGGER.warn("Interrupted while sleeping", e);
                currentThread().interrupt();
            }
        }

        // Park in small increments instead of hot spinning (much lower CPU usage)
        while (System.nanoTime() < targetNanos - 1_000_000L) {
            LockSupport.parkNanos(500_000L); // 0.5ms park
        }

        // Hot spin only the final ~1ms for precise timing
        while (System.nanoTime() < targetNanos) {
            onSpinWait();
        }
    }

    private void inaccurateSleep(long millis) {
        if (millis == 0) return;
        try {
            sleep(millis);
        } catch (InterruptedException e) {
            Mod.LOGGER.warn("Interrupted while sleeping", e);
            currentThread().interrupt();
        }
    }
}
