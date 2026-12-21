package xerca.xercamusic.client;

import com.google.common.base.Splitter;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jspecify.annotations.Nullable;
import org.lwjgl.sdl.SDLKeyboard;

import java.util.List;
import java.util.Locale;

// A key or mouse button, and the Shift, Ctrl and Alt modifiers held with it; other modifiers are ignored
record ControlBinding(InputConstants.Key key, int modifiers) {
    private static final int[] MODIFIERS = {InputConstants.MOD_CONTROL, InputConstants.MOD_SHIFT, InputConstants.MOD_ALT};
    private static final String[] MODIFIER_NAMES = {"ctrl", "shift", "alt"};
    static final ControlBinding UNBOUND = new ControlBinding(InputConstants.UNKNOWN, 0);

    ControlBinding {
        modifiers = normalizeModifiers(modifiers);
    }

    static ControlBinding key(int scanCode, int modifiers) {
        return new ControlBinding(InputConstants.Type.KEYBOARD.getOrCreate(scanCode), modifiers);
    }

    static ControlBinding key(int scanCode) {
        return key(scanCode, 0);
    }

    static ControlBinding mouse(int button, int modifiers) {
        return new ControlBinding(InputConstants.Type.MOUSE.getOrCreate(button), modifiers);
    }

    boolean isUnbound() {
        return key.equals(InputConstants.UNKNOWN);
    }

    boolean isMouse() {
        return key.getType() == InputConstants.Type.MOUSE;
    }

    boolean matchesKey(int scanCode, int keyCode, int eventModifiers) {
        return !isUnbound() && normalizeModifiers(eventModifiers) == modifiers
                && key.equals(InputConstants.getKey(new KeyEvent(scanCode, keyCode, eventModifiers, false)));
    }

    boolean matchesMouse(int button, int heldModifiers) {
        return isMouse() && key.getValue() == button && normalizeModifiers(heldModifiers) == modifiers;
    }

    // Read from the keyboard, since mouse events from the client game tests carry no modifiers
    static int heldModifiers() {
        int held = 0;
        if (InputConstants.isKeyDown(InputConstants.KEY_LSHIFT) || InputConstants.isKeyDown(InputConstants.KEY_RSHIFT)) {
            held |= InputConstants.MOD_SHIFT;
        }
        if (InputConstants.isKeyDown(InputConstants.KEY_LCONTROL) || InputConstants.isKeyDown(InputConstants.KEY_RCONTROL)) {
            held |= InputConstants.MOD_CONTROL;
        }
        if (InputConstants.isKeyDown(InputConstants.KEY_LALT) || InputConstants.isKeyDown(InputConstants.KEY_RALT)) {
            held |= InputConstants.MOD_ALT;
        }
        return held;
    }

    static int normalizeModifiers(int modifiers) {
        int normalized = 0;
        for (int modifier : MODIFIERS) {
            if ((modifiers & modifier) != 0) {
                normalized |= modifier;
            }
        }
        return normalized;
    }

    static boolean isModifierKey(int scanCode) {
        return switch (scanCode) {
            case InputConstants.KEY_LSHIFT, InputConstants.KEY_RSHIFT, InputConstants.KEY_LCONTROL,
                 InputConstants.KEY_RCONTROL,
                 InputConstants.KEY_LALT, InputConstants.KEY_RALT, InputConstants.KEY_LGUI, InputConstants.KEY_RGUI ->
                    true;
            default -> false;
        };
    }

    // Written as the modifiers and the key's name joined by '+', such as "ctrl+shift+key.keyboard.v"
    String serialize() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < MODIFIERS.length; i++) {
            if ((modifiers & MODIFIERS[i]) != 0) {
                text.append(MODIFIER_NAMES[i]).append('+');
            }
        }
        return text.append(key.getName()).toString();
    }

    static ControlBinding parse(String text) {
        List<String> parts = Splitter.on('+').splitToList(text.trim());
        int parsedModifiers = 0;
        for (String part : parts.subList(0, parts.size() - 1)) {
            int index = List.of(MODIFIER_NAMES).indexOf(part);
            if (index < 0) {
                throw new IllegalArgumentException("Unknown modifier " + part);
            }
            parsedModifiers |= MODIFIERS[index];
        }
        try {
            return new ControlBinding(InputConstants.getKey(parts.getLast()), parsedModifiers);
        } catch (IndexOutOfBoundsException e) {
            // A bare prefix such as "key.keyboard" has no code after it
            throw new IllegalArgumentException("Unknown key " + parts.getLast(), e);
        }
    }

    // Read from the current layout, since a key's own display name keeps the layout it was first shown in
    Component keyName() {
        String name = !isUnbound() && !isMouse() ? printableKeyName(key.getValue()) : null;
        return name == null ? key.getDisplayName() : Component.literal(name.toUpperCase(Locale.ROOT));
    }

    static @Nullable String printableKeyName(int scanCode) {
        int keyCode = SDLKeyboard.SDL_GetKeyFromScancode(scanCode, (short) 0, false);
        String name = SDLKeyboard.SDL_GetKeyName(keyCode);
        return name != null && name.codePointCount(0, name.length()) == 1 ? name : null;
    }

    // A mouse binding reads as a drag, or as a click when the press does not move
    Component displayName(boolean click) {
        if (isUnbound()) {
            return InputConstants.UNKNOWN.getDisplayName();
        }
        Component name = keyName();
        if (isMouse() && MusicControl.isDragButton(key.getValue())) {
            String buttonName = switch (key.getValue()) {
                case InputConstants.MOUSE_BUTTON_LEFT -> "note.control.mouse0";
                case InputConstants.MOUSE_BUTTON_RIGHT -> "note.control.mouse1";
                default -> "note.control.mouse2";
            };
            name = Component.translatable(click ? "note.control.click" : "note.control.drag",
                    Component.translatable(buttonName));
        }
        MutableComponent text = Component.empty();
        for (int i = 0; i < MODIFIERS.length; i++) {
            if ((modifiers & MODIFIERS[i]) != 0) {
                text.append(Component.translatable("note.control." + MODIFIER_NAMES[i])).append(" + ");
            }
        }
        return text.append(name);
    }
}
