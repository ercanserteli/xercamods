package xerca.xercapaint.client;

import com.google.common.base.Splitter;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jspecify.annotations.Nullable;
import org.lwjgl.sdl.SDLKeyboard;

import java.util.List;
import java.util.Locale;

// A key and the Shift, Ctrl and Alt modifiers held with it; other modifiers are ignored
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

    // The key the current keyboard layout types the keycode with, so a Ctrl+Z default stays on the key labeled Z
    static ControlBinding layoutKey(int keyCode, int modifiers) {
        return key(SDLKeyboard.SDL_GetScancodeFromKey(keyCode, null), modifiers);
    }

    boolean isUnbound() {
        return key.equals(InputConstants.UNKNOWN);
    }

    boolean matches(KeyEvent event) {
        return !isUnbound() && normalizeModifiers(event.modifiers()) == modifiers && key.equals(InputConstants.getKey(event));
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
        InputConstants.Key parsedKey;
        try {
            parsedKey = InputConstants.getKey(parts.getLast());
        } catch (IndexOutOfBoundsException e) {
            // A bare prefix such as "key.keyboard" has no code after it
            throw new IllegalArgumentException("Unknown key " + parts.getLast(), e);
        }
        if (parsedKey.getType() != InputConstants.Type.KEYBOARD) {
            throw new IllegalArgumentException("Not a key " + parts.getLast());
        }
        return new ControlBinding(parsedKey, parsedModifiers);
    }

    // Read from the current layout, since a key's own display name keeps the layout it was first shown in
    Component keyName() {
        String name = isUnbound() ? null : printableKeyName(key.getValue());
        return name == null ? key.getDisplayName() : Component.literal(name.toUpperCase(Locale.ROOT));
    }

    private static @Nullable String printableKeyName(int scanCode) {
        int keyCode = SDLKeyboard.SDL_GetKeyFromScancode(scanCode, (short) 0, false);
        String name = SDLKeyboard.SDL_GetKeyName(keyCode);
        return name != null && name.codePointCount(0, name.length()) == 1 ? name : null;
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
