package xercamods.sikuli;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinDef.HBITMAP;
import com.sun.jna.platform.win32.WinDef.HDC;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.LRESULT;
import com.sun.jna.platform.win32.WinDef.POINT;
import com.sun.jna.platform.win32.WinDef.RECT;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.platform.win32.WinUser.MSG;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.sikuli.basics.Settings;
import org.sikuli.script.FindFailed;
import org.sikuli.script.Key;
import org.sikuli.script.Location;
import org.sikuli.script.Region;
import org.sikuli.script.ScreenImage;
import org.sikuli.script.support.IRobot;
import org.sikuli.script.support.IScreen;

// SikuliX screen over the Minecraft window: captures it with PrintWindow and posts input to it, leaving the desktop free
public class MinecraftWindow extends Region implements IScreen {
    private static final int PW_RENDERFULLCONTENT = 2;
    private static final int SDL_TEST_MESSAGE_BASE = 0x8000;
    private static final int MAPVK_VK_TO_VSC = 0;
    private static final int WM_KEYDOWN = 0x100;
    private static final int WM_KEYUP = 0x101;
    private static final int WM_CHAR = 0x102;
    private static final int WM_MOUSEMOVE = 0x200;
    private static final int WM_MOUSEWHEEL = 0x20A;
    private static final int MK_LBUTTON = 0x1;
    private static final int MK_RBUTTON = 0x2;
    private static final int MK_SHIFT = 0x4;
    private static final int MK_CONTROL = 0x8;
    private static final int MK_MBUTTON = 0x10;
    private static final int VK_SHIFT = 0x10;
    private static final int VK_CONTROL = 0x11;
    private static final int VK_MENU = 0x12;
    private static final int VK_LWIN = 0x5B;
    // MapVirtualKey does not report the extended flag reliably, and GLFW reads these as numpad keys without it
    private static final Set<Integer> EXTENDED_KEYS = new HashSet<>(Arrays.asList(
            0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, 0x2C, 0x2D, 0x2E, 0x5B, 0x5C, 0x5D, 0x6F, 0x90));
    // SikuliX's desktop robot pauses this long after each press and release, which the bundles' timing grew around
    private static final int EVENT_DELAY_MS = 10;
    // Longer than a client tick, so a key that opens a screen has opened it
    private static final int TICK_MS = 60;
    private static final int SMTO_ABORTIFHUNG = 2;
    private static final String US_KEYS = "1234567890-=qwertyuiop[]asdfghjkl;'`\\zxcvbnm,./ ";
    private static final int[] US_SCANCODES = {
            0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0A, 0x0B, 0x0C, 0x0D,
            0x10, 0x11, 0x12, 0x13, 0x14, 0x15, 0x16, 0x17, 0x18, 0x19, 0x1A, 0x1B,
            0x1E, 0x1F, 0x20, 0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, 0x29, 0x2B,
            0x2C, 0x2D, 0x2E, 0x2F, 0x30, 0x31, 0x32, 0x33, 0x34, 0x35, 0x39};

    interface User32 extends StdCallLibrary {
        User32 INSTANCE = Native.load("user32", User32.class, W32APIOptions.UNICODE_OPTIONS);

        boolean IsWindow(HWND hwnd);

        boolean GetWindowRect(HWND hwnd, RECT rect);

        boolean ClientToScreen(HWND hwnd, POINT point);

        boolean PrintWindow(HWND hwnd, HDC hdc, int flags);

        HDC GetDC(HWND hwnd);

        int ReleaseDC(HWND hwnd, HDC hdc);

        boolean PostMessage(HWND hwnd, int msg, WPARAM wParam, LPARAM lParam);

        boolean PeekMessage(MSG msg, HWND hwnd, int min, int max, int remove);

        LRESULT SendMessageTimeout(HWND hwnd, int msg, WPARAM wParam, LPARAM lParam, int flags, int timeout, Pointer result);

        int MapVirtualKey(int code, int mapType);

        int GetWindowThreadProcessId(HWND hwnd, IntByReference processId);

        boolean AttachThreadInput(int attach, int attachTo, boolean doAttach);

        boolean GetKeyboardState(byte[] state);

        boolean SetKeyboardState(byte[] state);
    }

    private final HWND hwnd;
    private final boolean sdlInput = "1".equals(System.getenv("SIKULI_SDL_INPUT"));
    private final WindowRobot robot;
    private ScreenImage lastScreenImage;

    private MinecraftWindow(HWND hwnd) {
        this.hwnd = hwnd;
        this.robot = new WindowRobot();
        setOtherScreen(this);
        setRect(getBounds());
        initScreen(this);
    }

    // The window handle comes from run_sikuli.ps1 through SIKULI_MC_HWND
    public static MinecraftWindow attach() {
        String value = System.getenv("SIKULI_MC_HWND");
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalStateException("SIKULI_MC_HWND is not set");
        }
        HWND hwnd = new HWND(Pointer.createConstant(Long.parseLong(value.trim())));
        if (!User32.INSTANCE.IsWindow(hwnd)) {
            throw new IllegalStateException("No window with handle " + value);
        }
        return new MinecraftWindow(hwnd);
    }

    // Stand-ins for the App methods the bundles call on the switchApp result
    public Region window() {
        return this;
    }

    public MinecraftWindow focus() {
        return this;
    }

    // Replaces atMouse(), which reports the real cursor
    public Location getMouseLocation() {
        return newLocation(robot.mouseX, robot.mouseY);
    }

    // Typed instead of pasted, so runs never touch the user's clipboard
    @Override
    public <PFRML> int paste(PFRML target, String text) throws FindFailed {
        return target == null ? type(text) : type(target, text);
    }

    // Coordinates are relative to the window's outer top-left corner, like the App.window() regions the bundles were calibrated on
    @Override
    public Rectangle getBounds() {
        RECT r = windowRect();
        return new Rectangle(0, 0, r.right - r.left, r.bottom - r.top);
    }

    private RECT windowRect() {
        RECT r = new RECT();
        User32.INSTANCE.GetWindowRect(hwnd, r);
        return r;
    }

    private int[] clientOffset() {
        RECT r = windowRect();
        POINT origin = new POINT(0, 0);
        User32.INSTANCE.ClientToScreen(hwnd, origin);
        return new int[]{origin.x - r.left, origin.y - r.top, origin.x, origin.y};
    }

    // PrintWindow renders through DWM, so this works while the window is covered but not while it is minimized
    private BufferedImage captureWindow() {
        Rectangle bounds = getBounds();
        int w = Math.max(bounds.width, 1);
        int h = Math.max(bounds.height, 1);
        HDC windowDc = User32.INSTANCE.GetDC(hwnd);
        HDC memoryDc = GDI32.INSTANCE.CreateCompatibleDC(windowDc);
        HBITMAP bitmap = GDI32.INSTANCE.CreateCompatibleBitmap(windowDc, w, h);
        try {
            HANDLE previous = GDI32.INSTANCE.SelectObject(memoryDc, bitmap);
            User32.INSTANCE.PrintWindow(hwnd, memoryDc, PW_RENDERFULLCONTENT);
            GDI32.INSTANCE.SelectObject(memoryDc, previous);
            WinGDI.BITMAPINFO info = new WinGDI.BITMAPINFO();
            info.bmiHeader.biWidth = w;
            info.bmiHeader.biHeight = -h;
            info.bmiHeader.biPlanes = 1;
            info.bmiHeader.biBitCount = 32;
            info.bmiHeader.biCompression = WinGDI.BI_RGB;
            Memory pixels = new Memory((long) w * h * 4);
            GDI32.INSTANCE.GetDIBits(windowDc, bitmap, 0, h, pixels, info, WinGDI.DIB_RGB_COLORS);
            BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            image.setRGB(0, 0, w, h, pixels.getIntArray(0, w * h), 0, w);
            return image;
        } finally {
            GDI32.INSTANCE.DeleteObject(bitmap);
            GDI32.INSTANCE.DeleteDC(memoryDc);
            User32.INSTANCE.ReleaseDC(hwnd, windowDc);
        }
    }

    @Override
    public ScreenImage capture() {
        return capture(getBounds());
    }

    @Override
    public ScreenImage capture(Region reg) {
        return capture(reg.x, reg.y, reg.w, reg.h);
    }

    @Override
    public ScreenImage capture(Rectangle rect) {
        return capture(rect.x, rect.y, rect.width, rect.height);
    }

    @Override
    public ScreenImage capture(int x, int y, int w, int h) {
        BufferedImage image = new BufferedImage(Math.max(w, 1), Math.max(h, 1), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.drawImage(captureWindow(), -x, -y, null);
        graphics.dispose();
        lastScreenImage = new ScreenImage(new Rectangle(x, y, w, h), image);
        return lastScreenImage;
    }

    @Override
    public ScreenImage userCapture(String message) {
        return null;
    }

    @Override
    public ScreenImage getLastScreenImageFromScreen() {
        return lastScreenImage;
    }

    @Override
    public String getLastScreenImageFile(String path, String name) throws IOException {
        return lastScreenImage == null ? null : lastScreenImage.getFile(path, name);
    }

    @Override
    public int getID() {
        return 0;
    }

    @Override
    public int getIdFromPoint(int x, int y) {
        return 0;
    }

    @Override
    public String getIDString() {
        return "Minecraft window " + Pointer.nativeValue(hwnd.getPointer());
    }

    @Override
    public IRobot getRobot() {
        return robot;
    }

    @Override
    protected <PSIMRL> Location getLocationFromTarget(PSIMRL target) throws FindFailed {
        Location location = super.getLocationFromTarget(target);
        return location == null ? null : location.setOtherScreen(this);
    }

    @Override
    public Region setOther(Region element) {
        return element.setOtherScreen(this);
    }

    @Override
    public Location setOther(Location element) {
        return element.setOtherScreen(this);
    }

    @Override
    public Location newLocation(int x, int y) {
        return new Location(x, y).setOtherScreen(this);
    }

    @Override
    public Location newLocation(Location loc) {
        return newLocation(loc.x, loc.y);
    }

    @Override
    public Region newRegion(int x, int y, int w, int h) {
        return Region.create(x, y, w, h, this).setOtherScreen(this);
    }

    @Override
    public Region newRegion(Location loc, int w, int h) {
        return newRegion(loc.x, loc.y, w, h);
    }

    @Override
    public Region newRegion(Region reg) {
        return newRegion(reg.x, reg.y, reg.w, reg.h);
    }

    private static long pack(int low, int high) {
        return ((long) (high & 0xFFFF) << 16) | (low & 0xFFFF);
    }

    private static int toWindowsKey(int javaCode) {
        switch (javaCode) {
            case KeyEvent.VK_ENTER:
                return 0x0D;
            case KeyEvent.VK_DELETE:
                return 0x2E;
            case KeyEvent.VK_INSERT:
                return 0x2D;
            case KeyEvent.VK_META:
            case KeyEvent.VK_WINDOWS:
                return VK_LWIN;
            case KeyEvent.VK_PRINTSCREEN:
                return 0x2C;
            case KeyEvent.VK_CONTEXT_MENU:
                return 0x5D;
            case KeyEvent.VK_SEMICOLON:
                return 0xBA;
            case KeyEvent.VK_EQUALS:
                return 0xBB;
            case KeyEvent.VK_COMMA:
                return 0xBC;
            case KeyEvent.VK_MINUS:
                return 0xBD;
            case KeyEvent.VK_PERIOD:
                return 0xBE;
            case KeyEvent.VK_SLASH:
                return 0xBF;
            case KeyEvent.VK_BACK_QUOTE:
                return 0xC0;
            case KeyEvent.VK_OPEN_BRACKET:
                return 0xDB;
            case KeyEvent.VK_BACK_SLASH:
                return 0xDC;
            case KeyEvent.VK_CLOSE_BRACKET:
                return 0xDD;
            case KeyEvent.VK_QUOTE:
                return 0xDE;
            default:
                if (javaCode >= KeyEvent.VK_F13 && javaCode <= KeyEvent.VK_F24) {
                    return 0x7C + javaCode - KeyEvent.VK_F13;
                }
                return javaCode;
        }
    }

    private static int leftVariant(int vk) {
        switch (vk) {
            case VK_SHIFT:
                return 0xA0;
            case VK_CONTROL:
                return 0xA2;
            case VK_MENU:
                return 0xA4;
            default:
                return vk;
        }
    }

    private static boolean isModifier(int vk) {
        return vk == VK_SHIFT || vk == VK_CONTROL || vk == VK_MENU || vk == VK_LWIN;
    }

    private static boolean isText(char c) {
        return c >= ' ' && c != 0x7F && (c < '\ue000' || c > '\uf8ff');
    }

    private final class WindowRobot implements IRobot {
        private int mouseX;
        private int mouseY;
        private int buttons;
        private boolean draggedSincePress;
        private int attachedThread;
        private final Set<Integer> heldModifiers = new LinkedHashSet<>();
        private final List<Integer> heldCodes = new ArrayList<>();
        private String heldChars = "";

        WindowRobot() {
            Rectangle bounds = getBounds();
            mouseX = bounds.width / 2;
            mouseY = bounds.height / 2;
        }

        private void post(int msg, long wParam, long lParam) {
            User32.INSTANCE.PostMessage(hwnd, sdlInput ? SDL_TEST_MESSAGE_BASE + msg : msg, new WPARAM(wParam), new LPARAM(lParam));
        }

        private void send() {
            User32.INSTANCE.SendMessageTimeout(hwnd, 0, new WPARAM(0), new LPARAM(0), SMTO_ABORTIFHUNG, 3000, null);
        }

        // Minecraft polls messages once per frame, and a send that had to wait landed in a later poll than everything posted before it
        private void waitFrames(int frames) {
            send();
            for (int i = 0; i < frames; i++) {
                for (int tries = 0; tries < 100; tries++) {
                    long start = System.nanoTime();
                    send();
                    if (System.nanoTime() - start >= 2_000_000L) {
                        break;
                    }
                    delay(5);
                }
            }
        }

        // GLFW maps keys by scancode; a zero virtual key keeps TranslateMessage from adding a layout-dependent WM_CHAR
        private void postKey(int vk, int scancode, boolean extended, boolean down) {
            long lParam = 1L | ((long) (scancode & 0xFF) << 16) | (extended ? 1L << 24 : 0L) | (down ? 0L : 3L << 30);
            post(down ? WM_KEYDOWN : WM_KEYUP, vk, lParam);
        }

        private void pressKey(int javaCode, boolean down) {
            int vk = toWindowsKey(javaCode);
            if (down && isModifier(vk)) {
                holdModifier(vk, true);
            }
            postKey(vk, User32.INSTANCE.MapVirtualKey(vk, MAPVK_VK_TO_VSC), EXTENDED_KEYS.contains(vk), down);
            delay(EVENT_DELAY_MS);
            if (!down && isModifier(vk)) {
                holdModifier(vk, false);
            }
        }

        // Posted messages leave the thread key state alone, and GLFW reads Shift/Ctrl/Alt from it, so share it through an input attachment
        private void holdModifier(int vk, boolean held) {
            if (sdlInput) {
                if (held) {
                    heldModifiers.add(vk);
                } else {
                    heldModifiers.remove(vk);
                }
                return;
            }
            int windowThread = User32.INSTANCE.GetWindowThreadProcessId(hwnd, null);
            if (held) {
                heldModifiers.add(vk);
                if (attachedThread == 0) {
                    User32.INSTANCE.PeekMessage(new MSG(), null, 0, 0, 0);
                    int me = Kernel32.INSTANCE.GetCurrentThreadId();
                    if (!User32.INSTANCE.AttachThreadInput(me, windowThread, true)) {
                        throw new IllegalStateException("AttachThreadInput failed with error " + Native.getLastError());
                    }
                    attachedThread = me;
                }
            } else {
                // The events posted while it was held must be handled before the key state goes back
                waitFrames(1);
                heldModifiers.remove(vk);
            }
            byte[] state = new byte[256];
            User32.INSTANCE.GetKeyboardState(state);
            byte value = (byte) (held ? 0x80 : 0);
            state[vk] = value;
            state[leftVariant(vk)] = value;
            User32.INSTANCE.SetKeyboardState(state);
            if (heldModifiers.isEmpty() && attachedThread != 0) {
                User32.INSTANCE.AttachThreadInput(attachedThread, windowThread, false);
                attachedThread = 0;
            }
        }

        private int modifierFlags() {
            return (heldModifiers.contains(VK_SHIFT) ? MK_SHIFT : 0) | (heldModifiers.contains(VK_CONTROL) ? MK_CONTROL : 0);
        }

        private void typeText(char c, KeyMode mode) {
            int index = US_KEYS.indexOf(Character.toLowerCase(c));
            int scancode = index < 0 ? 0 : US_SCANCODES[index];
            if (mode != KeyMode.RELEASE_ONLY) {
                if (scancode != 0) {
                    postKey(0, scancode, false, true);
                }
                // Right behind its key, like TranslateMessage, so a key that opens a screen cannot also type into it
                if (!heldModifiers.contains(VK_CONTROL) && !heldModifiers.contains(VK_MENU)) {
                    post(WM_CHAR, heldModifiers.contains(VK_SHIFT) ? Character.toUpperCase(c) : c, 1);
                }
                delay(EVENT_DELAY_MS);
            }
            if (mode != KeyMode.PRESS_ONLY && scancode != 0) {
                postKey(0, scancode, false, false);
                delay(EVENT_DELAY_MS);
            }
        }

        @Override
        public void typeChar(char character, KeyMode mode) {
            if (isText(character)) {
                typeText(character, mode);
                return;
            }
            int[] codes = Key.toJavaKeyCode(character);
            if (mode != KeyMode.RELEASE_ONLY) {
                for (int code : codes) {
                    pressKey(code, true);
                }
            }
            if (mode != KeyMode.PRESS_ONLY) {
                for (int i = codes.length - 1; i >= 0; i--) {
                    pressKey(codes[i], false);
                }
            }
        }

        @Override
        public void typeKey(int key) {
            pressKey(key, true);
            pressKey(key, false);
        }

        @Override
        public void keyDown(String keys) {
            for (char c : keys.toCharArray()) {
                if (heldChars.indexOf(c) < 0) {
                    typeChar(c, KeyMode.PRESS_ONLY);
                    heldChars += c;
                }
            }
        }

        @Override
        public void keyUp(String keys) {
            for (char c : keys.toCharArray()) {
                int pos = heldChars.indexOf(c);
                if (pos >= 0) {
                    typeChar(c, KeyMode.RELEASE_ONLY);
                    heldChars = heldChars.substring(0, pos) + heldChars.substring(pos + 1);
                }
            }
        }

        @Override
        public void keyDown(int code) {
            if (!heldCodes.contains(code)) {
                pressKey(code, true);
                heldCodes.add(code);
            }
        }

        @Override
        public void keyUp(int code) {
            if (heldCodes.remove(Integer.valueOf(code))) {
                pressKey(code, false);
            }
        }

        @Override
        public void keyUp() {
            keyUp(heldChars);
            for (int code : new ArrayList<>(heldCodes)) {
                keyUp(code);
            }
        }

        @Override
        public void pressModifiers(int modifiers) {
            if ((modifiers & 1) != 0) {
                pressKey(KeyEvent.VK_SHIFT, true);
            }
            if ((modifiers & 2) != 0) {
                pressKey(KeyEvent.VK_CONTROL, true);
            }
            if ((modifiers & 8) != 0) {
                pressKey(KeyEvent.VK_ALT, true);
            }
            if ((modifiers & 4) != 0) {
                pressKey(KeyEvent.VK_WINDOWS, true);
            }
        }

        @Override
        public void releaseModifiers(int modifiers) {
            if ((modifiers & 4) != 0) {
                pressKey(KeyEvent.VK_WINDOWS, false);
            }
            if ((modifiers & 8) != 0) {
                pressKey(KeyEvent.VK_ALT, false);
            }
            if ((modifiers & 2) != 0) {
                pressKey(KeyEvent.VK_CONTROL, false);
            }
            if ((modifiers & 1) != 0) {
                pressKey(KeyEvent.VK_SHIFT, false);
            }
        }

        @Override
        public void typeStarts() {
        }

        // A typed key can open a screen on the next tick, which the following text has to reach
        @Override
        public void typeEnds() {
            waitFrames(0);
            delay(TICK_MS);
            waitFrames(2);
        }

        // Windows posts WM_MOUSELEAVE after each move since the real cursor is elsewhere, so GLFW reports an enter on the next
        @Override
        public void mouseMove(int x, int y) {
            draggedSincePress |= buttons != 0 && (x != mouseX || y != mouseY);
            int[] offset = clientOffset();
            long wParam = buttons | modifierFlags();
            // Minecraft takes no movement from the first move after an enter, so a primer next to the last position takes that skip
            int primerX = mouseX + (x == mouseX + 1 && y == mouseY ? -1 : 1);
            post(WM_MOUSEMOVE, wParam, pack(primerX - offset[0], mouseY - offset[1]));
            post(WM_MOUSEMOVE, wParam, pack(x - offset[0], y - offset[1]));
            mouseX = x;
            mouseY = y;
        }

        // Accepts both Mouse (16/8/4) and Button (1024/2048/4096) masks
        private int toWindowsButtons(int sikuliButtons) {
            return ((sikuliButtons & (16 | 1024)) != 0 ? MK_LBUTTON : 0)
                    | ((sikuliButtons & (8 | 2048)) != 0 ? MK_MBUTTON : 0)
                    | ((sikuliButtons & (4 | 4096)) != 0 ? MK_RBUTTON : 0);
        }

        private void postButtons(int windowsButtons, boolean down) {
            int[] offset = clientOffset();
            long lParam = pack(mouseX - offset[0], mouseY - offset[1]);
            int[][] messages = {{MK_LBUTTON, 0x201}, {MK_RBUTTON, 0x204}, {MK_MBUTTON, 0x207}};
            for (int[] message : messages) {
                if ((windowsButtons & message[0]) != 0) {
                    buttons = down ? buttons | message[0] : buttons & ~message[0];
                    post(down ? message[1] : message[1] + 1, buttons | modifierFlags(), lParam);
                    delay(EVENT_DELAY_MS);
                }
            }
        }

        @Override
        public void mouseDown(int sikuliButtons) {
            draggedSincePress = false;
            postButtons(toWindowsButtons(sikuliButtons), true);
        }

        // Minecraft drops a drag whose moves arrive in the same poll as the release, as during a stalled frame
        @Override
        public int mouseUp(int sikuliButtons) {
            if (draggedSincePress) {
                waitFrames(1);
                draggedSincePress = false;
            }
            postButtons(sikuliButtons == 0 ? buttons : toWindowsButtons(sikuliButtons) & buttons, false);
            return ((buttons & MK_LBUTTON) != 0 ? 16 : 0) | ((buttons & MK_MBUTTON) != 0 ? 8 : 0) | ((buttons & MK_RBUTTON) != 0 ? 4 : 0);
        }

        @Override
        public void mouseReset() {
            mouseUp(0);
        }

        @Override
        public void clickStarts() {
        }

        @Override
        public void clickEnds() {
        }

        @Override
        public void smoothMove(Location dest) {
            smoothMove(newLocation(mouseX, mouseY), dest, (long) (Settings.MoveMouseDelay * 1000.0F));
        }

        // Eases out over the given time like SikuliX's desktop robot, so drags pass through intermediate positions
        @Override
        public void smoothMove(Location src, Location dest, long ms) {
            if (ms > 0 && (src.x != dest.x || src.y != dest.y)) {
                long start = System.nanoTime();
                double t;
                while ((t = (System.nanoTime() - start) / 1e6 / ms) < 1) {
                    double eased = 1 - Math.pow(1 - t, 4);
                    mouseMove(src.x + (int) Math.round((dest.x - src.x) * eased), src.y + (int) Math.round((dest.y - src.y) * eased));
                    delay(10);
                }
            }
            mouseMove(dest.x, dest.y);
        }

        // Java's wheel steps are positive toward the user, Windows deltas are positive away from them
        @Override
        public void mouseWheel(int steps) {
            int[] offset = clientOffset();
            long wParam = pack(buttons | modifierFlags(), -steps * 120);
            post(WM_MOUSEWHEEL, wParam, pack(offset[2] + mouseX - offset[0], offset[3] + mouseY - offset[1]));
        }

        @Override
        public ScreenImage captureScreen(Rectangle rect) {
            return capture(rect);
        }

        // Two frames have polled the events and rendered their result, so the next capture shows it
        @Override
        public void waitForIdle() {
            waitFrames(2);
        }

        @Override
        public void delay(int ms) {
            if (ms <= 0) {
                return;
            }
            try {
                Thread.sleep(ms);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public void setAutoDelay(int ms) {
        }

        @Override
        public Color getColorAt(int x, int y) {
            return new Color(capture(x, y, 1, 1).getImage().getRGB(0, 0));
        }

        @Override
        public void cleanup() {
            keyUp();
            mouseUp(0);
        }

        @Override
        public boolean isRemote() {
            return true;
        }

        @Override
        public IScreen getScreen() {
            return MinecraftWindow.this;
        }
    }
}
