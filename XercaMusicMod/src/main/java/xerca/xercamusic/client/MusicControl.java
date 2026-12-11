package xerca.xercamusic.client;

import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

// The rebindable controls of the music sheet and instrument GUIs; drags only take a mouse button and modifiers
enum MusicControl implements Bindable {
    EDIT_NOTES("mouse", ControlBinding.mouse(GLFW.GLFW_MOUSE_BUTTON_LEFT, 0)),
    COPY_NOTE("mouse", ControlBinding.mouse(GLFW.GLFW_MOUSE_BUTTON_LEFT, GLFW.GLFW_MOD_ALT)),
    RECT_SELECT("mouse", ControlBinding.mouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT, 0)),
    RANGE_SELECT("mouse", ControlBinding.mouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT, GLFW.GLFW_MOD_SHIFT)),
    PAN("mouse", ControlBinding.mouse(GLFW.GLFW_MOUSE_BUTTON_MIDDLE, 0)),
    CURSOR_LEFT("navigation", ControlBinding.key(GLFW.GLFW_KEY_LEFT)),
    CURSOR_RIGHT("navigation", ControlBinding.key(GLFW.GLFW_KEY_RIGHT)),
    OCTAVE_DOWN("navigation", ControlBinding.key(GLFW.GLFW_KEY_A)),
    OCTAVE_UP("navigation", ControlBinding.key(GLFW.GLFW_KEY_S)),
    PREVIEW("playback", ControlBinding.key(GLFW.GLFW_KEY_ENTER)),
    RECORD("playback", ControlBinding.key(GLFW.GLFW_KEY_X)),
    INSERT_SPACE("editing", ControlBinding.key(GLFW.GLFW_KEY_SPACE)),
    DELETE("editing", ControlBinding.key(GLFW.GLFW_KEY_DELETE)),
    BACKSPACE("editing", ControlBinding.key(GLFW.GLFW_KEY_BACKSPACE)),
    SEMITONE_DOWN("editing", ControlBinding.key(GLFW.GLFW_KEY_D)),
    SEMITONE_UP("editing", ControlBinding.key(GLFW.GLFW_KEY_F)),
    SELECT_ALL("editing", ControlBinding.key(GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL)),
    COPY("editing", ControlBinding.key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL)),
    PASTE("editing", ControlBinding.key(GLFW.GLFW_KEY_V, GLFW.GLFW_MOD_CONTROL)),
    PASTE_OVERLAY("editing", ControlBinding.key(GLFW.GLFW_KEY_V, GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_SHIFT)),
    UNDO("editing", ControlBinding.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL)),
    REDO("editing", ControlBinding.key(GLFW.GLFW_KEY_Y, GLFW.GLFW_MOD_CONTROL)),
    REDO_ALT("editing", ControlBinding.key(GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_SHIFT)),
    CRESCENDO("effects", ControlBinding.mouse(GLFW.GLFW_MOUSE_BUTTON_LEFT, GLFW.GLFW_MOD_SHIFT)),
    DECRESCENDO("effects", ControlBinding.mouse(GLFW.GLFW_MOUSE_BUTTON_LEFT, GLFW.GLFW_MOD_CONTROL)),
    GLISSANDO("effects", ControlBinding.key(GLFW.GLFW_KEY_G)),
    HELP("misc", ControlBinding.key(GLFW.GLFW_KEY_H)),
    HELP_ALT("misc", ControlBinding.key(GLFW.GLFW_KEY_F1)),
    INSTRUMENT_OCTAVE_DOWN("navigation", ControlBinding.key(GLFW.GLFW_KEY_A)),
    INSTRUMENT_OCTAVE_UP("navigation", ControlBinding.key(GLFW.GLFW_KEY_S));

    // The mouse buttons a drag can be bound to: left, right and middle
    static final int DRAG_BUTTONS = 3;
    // The instrument GUI's own controls, bound apart from the sheet's so the two GUIs can use different keys
    static final List<MusicControl> INSTRUMENT_CONTROLS = List.of(INSTRUMENT_OCTAVE_DOWN, INSTRUMENT_OCTAVE_UP);
    static final List<MusicControl> SHEET_CONTROLS = Arrays.stream(values()).filter(control -> !INSTRUMENT_CONTROLS.contains(control)).toList();
    private final String category;
    // Keys are interned and never change, and enums serialize by name alone, so the binding needs to be neither annotated nor serializable
    @SuppressWarnings({"ImmutableEnumChecker", "PMD.NonSerializableClass"})
    private final ControlBinding defaultBinding;

    MusicControl(String category, ControlBinding defaultBinding) {
        this.category = category;
        this.defaultBinding = defaultBinding;
    }

    @Override
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    @Override
    public Component category() {
        return Component.translatable("note.helpSection." + category);
    }

    @Override
    public Component label() {
        return Component.translatable("note.control." + id());
    }

    @Override
    public ControlBinding defaultBinding() {
        return defaultBinding;
    }

    @Override
    public boolean isDrag() {
        return defaultBinding.isMouse();
    }

    // The first sheet key control bound to the key, so of two controls sharing it only the earlier one acts
    static @Nullable MusicControl forKey(int keyCode, int scanCode, int modifiers) {
        for (MusicControl control : SHEET_CONTROLS) {
            if (control.matchesKey(keyCode, scanCode, modifiers)) {
                return control;
            }
        }
        return null;
    }

    // The first drag bound to the button with exactly the modifiers held now
    static @Nullable MusicControl forDrag(int button) {
        int held = ControlBinding.heldModifiers();
        for (MusicControl control : values()) {
            if (control.isDrag() && control.binding().matchesMouse(button, held)) {
                return control;
            }
        }
        return null;
    }

    // The bindings of the controls joined by slashes, drags read as clicks when click is set
    static String names(boolean click, MusicControl... controls) {
        StringBuilder text = new StringBuilder();
        for (MusicControl control : controls) {
            if (!text.isEmpty()) {
                text.append(" / ");
            }
            text.append(control.binding().displayName(click).getString());
        }
        return text.toString();
    }
}
