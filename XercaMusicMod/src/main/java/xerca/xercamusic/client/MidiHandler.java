package xerca.xercamusic.client;

import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;
import xerca.xercamusic.common.Mod;

import javax.sound.midi.MidiDevice;
import javax.sound.midi.MidiMessage;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.MidiUnavailableException;
import javax.sound.midi.Receiver;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Transmitter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.function.Consumer;

public class MidiHandler {
    final ArrayList<MidiDevice> devices = new ArrayList<>();
    final ArrayList<Transmitter> transmitters = new ArrayList<>();
    final Consumer<MidiData> noteOnHandler;
    final Consumer<Integer> noteOffHandler;
    final @Nullable Consumer<GuiMusicSheet.MidiControl> midiControlHandler;
    private volatile int currentOctave;
    // Input already queued for the client thread is dropped once the screen closed its devices
    private volatile boolean closed;
    private static boolean warmUpStarted;

    public MidiHandler(Consumer<MidiData> noteOnHandler, Consumer<Integer> noteOffHandler, @Nullable Consumer<GuiMusicSheet.MidiControl> midiControlHandler) {
        this.noteOnHandler = noteOnHandler;
        this.noteOffHandler = noteOffHandler;
        this.midiControlHandler = midiControlHandler;

        MidiDevice.Info[] infos = MidiSystem.getMidiDeviceInfo();
        for (MidiDevice.Info info : infos) {
            try {
                MidiDevice device = MidiSystem.getMidiDevice(info);
                if (device.getMaxTransmitters() == 0) {
                    continue; // not an input device
                }

                Mod.LOGGER.debug(info);
                device.open();
                Transmitter trans = device.getTransmitter();
                trans.setReceiver(new MidiInputReceiver(device.getDeviceInfo().toString()));
                transmitters.add(trans);
                devices.add(device);

                Mod.LOGGER.debug("{} was opened", device.getDeviceInfo());
            } catch (MidiUnavailableException exception) {
                Mod.LOGGER.debug("Midi unavailable: ", exception);
            }
        }
    }

    public MidiHandler(Consumer<MidiData> noteOnHandler, Consumer<Integer> noteOffHandler) {
        this(noteOnHandler, noteOffHandler, null);
    }

    // The first device query after boot blocks for seconds while Windows starts its MIDI service, so it runs once off the render thread
    public static void warmUp(Minecraft minecraft) {
        // Starts after the game has loaded, so startup runs exactly as it did before the warm-up
        if (warmUpStarted || !minecraft.isGameLoadFinished()) {
            return;
        }
        warmUpStarted = true;
        Thread thread = new Thread(() -> {
            long start = System.nanoTime();
            MidiSystem.getMidiDeviceInfo();
            Mod.LOGGER.debug("MIDI warm-up took {} ms", (System.nanoTime() - start) / 1_000_000);
        }, "XercaMusic MIDI warm-up");
        thread.setDaemon(true);
        thread.start();
    }

    public void setCurrentOctave(int currentOctave) {
        this.currentOctave = currentOctave;
    }

    public void closeDevices() {
        closed = true;
        for (Transmitter t : transmitters) {
            t.close();
        }
        transmitters.clear();

        for (MidiDevice device : devices) {
            if (device.isOpen()) {
                device.close();
            }
        }
        devices.clear();
    }

    public record MidiData(int noteId, float volume) {
    }

    public class MidiInputReceiver implements Receiver {
        public static final int NOTE_ON = 0x90;
        public static final int NOTE_OFF = 0x80;
        public static final int CONTROL = 176;
        public static final int DATA_RECORD = 107;
        public static final int DATA_PREVIEW = 106;
        public static final int DATA_STOP = 105;
        public static final int DATA_END = 104;
        public static final int DATA_BEGINNING = 103;
        static final int ALL_SOUND_OFF = 120;
        static final int ALL_NOTES_OFF = 123;
        static final float YM = 0.7f;
        static final float B = (1.f / YM - 1) * (1.f / YM - 1);
        @SuppressWarnings("unused")
        public final String name;
        // The note each held MIDI key started on each channel, since the octave can change before the key is released
        private final int[][] heldKeys = new int[16][128];

        public MidiInputReceiver(String name) {
            this.name = name;
            for (int[] channelKeys : heldKeys) {
                Arrays.fill(channelKeys, -1);
            }
        }

        private static float volumeCurve(float x) {
            return (float) (Math.pow(B, x) / (B - 1.f) - 1.f / (B - 1.f));
        }

        @SuppressWarnings("FutureReturnValueIgnored")
        private void submitAndCheck(Runnable r) {
            Minecraft.getInstance().submit(() -> {
                        if (!closed) {
                            r.run();
                        }
                    })
                    .whenComplete((v, t) -> {
                        if (t != null) {
                            Mod.LOGGER.error("Midi controller task failed", t);
                        }
                    });
        }

        @Override
        public void send(MidiMessage msg, long timeStamp) {
            if (msg instanceof ShortMessage sm) {
                int command = sm.getCommand();
                // Sequencers send these on stop or panic instead of a note off for each held key
                if (command == CONTROL && (sm.getData1() == ALL_SOUND_OFF || sm.getData1() == ALL_NOTES_OFF)) {
                    releaseChannel(heldKeys[sm.getChannel()]);
                    return;
                }
                if (command == CONTROL && midiControlHandler != null) {
                    int data = sm.getData1();
                    int value = sm.getData2();
                    if (value == 0) {
                        // 0 is button release
                        return;
                    }
                    switch (data) {
                        case DATA_BEGINNING ->
                                submitAndCheck(() -> midiControlHandler.accept(GuiMusicSheet.MidiControl.BEGINNING));
                        case DATA_END -> submitAndCheck(() -> midiControlHandler.accept(GuiMusicSheet.MidiControl.END));
                        case DATA_STOP ->
                                submitAndCheck(() -> midiControlHandler.accept(GuiMusicSheet.MidiControl.STOP));
                        case DATA_PREVIEW ->
                                submitAndCheck(() -> midiControlHandler.accept(GuiMusicSheet.MidiControl.PREVIEW));
                        case DATA_RECORD ->
                                submitAndCheck(() -> midiControlHandler.accept(GuiMusicSheet.MidiControl.RECORD));
                        default -> Mod.LOGGER.info("Unhandled midi control {}", data);
                    }
                    return;
                }

                int[] channelKeys = heldKeys[sm.getChannel()];
                int midiNote = sm.getData1();
                int key = midiNote - 21 + 12 * currentOctave;
                int velocity = sm.getData2();
                Mod.LOGGER.debug("Note message {} key: {} vel: {}", command == NOTE_ON ? "on" : "off", key, velocity);

                if (command == NOTE_ON && velocity > 0) {
                    if (key < 0 || key > 95) {
                        return;
                    }
                    // A second note on for a key still held restarts it, and its single note off must release it
                    releaseKey(channelKeys, midiNote);
                    channelKeys[midiNote] = key;
                    float vel = velocity / 128.0f;
                    float vol = volumeCurve(vel);
                    submitAndCheck(() -> noteOnHandler.accept(new MidiData(key, vol)));
                } else if (command == NOTE_OFF || (command == NOTE_ON && velocity == 0)) {
                    releaseKey(channelKeys, midiNote);
                }
            }
        }

        private void releaseKey(int[] channelKeys, int midiNote) {
            int heldKey = channelKeys[midiNote];
            channelKeys[midiNote] = -1;
            if (heldKey >= 0) {
                submitAndCheck(() -> noteOffHandler.accept(heldKey));
            }
        }

        private void releaseChannel(int[] channelKeys) {
            for (int midiNote = 0; midiNote < channelKeys.length; midiNote++) {
                releaseKey(channelKeys, midiNote);
            }
        }

        @Override
        public void close() {
            // Do nothing
        }
    }
}
