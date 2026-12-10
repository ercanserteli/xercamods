package xerca.xercamusic.client;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import xerca.xercamusic.common.NoteEvent;

import static xerca.xercamusic.client.MusicClientTests.check;
import static xerca.xercamusic.client.MusicClientTests.readField;

/**
 * Client gametest for the vibrato envelope of {@link NoteSound}: the delay and fade-in are shares of the
 * note's length, so they stretch with the note instead of lasting a fixed time.
 */
public final class NoteSoundVibratoClientTest implements FabricClientGameTest {
    private static final float BASE_PITCH = 1.0f;
    private static final int RATE_TENTHS_HZ = 50;
    // At 5 Hz with no delay, tick 5 (0.25 s) lands on a sine peak, so the offset there equals the envelope.
    private static final int PEAK_TICK = 5;

    @Override
    public void runTest(ClientGameTestContext context) {
        for (int duration : new int[]{10, 20}) {
            int onset = firstWobbleTick(pitchOffsetsCents(duration, 50, 0));
            check(onset > duration / 2 && onset <= duration / 2 + 2,
                    "Expected a 50% delay to hold a " + duration + "-tick note steady until its midpoint, wobble began at tick " + onset);
        }

        float maxDepth = NoteEvent.MAX_VIBRATO_DEPTH_CENTS;
        for (int duration : new int[]{20, 40}) {
            float offset = pitchOffsetsCents(duration, 0, 100)[PEAK_TICK];
            float expected = maxDepth * PEAK_TICK / duration;
            check(Math.abs(offset - expected) < 0.5f,
                    "Expected a full-note fade-in on a " + duration + "-tick note to reach " + expected + "c at tick " + PEAK_TICK + ", got " + offset);
        }
    }

    private static float[] pitchOffsetsCents(int durationTicks, int delayPercent, int fadePercent) {
        NoteEvent event = new NoteEvent((byte) 60, (short) 0, (byte) 64, (byte) 1);
        event.setVibratoEnabled(true);
        event.setVibratoDepthCents(NoteEvent.MAX_VIBRATO_DEPTH_CENTS);
        event.setVibratoRateTenthsHz(RATE_TENTHS_HZ);
        event.setVibratoDelayPercent(delayPercent);
        event.setVibratoFadePercent(fadePercent);

        NoteSound sound = new NoteSound(SoundEvents.NOTE_BLOCK_HARP.value(), SoundSource.RECORDS, 0, 0, 0, 1.0f, BASE_PITCH, durationTicks);
        sound.applyEffects(event, BASE_PITCH, durationTicks);

        float[] offsets = new float[durationTicks + 1];
        for (int tick = 1; tick <= durationTicks; tick++) {
            sound.tick();
            float pitch = MusicClientTests.<Float>readField(sound, AbstractSoundInstance.class, "pitch");
            offsets[tick] = (float) (1200.0 * Math.log(pitch / BASE_PITCH) / Math.log(2.0));
        }
        return offsets;
    }

    private static int firstWobbleTick(float[] offsetsCents) {
        for (int tick = 1; tick < offsetsCents.length; tick++) {
            if (Math.abs(offsetsCents[tick]) > 0.01f) {
                return tick;
            }
        }
        return -1;
    }
}
