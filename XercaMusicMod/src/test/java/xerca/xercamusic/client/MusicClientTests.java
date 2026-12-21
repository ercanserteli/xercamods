package xerca.xercamusic.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import org.lwjgl.sdl.SDLKeyboard;

import java.lang.reflect.Field;

// Route key events through the screens on the client thread to supply SDL modifiers and keycodes.
@SuppressWarnings("PMD.AvoidAccessibilityAlteration")
final class MusicClientTests {
    // The letter row from Q, the sheet's default note keys
    private static final int[] NOTE_KEY_CODES = {InputConstants.KEY_Q, InputConstants.KEY_W, InputConstants.KEY_E, InputConstants.KEY_R, InputConstants.KEY_T,
            InputConstants.KEY_Y, InputConstants.KEY_U, InputConstants.KEY_I, InputConstants.KEY_O, InputConstants.KEY_P, InputConstants.KEY_LBRACKET, InputConstants.KEY_RBRACKET};

    private MusicClientTests() {
    }

    static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    static void pressKey(ClientGameTestContext context, int scanCode, int keyCode, int modifiers) {
        sendKeyPress(context, scanCode, keyCode, modifiers, false);
    }

    // An auto-repeat of a held key, which reaches the screen even for keys Minecraft takes on the first press
    static void repeatKey(ClientGameTestContext context, int scanCode, int keyCode, int modifiers) {
        sendKeyPress(context, scanCode, keyCode, modifiers, true);
    }

    private static void sendKeyPress(ClientGameTestContext context, int scanCode, int keyCode, int modifiers, boolean repeat) {
        context.runOnClient(client -> {
            Screen screen = client.gui.screen();
            if (screen != null) {
                screen.keyPressed(new KeyEvent(scanCode, keyCode == 0 ? SDLKeyboard.SDL_GetKeyFromScancode(scanCode, (short) modifiers, false) : keyCode, modifiers, repeat));
            }
        });
        context.waitTick();
    }

    static void releaseKey(ClientGameTestContext context, int scanCode, int keyCode, int modifiers) {
        context.runOnClient(client -> {
            Screen screen = client.gui.screen();
            if (screen != null) {
                screen.keyReleased(new KeyEvent(scanCode, keyCode == 0 ? SDLKeyboard.SDL_GetKeyFromScancode(scanCode, (short) modifiers, false) : keyCode, modifiers, false));
            }
        });
        context.waitTick();
    }

    /**
     * Presses a note on the on-screen keyboard by its offset from the first note key (Q).
     */
    static void pressNoteKey(ClientGameTestContext context, int noteKeyOffset, int modifiers) {
        int scanCode = NOTE_KEY_CODES[noteKeyOffset];
        pressKey(context, scanCode, keyCode(context, scanCode), modifiers);
    }

    static void releaseNoteKey(ClientGameTestContext context, int noteKeyOffset, int modifiers) {
        int scanCode = NOTE_KEY_CODES[noteKeyOffset];
        releaseKey(context, scanCode, keyCode(context, scanCode), modifiers);
    }

    // Use the active keyboard layout for the logical keycode.
    static int keyCode(ClientGameTestContext context, int scanCode) {
        return context.computeOnClient(client -> SDLKeyboard.SDL_GetKeyFromScancode(scanCode, (short) 0, false));
    }

    static void clickAt(ClientGameTestContext context, double x, double y, int button) {
        context.runOnClient(client -> {
            Screen screen = client.gui.screen();
            if (screen != null) {
                MouseButtonEvent event = new MouseButtonEvent(x, y, new MouseButtonInfo(button, 0));
                screen.mouseClicked(event, false);
                screen.mouseReleased(event);
            }
        });
        context.waitTick();
    }

    static void mouseDown(ClientGameTestContext context, double x, double y, int button) {
        context.runOnClient(client -> {
            Screen screen = client.gui.screen();
            if (screen != null) {
                screen.mouseClicked(new MouseButtonEvent(x, y, new MouseButtonInfo(button, 0)), false);
            }
        });
        context.waitTick();
    }

    static void mouseDragTo(ClientGameTestContext context, double x, double y, int button, double deltaX, double deltaY) {
        context.runOnClient(client -> {
            Screen screen = client.gui.screen();
            if (screen != null) {
                screen.mouseDragged(new MouseButtonEvent(x, y, new MouseButtonInfo(button, 0)), deltaX, deltaY);
            }
        });
        context.waitTick();
    }

    static void mouseUp(ClientGameTestContext context, double x, double y, int button) {
        context.runOnClient(client -> {
            Screen screen = client.gui.screen();
            if (screen != null) {
                screen.mouseReleased(new MouseButtonEvent(x, y, new MouseButtonInfo(button, 0)));
            }
        });
        context.waitTick();
    }

    static void scrollVertically(ClientGameTestContext context, double amount) {
        context.runOnClient(client -> {
            Screen screen = client.gui.screen();
            if (screen != null) {
                screen.mouseScrolled(0, 0, 0, amount);
            }
        });
        context.waitTick();
    }

    @SuppressWarnings({"unchecked", "TypeParameterUnusedInFormals", "RethrowReflectiveOperationExceptionAsLinkageError"})
    static <T> T readField(Object target, Class<?> owner, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return (T) field.get(target);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Failed to read field " + owner.getSimpleName() + "." + name, e);
        }
    }

    @SuppressWarnings("RethrowReflectiveOperationExceptionAsLinkageError")
    static void writeField(Object target, Class<?> owner, String name, Object value) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Failed to write field " + owner.getSimpleName() + "." + name, e);
        }
    }
}
