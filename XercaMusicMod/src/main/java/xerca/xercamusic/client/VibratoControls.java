package xerca.xercamusic.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import xerca.xercamusic.common.NoteEvent;

import java.util.function.ObjDoubleConsumer;

/**
 * The vibrato on/off button, a preview of its wave and its four sliders, stacked in a column inside an edit box.
 */
abstract class VibratoControls {
    static final int WIDTH = 94;
    // Offsets below the top of the vibrato button
    static final int PREVIEW_Y = 12;
    private static final int DEPTH_Y = 27;
    private static final int RATE_Y = 38;
    private static final int DELAY_Y = 49;
    private static final int FADE_Y = 60;
    // Space from the top of the vibrato button to the bottom of the box, with the vibrato off and on
    static final int COLLAPSED_HEIGHT = 14;
    static final int EXPANDED_HEIGHT = 74;
    static final int PREVIEW_HEIGHT = 13;
    // Pixels the preview wave swings at full depth, keeping a 1px margin inside the preview row
    static final int PREVIEW_AMPLITUDE = (PREVIEW_HEIGHT - 3) / 2;
    // The preview draws a note this long, so the rate reads as the number of wobbles across it
    private static final float PREVIEW_SECONDS = 1.0f;

    final Button button;
    final BetterSlider sliderDepth;
    final BetterSlider sliderRate;
    final BetterSlider sliderDelay;
    final BetterSlider sliderFade;

    VibratoControls() {
        button = Button.builder(Component.empty(), pressed -> {
            beforeEdit();
            NoteEvent event = target();
            event.setVibratoEnabled(!event.hasVibrato());
            afterToggle();
        }).bounds(0, 0, WIDTH, 10).build();
        sliderDepth = slider("note.vibrato.depth", "c",
                NoteEvent.MIN_VIBRATO_DEPTH_CENTS, NoteEvent.MAX_VIBRATO_DEPTH_CENTS, NoteEvent.DEFAULT_VIBRATO_DEPTH_CENTS, 5,
                (event, cents) -> event.setVibratoDepthCents((int) Math.round(cents)));
        sliderRate = slider("note.vibrato.rate", "Hz",
                NoteEvent.MIN_VIBRATO_RATE_TENTHS_HZ / 10.0, NoteEvent.MAX_VIBRATO_RATE_TENTHS_HZ / 10.0,
                NoteEvent.DEFAULT_VIBRATO_RATE_TENTHS_HZ / 10.0, 0.5,
                (event, hz) -> event.setVibratoRateTenthsHz((int) Math.round(hz * 10.0)));
        sliderDelay = slider("note.vibrato.delay", "%",
                0, NoteEvent.MAX_VIBRATO_ENVELOPE_PERCENT, NoteEvent.DEFAULT_VIBRATO_DELAY_PERCENT, 5,
                (event, percent) -> event.setVibratoDelayPercent((int) Math.round(percent)));
        sliderFade = slider("note.vibrato.fade", "%",
                0, NoteEvent.MAX_VIBRATO_ENVELOPE_PERCENT, NoteEvent.DEFAULT_VIBRATO_FADE_PERCENT, 5,
                (event, percent) -> event.setVibratoFadePercent((int) Math.round(percent)));
    }

    private BetterSlider slider(String label, String unit, double min, double max, double initial, double step,
                                ObjDoubleConsumer<NoteEvent> apply) {
        return new BetterSlider(0, 0, WIDTH, 10, Component.translatable(label), Component.literal(unit), min, max, initial, step, true) {
            @Override
            public void applyValue() {
                beforeEdit();
                apply.accept(target(), getValue());
                afterSliderEdit();
            }
        };
    }

    /**
     * The note whose vibrato these controls show and change.
     */
    abstract NoteEvent target();

    /**
     * Runs after the button turns the target's vibrato on or off.
     */
    abstract void afterToggle();

    /**
     * Runs before each change, while the target still has its old vibrato.
     */
    void beforeEdit() {
    }

    /**
     * Runs after a slider changes the target's vibrato.
     */
    void afterSliderEdit() {
    }

    /**
     * The button's label while the target's vibrato is on or off.
     */
    Component buttonLabel(boolean on) {
        return Component.translatable(on ? "note.vibrato.enabled" : "note.vibrato.disabled");
    }

    AbstractWidget[] widgets() {
        return new AbstractWidget[]{button, sliderDepth, sliderRate, sliderDelay, sliderFade};
    }

    // Moves the sliders to the target's settings, for when the controls start showing another note
    void loadFromTarget() {
        NoteEvent event = target();
        sliderDepth.setSliderValue(event.vibratoDepthCents());
        sliderRate.setSliderValue(event.vibratoRateHz());
        sliderDelay.setSliderValue(event.vibratoDelayPercent());
        sliderFade.setSliderValue(event.vibratoFadePercent());
    }

    // Labels the button and shows the sliders only while the target's vibrato is on
    void refresh() {
        boolean on = target().hasVibrato();
        button.setMessage(buttonLabel(on));
        for (BetterSlider slider : new BetterSlider[]{sliderDepth, sliderRate, sliderDelay, sliderFade}) {
            slider.setVisible(on);
            slider.active = on;
        }
    }

    int height() {
        return target().hasVibrato() ? EXPANDED_HEIGHT : COLLAPSED_HEIGHT;
    }

    // Puts the button's top left corner at (x, y), with the preview and sliders below it
    void layout(int x, int y) {
        button.setPosition(x, y);
        sliderDepth.setPosition(x, y + DEPTH_Y);
        sliderRate.setPosition(x, y + RATE_Y);
        sliderDelay.setPosition(x, y + DELAY_Y);
        sliderFade.setPosition(x, y + FADE_Y);
    }

    @Nullable Component hoveredTooltip() {
        if (sliderDepth.isVisible() && sliderDepth.isHovered()) {
            return Component.translatable("note.vibrato.depthTooltip");
        } else if (sliderRate.isVisible() && sliderRate.isHovered()) {
            return Component.translatable("note.vibrato.rateTooltip");
        } else if (sliderDelay.isVisible() && sliderDelay.isHovered()) {
            return Component.translatable("note.vibrato.delayTooltip");
        } else if (sliderFade.isVisible() && sliderFade.isHovered()) {
            return Component.translatable("note.vibrato.fadeTooltip");
        }
        return null;
    }

    // A sample note of the given volume with the target's vibrato drawn over it; redrawn every frame, so slider edits show at once.
    void renderPreview(GuiGraphicsExtractor guiGraphics, byte volume) {
        NoteEvent event = target();
        if (!event.hasVibrato()) {
            return;
        }
        int x = button.getX();
        int centerY = button.getY() + PREVIEW_Y + PREVIEW_HEIGHT / 2;
        int right = x + WIDTH;
        guiGraphics.fill(x, centerY - 2, right, centerY + 3, 0xFF000000);
        guiGraphics.fill(x + 1, centerY - 1, right - 1, centerY + 2, 0xFF000000 | GuiMusicSheet.noteFillRgb(volume));

        int[] offsets = previewOffsets(event, WIDTH - 2);
        int prevY = centerY - offsets[0];
        for (int i = 0; i < offsets.length; i++) {
            int px = x + 1 + i;
            int py = centerY - offsets[i];
            // Spanning from the previous column's height keeps steep slopes connected.
            guiGraphics.fill(px, Math.min(prevY, py), px + 1, Math.max(prevY, py) + 1, GuiMusicSheet.VIBRATO_WAVE_COLOR);
            prevY = py;
        }
    }

    // How many pixels above the note's centre line the preview wave is in each column (negative is below).
    static int[] previewOffsets(NoteEvent event, int columns) {
        // A square-root scale keeps shallow depths visible on the small preview while full depth still fills it.
        float amplitude = PREVIEW_AMPLITUDE
                * (float) Math.sqrt(event.vibratoDepthCents() / (double) NoteEvent.MAX_VIBRATO_DEPTH_CENTS);
        float delaySeconds = event.vibratoDelayPercent() / 100.0f * PREVIEW_SECONDS;
        float fadeSeconds = event.vibratoFadePercent() / 100.0f * PREVIEW_SECONDS;
        int[] offsets = new int[columns];
        for (int i = 0; i < columns; i++) {
            float noteAgeSeconds = (i + 0.5f) / columns * PREVIEW_SECONDS;
            offsets[i] = Math.round(NoteSound.vibratoOffset(amplitude, event.vibratoRateHz(), delaySeconds, fadeSeconds, noteAgeSeconds));
        }
        return offsets;
    }
}
