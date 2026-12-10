package xerca.xercamusic.client;

import com.google.common.base.Splitter;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;

// A key or mouse button, and the Shift, Ctrl and Alt modifiers held with it; other modifiers are ignored
record ControlBinding(InputConstants.Key key, int modifiers) {
    static final int MODIFIER_MASK = GLFW.GLFW_MOD_SHIFT | GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT;
    static final ControlBinding UNBOUND = new ControlBinding(InputConstants.UNKNOWN, 0);
    private static final int[] MODIFIERS = {GLFW.GLFW_MOD_CONTROL, GLFW.GLFW_MOD_SHIFT, GLFW.GLFW_MOD_ALT};
    private static final String[] MODIFIER_NAMES = {"ctrl", "shift", "alt"};

    ControlBinding {
        modifiers &= MODIFIER_MASK;
    }

    static ControlBinding key(int keyCode, int modifiers) {
        return new ControlBinding(InputConstants.Type.KEYSYM.getOrCreate(keyCode), modifiers);
    }

    static ControlBinding key(int keyCode) {
        return key(keyCode, 0);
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

    boolean matchesKey(int keyCode, int scanCode, int eventModifiers) {
        return !isUnbound() && (eventModifiers & MODIFIER_MASK) == modifiers
                && key.equals(InputConstants.getKey(new KeyEvent(keyCode, scanCode, eventModifiers)));
    }

    boolean matchesMouse(int button, int heldModifiers) {
        return isMouse() && key.getValue() == button && heldModifiers == modifiers;
    }

    // Read from the keyboard, since mouse events from the client game tests carry no modifiers
    static int heldModifiers() {
        Window window = Minecraft.getInstance().getWindow();
        int held = 0;
        if (InputConstants.isKeyDown(window, GLFW.GLFW_KEY_LEFT_SHIFT) || InputConstants.isKeyDown(window, GLFW.GLFW_KEY_RIGHT_SHIFT)) {
            held |= GLFW.GLFW_MOD_SHIFT;
        }
        if (InputConstants.isKeyDown(window, GLFW.GLFW_KEY_LEFT_CONTROL) || InputConstants.isKeyDown(window, GLFW.GLFW_KEY_RIGHT_CONTROL)) {
            held |= GLFW.GLFW_MOD_CONTROL;
        }
        if (InputConstants.isKeyDown(window, GLFW.GLFW_KEY_LEFT_ALT) || InputConstants.isKeyDown(window, GLFW.GLFW_KEY_RIGHT_ALT)) {
            held |= GLFW.GLFW_MOD_ALT;
        }
        return held;
    }

    static boolean isModifierKey(int keyCode) {
        return switch (keyCode) {
            case GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_RIGHT_SHIFT, GLFW.GLFW_KEY_LEFT_CONTROL,
                 GLFW.GLFW_KEY_RIGHT_CONTROL,
                 GLFW.GLFW_KEY_LEFT_ALT, GLFW.GLFW_KEY_RIGHT_ALT, GLFW.GLFW_KEY_LEFT_SUPER, GLFW.GLFW_KEY_RIGHT_SUPER ->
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

    // A mouse binding reads as a drag, or as a click when the press does not move
    Component displayName(boolean click) {
        if (isUnbound()) {
            return InputConstants.UNKNOWN.getDisplayName();
        }
        Component name = keyName();
        if (isMouse() && key.getValue() <= 2) {
            name = Component.translatable(click ? "note.control.click" : "note.control.drag",
                    Component.translatable("note.control.mouse" + key.getValue()));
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
