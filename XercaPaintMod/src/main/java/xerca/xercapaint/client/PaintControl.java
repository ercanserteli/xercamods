package xerca.xercapaint.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;

// The rebindable keys of the canvas editor; their defaults follow the keyboard layout
enum PaintControl {
    UNDO(InputConstants.KEY_Z, GLFW.GLFW_MOD_CONTROL),
    REDO(InputConstants.KEY_Y, GLFW.GLFW_MOD_CONTROL),
    REDO_ALT(InputConstants.KEY_Z, GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_SHIFT),
    COLOR_PICKER(InputConstants.KEY_C, 0),
    CYCLE_BRUSH_SIZE(InputConstants.KEY_B, 0),
    BRUSH_SIZE_1(InputConstants.KEY_1, 0),
    BRUSH_SIZE_2(InputConstants.KEY_2, 0),
    BRUSH_SIZE_3(InputConstants.KEY_3, 0),
    BRUSH_SIZE_4(InputConstants.KEY_4, 0),
    CYCLE_OPACITY(InputConstants.KEY_O, 0),
    OPACITY_25(InputConstants.KEY_1, GLFW.GLFW_MOD_SHIFT),
    OPACITY_50(InputConstants.KEY_2, GLFW.GLFW_MOD_SHIFT),
    OPACITY_75(InputConstants.KEY_3, GLFW.GLFW_MOD_SHIFT),
    OPACITY_100(InputConstants.KEY_4, GLFW.GLFW_MOD_SHIFT);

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
    static @Nullable PaintControl forKey(int keyCode, int scanCode, int modifiers) {
        for (PaintControl control : values()) {
            if (control.binding().matches(keyCode, scanCode, modifiers)) {
                return control;
            }
        }
        return null;
    }
}
