package xerca.xercamusic.client;

/**
 * Scientific pitch names for note ids, where id 0 is A0.
 */
final class NoteNames {
    private static final String[] PITCH_CLASSES = {"A", "A#", "B", "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#"};
    // Octave numbers change at C, three semitones above the A that note ids start from.
    private static final int FIRST_C_PITCH_CLASS = 3;

    private NoteNames() {
    }

    static String pitchClass(int noteId) {
        return PITCH_CLASSES[Math.floorMod(noteId, 12)];
    }

    static int octave(int noteId) {
        return Math.floorDiv(noteId, 12) + (Math.floorMod(noteId, 12) < FIRST_C_PITCH_CLASS ? 0 : 1);
    }

    static String name(int noteId) {
        return pitchClass(noteId) + octave(noteId);
    }
}
