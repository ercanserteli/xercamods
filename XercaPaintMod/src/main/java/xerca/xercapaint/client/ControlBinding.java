package xerca.xercapaint.client;

import com.google.common.base.Splitter;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

// A key and the Shift, Ctrl and Alt modifiers held with it; other modifiers are ignored
record ControlBinding(InputConstants.Key key, int modifiers) {
    private static final int[] MODIFIERS = {GLFW.GLFW_MOD_CONTROL, GLFW.GLFW_MOD_SHIFT, GLFW.GLFW_MOD_ALT};
    private static final String[] MODIFIER_NAMES = {"ctrl", "shift", "alt"};
    static final ControlBinding UNBOUND = new ControlBinding(InputConstants.UNKNOWN, 0);
    // The keys a layout may type a letter with; GLFW reports an error for the unused codes between them
    private static final int[] PRINTABLE_KEYS = IntStream.concat(IntStream.rangeClosed(GLFW.GLFW_KEY_A, GLFW.GLFW_KEY_RIGHT_BRACKET),
            IntStream.concat(IntStream.rangeClosed(GLFW.GLFW_KEY_COMMA, GLFW.GLFW_KEY_9), IntStream.of(GLFW.GLFW_KEY_APOSTROPHE,
                    GLFW.GLFW_KEY_SEMICOLON, GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_GRAVE_ACCENT, GLFW.GLFW_KEY_WORLD_1, GLFW.GLFW_KEY_WORLD_2))).toArray();

    ControlBinding {
        modifiers = normalizeModifiers(modifiers);
    }

    static ControlBinding key(int keyCode, int modifiers) {
        return new ControlBinding(InputConstants.Type.KEYSYM.getOrCreate(keyCode), modifiers);
    }

    // The key the current keyboard layout types the letter with, so a Ctrl+Z default stays on the key labeled Z
    static ControlBinding layoutKey(int keyCode, int modifiers) {
        if (keyCode >= GLFW.GLFW_KEY_A && keyCode <= GLFW.GLFW_KEY_Z) {
            String letter = String.valueOf((char) keyCode);
            for (int key : PRINTABLE_KEYS) {
                if (letter.equalsIgnoreCase(GLFW.glfwGetKeyName(key, 0))) {
                    return key(key, modifiers);
                }
            }
        }
        return key(keyCode, modifiers);
    }

    boolean isUnbound() {
        return key.equals(InputConstants.UNKNOWN);
    }

    boolean matches(int keyCode, int scanCode, int eventModifiers) {
        return !isUnbound() && normalizeModifiers(eventModifiers) == modifiers && key.equals(InputConstants.getKey(keyCode, scanCode));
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

    static boolean isModifierKey(int keyCode) {
        return switch (keyCode) {
            case InputConstants.KEY_LSHIFT, InputConstants.KEY_RSHIFT, InputConstants.KEY_LCONTROL,
                 InputConstants.KEY_RCONTROL,
                 InputConstants.KEY_LALT, InputConstants.KEY_RALT, InputConstants.KEY_LWIN, InputConstants.KEY_RWIN ->
                    true;
            default -> false;
        };
    }

    // Written as the modifiers and the key's name joined by '+', such as "ctrl+key.keyboard.z"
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
        String keyName = parts.get(parts.size() - 1);
        InputConstants.Key parsedKey;
        try {
            parsedKey = InputConstants.getKey(keyName);
        } catch (IndexOutOfBoundsException e) {
            // A bare prefix such as "key.keyboard" has no code after it
            throw new IllegalArgumentException("Unknown key " + keyName, e);
        }
        if (parsedKey.getType() == InputConstants.Type.MOUSE) {
            throw new IllegalArgumentException("Not a key " + keyName);
        }
        return new ControlBinding(parsedKey, parsedModifiers);
    }

    // Read from the current layout, since a key's own display name keeps the layout it was first shown in
    Component keyName() {
        if (isUnbound()) {
            return InputConstants.UNKNOWN.getDisplayName();
        }
        String name = switch (key.getType()) {
            case KEYSYM -> GLFW.glfwGetKeyName(key.getValue(), -1);
            case SCANCODE -> GLFW.glfwGetKeyName(GLFW.GLFW_KEY_UNKNOWN, key.getValue());
            case MOUSE -> null;
        };
        return name == null ? key.getDisplayName() : Component.literal(name.toUpperCase(Locale.ROOT));
    }

    Component displayName() {
        if (isUnbound()) {
            return InputConstants.UNKNOWN.getDisplayName();
        }
        MutableComponent text = Component.empty();
        for (int i = 0; i < MODIFIERS.length; i++) {
            if ((modifiers & MODIFIERS[i]) != 0) {
                text.append(Component.translatable("canvas.control." + MODIFIER_NAMES[i])).append(" + ");
            }
        }
        return text.append(keyName());
    }
}
