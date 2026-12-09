package xerca.xercamusic.client;

import net.fabricmc.loader.api.FabricLoader;
import xerca.xercamusic.common.Mod;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

// Client settings kept in the config folder so they survive restarts
final class ClientConfig {
    static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve(Mod.MODID + "-client.properties");
    static final String SHOW_KEY_LABELS = "showKeyLabels";
    static final String SHOW_NOTE_LABELS = "showNoteLabels";
    static final String KEYBOARD_OCTAVE = "keyboardOctave";
    static final String CONTROL_PREFIX = "control.";
    private static boolean showKeyLabels;
    private static boolean showNoteLabels;
    private static int keyboardOctave;
    // Only the controls bound away from their defaults, by their ids
    private static final Map<String, ControlBinding> BINDINGS = new HashMap<>();

    static {
        load();
    }

    private ClientConfig() {
    }

    static boolean showKeyLabels() {
        return showKeyLabels;
    }

    static boolean showNoteLabels() {
        return showNoteLabels;
    }

    static void setShowKeyLabels(boolean value) {
        showKeyLabels = value;
        save();
    }

    static void setShowNoteLabels(boolean value) {
        showNoteLabels = value;
        save();
    }

    static int keyboardOctave() {
        return keyboardOctave;
    }

    static void setKeyboardOctave(int value) {
        keyboardOctave = value;
        save();
    }

    static ControlBinding binding(Bindable control) {
        return BINDINGS.getOrDefault(control.id(), control.defaultBinding());
    }

    static void setBinding(Bindable control, ControlBinding binding) {
        if (binding.equals(control.defaultBinding())) {
            BINDINGS.remove(control.id());
        } else {
            BINDINGS.put(control.id(), binding);
        }
        save();
    }

    static void resetBindings(Collection<? extends Bindable> controls) {
        controls.forEach(control -> BINDINGS.remove(control.id()));
        save();
    }

    static void load() {
        Properties properties = new Properties();
        if (Files.exists(FILE)) {
            try (Reader reader = Files.newBufferedReader(FILE)) {
                properties.load(reader);
            } catch (IOException | IllegalArgumentException e) {
                Mod.LOGGER.warn("Could not read {}", FILE, e);
            }
        }
        showKeyLabels = Boolean.parseBoolean(properties.getProperty(SHOW_KEY_LABELS, "true"));
        showNoteLabels = Boolean.parseBoolean(properties.getProperty(SHOW_NOTE_LABELS, "false"));
        try {
            keyboardOctave = Integer.parseInt(properties.getProperty(KEYBOARD_OCTAVE, "0"));
        } catch (NumberFormatException e) {
            keyboardOctave = 0;
        }
        BINDINGS.clear();
        for (Bindable control : Bindable.all()) {
            String text = properties.getProperty(CONTROL_PREFIX + control.id());
            if (text == null) {
                continue;
            }
            try {
                ControlBinding binding = ControlBinding.parse(text);
                if (control.accepts(binding)) {
                    BINDINGS.put(control.id(), binding);
                } else {
                    Mod.LOGGER.warn("Ignoring {} bound to {}, which it cannot take", control.id(), text);
                }
            } catch (IllegalArgumentException e) {
                Mod.LOGGER.warn("Ignoring {} bound to unknown input {}", control.id(), text);
            }
        }
    }

    private static void save() {
        Properties properties = new Properties();
        properties.setProperty(SHOW_KEY_LABELS, Boolean.toString(showKeyLabels));
        properties.setProperty(SHOW_NOTE_LABELS, Boolean.toString(showNoteLabels));
        properties.setProperty(KEYBOARD_OCTAVE, Integer.toString(keyboardOctave));
        BINDINGS.forEach((id, binding) -> properties.setProperty(CONTROL_PREFIX + id, binding.serialize()));
        try {
            Files.createDirectories(FILE.getParent());
            // Written beside the file and moved over it, so an interrupted save keeps the previous settings
            Path temp = FILE.resolveSibling(FILE.getFileName() + ".tmp");
            try (Writer writer = Files.newBufferedWriter(temp)) {
                properties.store(writer, "XercaMusic client settings");
            }
            Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Mod.LOGGER.warn("Could not save {}", FILE, e);
        }
    }
}
