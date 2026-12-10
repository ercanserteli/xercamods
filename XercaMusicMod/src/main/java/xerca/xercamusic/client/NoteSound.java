package xerca.xercamusic.client;

import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import org.jspecify.annotations.Nullable;
import xerca.xercamusic.common.NoteEvent;

public class NoteSound extends AbstractSoundInstance implements TickableSoundInstance {
    // Wider than the engine's usual pitch range, so a glissando reaches targets more than an octave from its sample
    // Eight octaves either way, so a slide from any sample reaches every note an instrument can play
    public static final float MIN_PITCH = 1.0f / 256.0f;
    public static final float MAX_PITCH = 256.0f;
    private static final float[] FADE_VOLUMES = {0.0f, 0.02f, 0.12f, 0.3f};
    private static final float TICKS_PER_SECOND = 20.0f;
    private final float originalVolume;
    private final float originalPitch;
    private float dynamicVolume = -1f;  // -1 means no dynamic override

    private boolean donePlaying;
    private int remainingTicks = -1;

    // Glissando (pitch slide) - supports multi-point
    private float @Nullable [] pitchWaypoints;   // null means no glissando; array of target pitches for each segment
    private float @Nullable [] waypointPositions; // null = evenly spaced; values 0.0-1.0 indicating when each waypoint is reached
    private int glissandoTotalTicks;
    private int glissandoTicksElapsed;

    // Vibrato (pitch wobble)
    private float vibratoDepthSemitones;
    private float vibratoRateHz;
    private float vibratoDelaySeconds;
    private float vibratoFadeSeconds;
    private int vibratoTicksElapsed;

    NoteSound(SoundEvent soundEvent, SoundSource category, float x, float y, float z, float volume, float pitch, int lengthTicks) {
        super(soundEvent, category, RandomSource.create());
        this.originalVolume = volume;
        this.volume = volume;
        this.originalPitch = pitch;
        this.pitch = pitch;
        this.x = x;
        this.y = y;
        this.z = z;
        this.looping = false;
        this.attenuation = Attenuation.LINEAR;
        if (lengthTicks > 0) {
            this.remainingTicks = lengthTicks + 3;
        }
    }

    public void stopSound() {
        remainingTicks = 3;
    }

    /**
     * Update the volume dynamically (e.g., for crescendo/decrescendo).
     * Stored separately so tick() can apply it properly alongside fade-out.
     */
    public void setDynamicVolume(float newVolume) {
        this.dynamicVolume = newVolume;
    }

    /**
     * Enable multi-point glissando with custom timing positions.
     * @param targetPitches array of target pitches for each waypoint
     * @param positions     parallel array of fractional positions (0.0-1.0) when each waypoint is reached; null = evenly spaced
     * @param durationTicks total glissando duration
     */
    public void setGlissando(float[] targetPitches, float @Nullable [] positions, int durationTicks) {
        this.pitchWaypoints = targetPitches;
        this.waypointPositions = (positions != null && positions.length == targetPitches.length) ? positions : null;
        this.glissandoTotalTicks = Math.max(1, durationTicks);
        this.glissandoTicksElapsed = 0;
    }

    /**
     * Enable vibrato around the note's current base pitch. If glissando is also enabled,
     * the wobble follows the moving glissando pitch.
     */
    public void setVibrato(float depthSemitones, float rateHz, float delaySeconds, float fadeInSeconds) {
        this.vibratoDepthSemitones = Math.max(0.0f, depthSemitones);
        this.vibratoRateHz = Math.max(0.0f, rateHz);
        this.vibratoDelaySeconds = Math.max(0.0f, delaySeconds);
        this.vibratoFadeSeconds = Math.max(0.0f, fadeInSeconds);
        this.vibratoTicksElapsed = 0;
    }

    /**
     * Apply the pitch effects described by {@code event} (glissando and/or vibrato) to this sound.
     *
     * @param basePitch     the unmodified pitch of the sample the note is played from
     * @param durationTicks how long the note lasts, used to pace the glissando and the vibrato envelope
     */
    void applyEffects(NoteEvent event, float basePitch, int durationTicks) {
        if (event.hasGlissando()) {
            byte[] waypoints = event.getEffectiveWaypoints();
            if (waypoints != null && waypoints.length > 0) {
                float[] pitchWaypoints = new float[waypoints.length];
                for (int i = 0; i < waypoints.length; i++) {
                    pitchWaypoints[i] = basePitch * (float) Math.pow(2.0, waypoints[i] / 12.0);
                }

                byte[] encodedPositions = event.getEffectivePositions();
                float[] positions = null;
                if (encodedPositions != null && encodedPositions.length == waypoints.length) {
                    positions = new float[encodedPositions.length];
                    for (int i = 0; i < encodedPositions.length; i++) {
                        positions[i] = (encodedPositions[i] & 0xFF) / 100.0f;
                    }
                }
                setGlissando(pitchWaypoints, positions, durationTicks);
            }
        }

        if (event.hasVibrato()) {
            float durationSeconds = durationTicks / TICKS_PER_SECOND;
            setVibrato(
                    event.vibratoDepthSemitones(),
                    event.vibratoRateHz(),
                    event.vibratoDelayPercent() / 100.0f * durationSeconds,
                    event.vibratoFadePercent() / 100.0f * durationSeconds
            );
        }
    }

    // A note under a crescendo can start at zero volume, so it needs its channel before it becomes audible
    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public boolean isStopped() {
        return this.donePlaying;
    }

    @Override
    public void tick() {
        if (remainingTicks == 0) {
            donePlaying = true;
            remainingTicks = -1;
        }
        if(remainingTicks > 0){
            float baseVolume = dynamicVolume >= 0f ? dynamicVolume : originalVolume;
            volume = baseVolume * (remainingTicks >= FADE_VOLUMES.length ? 1 : FADE_VOLUMES[remainingTicks]);
            remainingTicks--;
        } else if(dynamicVolume >= 0f) {
            // No length timer, but dynamic volume is set, therefore we should apply it
            volume = dynamicVolume;
        }

        float basePitch = updateGlissandoPitch();
        this.pitch = applyVibrato(basePitch);
    }

    private float updateGlissandoPitch() {
        if (pitchWaypoints == null || pitchWaypoints.length == 0) {
            return originalPitch;
        }

        if (glissandoTicksElapsed < glissandoTotalTicks) {
            glissandoTicksElapsed++;
        }

        float progress = Math.min(1.0f, (float) glissandoTicksElapsed / (float) glissandoTotalTicks);
        int numWaypoints = pitchWaypoints.length;
            int segIdx;
            float localProgress;

            if (waypointPositions != null && waypointPositions.length == numWaypoints) {
                // Long notes can round their last waypoints to the same position, so the end of the slide always lands on the last one
                if (progress >= waypointPositions[numWaypoints - 1]) {
                    return pitchWaypoints[numWaypoints - 1];
                }

                segIdx = 0;
                for (int i = 0; i < numWaypoints; i++) {
                    if (progress <= waypointPositions[i]) {
                        segIdx = i;
                        break;
                    }
                }
                float segStart = segIdx == 0 ? 0.0f : waypointPositions[segIdx - 1];
                float segEnd = waypointPositions[segIdx];
                float segLen = segEnd - segStart;
                localProgress = segLen > 0.0001f
                        ? Math.max(0.0f, Math.min((progress - segStart) / segLen, 1.0f))
                        : 1.0f;
            } else {
                float scaledProgress = progress * numWaypoints;
                segIdx = Math.min((int)scaledProgress, numWaypoints - 1);
                localProgress = segIdx == numWaypoints - 1
                        ? Math.min(scaledProgress - segIdx, 1.0f)
                        : scaledProgress - segIdx;
            }

            float fromPitch = segIdx == 0 ? originalPitch : pitchWaypoints[segIdx - 1];
            float toPitch = pitchWaypoints[segIdx];
            if (Math.abs(fromPitch - toPitch) < 0.0001f) {
                return toPitch;
            }
        return fromPitch * (float) Math.pow(toPitch / fromPitch, localProgress);
    }

    private float applyVibrato(float basePitch) {
        if (vibratoDepthSemitones <= 0.0f || vibratoRateHz <= 0.0f) {
            return basePitch;
        }

        vibratoTicksElapsed++;
        float noteAgeSeconds = vibratoTicksElapsed / TICKS_PER_SECOND;
        if (noteAgeSeconds < vibratoDelaySeconds) {
            return basePitch;
        }

        float offsetSemitones = vibratoOffset(vibratoDepthSemitones, vibratoRateHz,
                vibratoDelaySeconds, vibratoFadeSeconds, noteAgeSeconds);
        return basePitch * (float) Math.pow(2.0, offsetSemitones / 12.0);
    }

    /**
     * Vibrato pitch offset at {@code noteAgeSeconds} into a note, in the same unit as {@code depth}.
     * Holds at zero through the delay, then grows to full depth over the fade-in.
     */
    static float vibratoOffset(float depth, float rateHz, float delaySeconds, float fadeSeconds, float noteAgeSeconds) {
        if (noteAgeSeconds < delaySeconds) {
            return 0.0f;
        }
        float vibratoAgeSeconds = noteAgeSeconds - delaySeconds;
        float fade = fadeSeconds <= 0.0f
                ? 1.0f
                : Math.min(1.0f, vibratoAgeSeconds / fadeSeconds);
        return depth * fade * (float) Math.sin(2.0 * Math.PI * rateHz * vibratoAgeSeconds);
    }
}
