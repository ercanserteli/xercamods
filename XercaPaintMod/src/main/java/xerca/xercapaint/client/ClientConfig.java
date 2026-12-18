package xerca.xercapaint.client;

import net.minecraftforge.fml.loading.FMLPaths;
import xerca.xercapaint.common.XercaPaint;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.EnumMap;
import java.util.Map;
import java.util.Properties;

// Client settings kept in the config folder so they survive restarts
final class ClientConfig {
    static final Path FILE = FMLPaths.CONFIGDIR.get().resolve(XercaPaint.MODID + "-client.properties");
    static final String CONTROL_PREFIX = "control.";
    // Only the controls bound away from their defaults
    private static final Map<PaintControl, ControlBinding> BINDINGS = new EnumMap<>(PaintControl.class);

    static {
        load();
    }

    private ClientConfig() {
    }

    static ControlBinding binding(PaintControl control) {
        ControlBinding binding = BINDINGS.get(control);
        return binding == null ? control.defaultBinding() : binding;
    }

    static void setBinding(PaintControl control, ControlBinding binding) {
        if (binding.equals(control.defaultBinding())) {
            BINDINGS.remove(control);
        } else {
            BINDINGS.put(control, binding);
        }
        save();
    }

    static void resetBindings() {
        BINDINGS.clear();
        save();
    }

    static void load() {
        Properties properties = new Properties();
        if (Files.exists(FILE)) {
            try (Reader reader = Files.newBufferedReader(FILE)) {
                properties.load(reader);
            } catch (IOException | IllegalArgumentException e) {
                XercaPaint.LOGGER.warn("Could not read {}", FILE, e);
            }
        }
        BINDINGS.clear();
        for (PaintControl control : PaintControl.values()) {
            String text = properties.getProperty(CONTROL_PREFIX + control.id());
            if (text == null) {
                continue;
            }
            try {
                BINDINGS.put(control, ControlBinding.parse(text));
            } catch (IllegalArgumentException e) {
                XercaPaint.LOGGER.warn("Ignoring {} bound to unknown key {}", control.id(), text);
            }
        }
    }

    private static void save() {
        Properties properties = new Properties();
        BINDINGS.forEach((control, binding) -> properties.setProperty(CONTROL_PREFIX + control.id(), binding.serialize()));
        try {
            Files.createDirectories(FILE.getParent());
            // Written beside the file and moved over it, so an interrupted save keeps the previous settings
            Path temp = FILE.resolveSibling(FILE.getFileName() + ".tmp");
            try (Writer writer = Files.newBufferedWriter(temp)) {
                properties.store(writer, "XercaPaint client settings");
            }
            Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            XercaPaint.LOGGER.warn("Could not save {}", FILE, e);
        }
    }
}
