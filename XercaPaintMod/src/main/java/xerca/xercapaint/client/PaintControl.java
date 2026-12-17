package xerca.xercapaint.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.lwjgl.sdl.SDLKeycode;

import java.util.List;
import java.util.Locale;

// The rebindable keys of the canvas editor; their defaults follow the keyboard layout
enum PaintControl {
    UNDO(InputConstants.KEYCODE_Z, InputConstants.MOD_CONTROL),
    REDO(InputConstants.KEYCODE_Y, InputConstants.MOD_CONTROL),
    REDO_ALT(InputConstants.KEYCODE_Z, InputConstants.MOD_CONTROL | InputConstants.MOD_SHIFT),
    COLOR_PICKER(InputConstants.KEYCODE_C, 0),
    CYCLE_BRUSH_SIZE(InputConstants.KEYCODE_B, 0),
    BRUSH_SIZE_1(SDLKeycode.SDLK_1, 0),
    BRUSH_SIZE_2(SDLKeycode.SDLK_2, 0),
    BRUSH_SIZE_3(SDLKeycode.SDLK_3, 0),
    BRUSH_SIZE_4(SDLKeycode.SDLK_4, 0),
    CYCLE_OPACITY(InputConstants.KEYCODE_O, 0),
    OPACITY_25(SDLKeycode.SDLK_1, InputConstants.MOD_SHIFT),
    OPACITY_50(SDLKeycode.SDLK_2, InputConstants.MOD_SHIFT),
    OPACITY_75(SDLKeycode.SDLK_3, InputConstants.MOD_SHIFT),
    OPACITY_100(SDLKeycode.SDLK_4, InputConstants.MOD_SHIFT);

    // From the smallest brush to the biggest
    static final List<PaintControl> BRUSH_SIZES = List.of(BRUSH_SIZE_1, BRUSH_SIZE_2, BRUSH_SIZE_3, BRUSH_SIZE_4);
    // From the faintest opacity to opaque
    static final List<PaintControl> OPACITIES = List.of(OPACITY_25, OPACITY_50, OPACITY_75, OPACITY_100);

    private final int defaultKeyCode;
    private final int defaultModifiers;

    PaintControl(int defaultKeyCode, int defaultModifiers) {
        this.defaultKeyCode = defaultKeyCode;
        this.defaultModifiers = defaultModifiers;
    }

    // The name the binding is saved under in the client config
    String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    // Brush size and opacity keys share the labels of the meters they set
    Component label() {
        int size = BRUSH_SIZES.indexOf(this);
        if (size >= 0) {
            return Component.translatable("canvas.help.brushSize", size + 1);
        }
        int opacity = OPACITIES.indexOf(this);
        if (opacity >= 0) {
            return Component.translatable("canvas.help.brushOpacity", 25 * (opacity + 1));
        }
        return Component.translatable("canvas.control." + id());
    }

    ControlBinding defaultBinding() {
        return ControlBinding.layoutKey(defaultKeyCode, defaultModifiers);
    }

    ControlBinding binding() {
        return ClientConfig.binding(this);
    }

    // The first control bound to the key, so of two controls sharing it only the earlier one acts
    static @Nullable PaintControl forKey(KeyEvent event) {
        for (PaintControl control : values()) {
            if (control.binding().matches(event)) {
                return control;
            }
        }
        return null;
    }
}
