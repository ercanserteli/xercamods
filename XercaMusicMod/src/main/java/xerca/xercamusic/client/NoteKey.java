package xerca.xercamusic.client;

import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import xerca.xercamusic.common.item.IItemInstrument;

import java.util.ArrayList;
import java.util.List;

// A key playing the note some semitones above the lowest one a GUI's keys reach, bound apart for the sheet and the instrument
record NoteKey(String gui, int semitone, ControlBinding defaultBinding) implements Bindable {
    static final int OCTAVE = 12;
    // Keys hold their place on the keyboard whatever the layout, so these rows are the same physical keys everywhere
    private static final int[] NUMBER_ROW = {GLFW.GLFW_KEY_1, GLFW.GLFW_KEY_2, GLFW.GLFW_KEY_3, GLFW.GLFW_KEY_4, GLFW.GLFW_KEY_5,
            GLFW.GLFW_KEY_6, GLFW.GLFW_KEY_7, GLFW.GLFW_KEY_8, GLFW.GLFW_KEY_9, GLFW.GLFW_KEY_0, GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_EQUAL};
    private static final int[] LETTER_ROW = {GLFW.GLFW_KEY_Q, GLFW.GLFW_KEY_W, GLFW.GLFW_KEY_E, GLFW.GLFW_KEY_R, GLFW.GLFW_KEY_T,
            GLFW.GLFW_KEY_Y, GLFW.GLFW_KEY_U, GLFW.GLFW_KEY_I, GLFW.GLFW_KEY_O, GLFW.GLFW_KEY_P, GLFW.GLFW_KEY_LEFT_BRACKET, GLFW.GLFW_KEY_RIGHT_BRACKET};
    // The sheet types one octave on the letter row
    static final List<NoteKey> SHEET = octaves("sheet", new int[][]{LETTER_ROW}, 0, OCTAVE);
    // The instrument plays four octaves: the number row, the letter row, then both again with Shift; keys for its other four start unbound
    static final List<NoteKey> INSTRUMENT = octaves("instrument", new int[][]{NUMBER_ROW, LETTER_ROW}, GLFW.GLFW_MOD_SHIFT, IItemInstrument.TOTAL_NOTES);

    private static List<NoteKey> octaves(String gui, int[][] rows, int upperModifiers, int count) {
        List<NoteKey> keys = new ArrayList<>();
        int[] modifiers = upperModifiers == 0 ? new int[]{0} : new int[]{0, upperModifiers};
        for (int modifier : modifiers) {
            for (int[] row : rows) {
                for (int keyCode : row) {
                    keys.add(new NoteKey(gui, keys.size(), ControlBinding.key(keyCode, modifier)));
                }
            }
        }
        while (keys.size() < count) {
            keys.add(new NoteKey(gui, keys.size(), ControlBinding.UNBOUND));
        }
        return List.copyOf(keys);
    }

    // Whether any of the keys of the octave so many above the first is bound
    static boolean anyBound(List<NoteKey> keys, int octave) {
        return keys.subList(octave * OCTAVE, (octave + 1) * OCTAVE).stream().anyMatch(key -> !key.binding().isUnbound());
    }

    // The semitone of the first of the keys bound to the key with exactly these modifiers, or -1 if none is
    static int find(List<NoteKey> keys, int keyCode, int scanCode, int modifiers) {
        for (NoteKey key : keys) {
            if (key.matchesKey(keyCode, scanCode, modifiers)) {
                return key.semitone;
            }
        }
        return -1;
    }

    @Override
    public String id() {
        return gui + "_note_" + semitone;
    }

    @Override
    public Component category() {
        return Component.translatable("note.controls." + gui + "Notes", semitone / OCTAVE);
    }

    // Both GUIs start their keys on an A, as note ids do
    @Override
    public Component label() {
        return Component.literal(NoteNames.pitchClass(semitone));
    }

    @Override
    public boolean isDrag() {
        return false;
    }
}
