package xercamods.sikuli;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;
import org.lwjgl.sdl.SDLKeyboard;
import org.lwjgl.sdl.SDLKeycode;
import org.lwjgl.sdl.SDLProperties;
import org.lwjgl.sdl.SDLScancode;
import org.lwjgl.sdl.SDLSystem;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDL_Event;
import org.lwjgl.sdl.SDL_WindowsMessageHook;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.windows.MSG;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_WINDOW_FOCUS_GAINED;

public final class SikuliSdlInput implements ClientModInitializer {
    private static final int MESSAGE_BASE = 0x8000;
    private static final int WM_KEYDOWN = 0x100;
    private static final int WM_KEYUP = 0x101;
    private static final int WM_CHAR = 0x102;
    // US printable keys in Windows scan code order, starting at scan code 2.
    private static final String PHYSICAL_KEYS = "1234567890-=\0\0qwertyuiop[]\0\0asdfghjkl;'\u0060\0\\zxcvbnm,./";
    // Keys held through posted messages, which KeyStateMixin reports as down
    private static final boolean[] HELD_SCANCODES = new boolean[SDLScancode.SDL_SCANCODE_COUNT];
    private static final MethodHandle NEW_KEY_EVENT = findKeyEventConstructor();

    private SDL_WindowsMessageHook hook;
    private long hwnd;
    private short modifiers;

    @Override
    public void onInitializeClient() {
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
            int properties = SDLVideo.SDL_GetWindowProperties(client.getWindow().handle());
            hwnd = SDLProperties.SDL_GetPointerProperty(properties, SDLVideo.SDL_PROP_WINDOW_WIN32_HWND_POINTER, 0);
            hook = SDL_WindowsMessageHook.create((ignored, pointer) -> onMessage(client, MSG.create(pointer)));
            SDLSystem.SDL_SetWindowsMessageHook(hook, 0);
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (hook != null) {
                SDLSystem.SDL_SetWindowsMessageHook(null, 0);
                hook.free();
            }
        });
    }

    // SDL requires native foreground focus for keyboard input, so only the runner's private messages go directly to Minecraft.
    private boolean onMessage(Minecraft client, MSG message) {
        int kind = message.message() - MESSAGE_BASE;
        if (message.hwnd() != hwnd || (kind != WM_KEYDOWN && kind != WM_KEYUP && kind != WM_CHAR && (kind < 0x200 || kind > 0x20A))) {
            return true;
        }
        var window = client.getWindow();
        if (!window.isFocused()) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                window.handleEvent(SDL_Event.calloc(stack).type(SDL_EVENT_WINDOW_FOCUS_GAINED));
            }
        }
        long handle = window.handle();
        int wParam = (int) message.wParam();
        int lParam = (int) message.lParam();
        switch (kind) {
            case WM_KEYDOWN, WM_KEYUP -> handleKey(client, handle, wParam, lParam, kind == WM_KEYDOWN);
            case WM_CHAR -> client.keyboardHandler.textInput(handle, String.valueOf((char) wParam));
            case 0x200 -> client.mouseHandler.onMove(handle, (short) lParam, (short) (lParam >> 16), 0, 0);
            case 0x201, 0x202 -> handleButton(client, handle, InputConstants.MOUSE_BUTTON_LEFT, kind == 0x201);
            case 0x204, 0x205 -> handleButton(client, handle, InputConstants.MOUSE_BUTTON_RIGHT, kind == 0x204);
            case 0x207, 0x208 -> handleButton(client, handle, InputConstants.MOUSE_BUTTON_MIDDLE, kind == 0x207);
            case 0x20A -> client.mouseHandler.onScroll(handle, 0, (short) (wParam >> 16) / 120.0);
            default -> { return true; }
        }
        return false;
    }

    private void handleButton(Minecraft client, long handle, int button, boolean down) {
        if (!down) {
            client.mouseHandler.handleAccumulatedMovement();
        }
        client.mouseHandler.onButton(handle, new MouseButtonInfo(button, modifiers), down ? InputConstants.PRESS : InputConstants.RELEASE);
    }

    private void handleKey(Minecraft client, long handle, int virtualKey, int lParam, boolean down) {
        int key = toSdlKey(virtualKey, (lParam >> 16) & 0xFF);
        if (key == 0) {
            return;
        }
        int modifier = switch (key) {
            case SDLKeycode.SDLK_LSHIFT -> SDLKeycode.SDL_KMOD_LSHIFT;
            case SDLKeycode.SDLK_LCTRL -> SDLKeycode.SDL_KMOD_LCTRL;
            case SDLKeycode.SDLK_LALT -> SDLKeycode.SDL_KMOD_LALT;
            case SDLKeycode.SDLK_LGUI -> SDLKeycode.SDL_KMOD_LGUI;
            default -> 0;
        };
        modifiers = (short) (down ? modifiers | modifier : modifiers & ~modifier);
        SDLKeyboard.SDL_SetModState(modifiers);
        int scancode = SDLKeyboard.SDL_GetScancodeFromKey(key, null);
        HELD_SCANCODES[scancode] = down;
        client.keyboardHandler.keyPress(handle, down ? InputConstants.PRESS : InputConstants.RELEASE, newKeyEvent(scancode, key, modifiers));
    }

    // Minecraft 26.4 adds a repeat flag to KeyEvent; posted keys are never repeats
    private static MethodHandle findKeyEventConstructor() {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        try {
            MethodHandle withRepeat = lookup.findConstructor(KeyEvent.class, MethodType.methodType(void.class, int.class, int.class, int.class, boolean.class));
            return MethodHandles.insertArguments(withRepeat, 3, false);
        } catch (NoSuchMethodException e) {
            try {
                return lookup.findConstructor(KeyEvent.class, MethodType.methodType(void.class, int.class, int.class, int.class));
            } catch (ReflectiveOperationException inner) {
                throw new IllegalStateException(inner);
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static KeyEvent newKeyEvent(int scancode, int key, int modifiers) {
        try {
            return (KeyEvent) NEW_KEY_EVENT.invokeExact(scancode, key, modifiers);
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

    public static boolean isHeld(int scancode) {
        return scancode >= 0 && scancode < HELD_SCANCODES.length && HELD_SCANCODES[scancode];
    }

    private static int toSdlKey(int virtualKey, int scanCode) {
        if (virtualKey == 0) {
            if (scanCode == 0x39) {
                return ' ';
            }
            int index = scanCode - 2;
            return index >= 0 && index < PHYSICAL_KEYS.length() ? PHYSICAL_KEYS.charAt(index) : 0;
        }
        if (virtualKey >= 0x70 && virtualKey <= 0x7B) {
            return SDLKeycode.SDLK_F1 + virtualKey - 0x70;
        }
        return switch (virtualKey) {
            case 0x08 -> SDLKeycode.SDLK_BACKSPACE;
            case 0x09 -> SDLKeycode.SDLK_TAB;
            case 0x0D -> SDLKeycode.SDLK_RETURN;
            case 0x10 -> SDLKeycode.SDLK_LSHIFT;
            case 0x11 -> SDLKeycode.SDLK_LCTRL;
            case 0x12 -> SDLKeycode.SDLK_LALT;
            case 0x14 -> SDLKeycode.SDLK_CAPSLOCK;
            case 0x1B -> SDLKeycode.SDLK_ESCAPE;
            case 0x21 -> SDLKeycode.SDLK_PAGEUP;
            case 0x22 -> SDLKeycode.SDLK_PAGEDOWN;
            case 0x23 -> SDLKeycode.SDLK_END;
            case 0x24 -> SDLKeycode.SDLK_HOME;
            case 0x25 -> SDLKeycode.SDLK_LEFT;
            case 0x26 -> SDLKeycode.SDLK_UP;
            case 0x27 -> SDLKeycode.SDLK_RIGHT;
            case 0x28 -> SDLKeycode.SDLK_DOWN;
            case 0x2D -> SDLKeycode.SDLK_INSERT;
            case 0x2E -> SDLKeycode.SDLK_DELETE;
            case 0x5B -> SDLKeycode.SDLK_LGUI;
            default -> 0;
        };
    }
}
