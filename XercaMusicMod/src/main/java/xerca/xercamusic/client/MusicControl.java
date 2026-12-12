package xerca.xercamusic.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

// The rebindable controls of the music sheet and instrument GUIs; drags only take a mouse button and modifiers
enum MusicControl implements Bindable {
    EDIT_NOTES("mouse", ControlBinding.mouse(InputConstants.MOUSE_BUTTON_LEFT, 0)),
    COPY_NOTE("mouse", ControlBinding.mouse(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_ALT)),
    RECT_SELECT("mouse", ControlBinding.mouse(InputConstants.MOUSE_BUTTON_RIGHT, 0)),
    RANGE_SELECT("mouse", ControlBinding.mouse(InputConstants.MOUSE_BUTTON_RIGHT, InputConstants.MOD_SHIFT)),
    PAN("mouse", ControlBinding.mouse(InputConstants.MOUSE_BUTTON_MIDDLE, 0)),
    CURSOR_LEFT("navigation", ControlBinding.key(InputConstants.KEY_LEFT)),
    CURSOR_RIGHT("navigation", ControlBinding.key(InputConstants.KEY_RIGHT)),
    OCTAVE_DOWN("navigation", ControlBinding.key(InputConstants.KEY_A)),
    OCTAVE_UP("navigation", ControlBinding.key(InputConstants.KEY_S)),
    PREVIEW("playback", ControlBinding.key(InputConstants.KEY_RETURN)),
    RECORD("playback", ControlBinding.key(InputConstants.KEY_X)),
    INSERT_SPACE("editing", ControlBinding.key(InputConstants.KEY_SPACE)),
    DELETE("editing", ControlBinding.key(InputConstants.KEY_DELETE)),
    BACKSPACE("editing", ControlBinding.key(InputConstants.KEY_BACKSPACE)),
    SEMITONE_DOWN("editing", ControlBinding.key(InputConstants.KEY_D)),
    SEMITONE_UP("editing", ControlBinding.key(InputConstants.KEY_F)),
    SELECT_ALL("editing", ControlBinding.key(InputConstants.KEY_A, InputConstants.MOD_CONTROL)),
    COPY("editing", ControlBinding.key(InputConstants.KEY_C, InputConstants.MOD_CONTROL)),
    PASTE("editing", ControlBinding.key(InputConstants.KEY_V, InputConstants.MOD_CONTROL)),
    PASTE_OVERLAY("editing", ControlBinding.key(InputConstants.KEY_V, InputConstants.MOD_CONTROL | InputConstants.MOD_SHIFT)),
    UNDO("editing", ControlBinding.key(InputConstants.KEY_Z, InputConstants.MOD_CONTROL)),
    REDO("editing", ControlBinding.key(InputConstants.KEY_Y, InputConstants.MOD_CONTROL)),
    REDO_ALT("editing", ControlBinding.key(InputConstants.KEY_Z, InputConstants.MOD_CONTROL | InputConstants.MOD_SHIFT)),
    CRESCENDO("effects", ControlBinding.mouse(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_SHIFT)),
    DECRESCENDO("effects", ControlBinding.mouse(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_CONTROL)),
    GLISSANDO("effects", ControlBinding.key(InputConstants.KEY_G)),
    HELP("misc", ControlBinding.key(InputConstants.KEY_H)),
    HELP_ALT("misc", ControlBinding.key(InputConstants.KEY_F1)),
    INSTRUMENT_OCTAVE_DOWN("navigation", ControlBinding.key(InputConstants.KEY_A)),
    INSTRUMENT_OCTAVE_UP("navigation", ControlBinding.key(InputConstants.KEY_S));

    // The mouse buttons a drag can be bound to: left, right and middle
    static boolean isDragButton(int button) {
        return button >= InputConstants.MOUSE_BUTTON_LEFT && button <= InputConstants.MOUSE_BUTTON_RIGHT;
    }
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
    static @Nullable MusicControl forKey(int scanCode, int keyCode, int modifiers) {
        for (MusicControl control : SHEET_CONTROLS) {
            if (control.matchesKey(scanCode, keyCode, modifiers)) {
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
