package xerca.xercacourt.tests;

import net.minecraft.sounds.SoundEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class SoundRecorder {
    private static final List<SoundEvent> PLAYED = Collections.synchronizedList(new ArrayList<>());

    private SoundRecorder() {
    }

    public static void record(SoundEvent sound) {
        PLAYED.add(sound);
    }

    public static void clear() {
        PLAYED.clear();
    }

    public static boolean played(SoundEvent sound) {
        return PLAYED.contains(sound);
    }
}
