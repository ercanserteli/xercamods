package xerca.xercapaint.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jspecify.annotations.Nullable;

import java.util.List;

// Rebinds the canvas editor's keys like the vanilla key binds screen, while the editor stays open beneath it
final class PaintControlsScreen extends Screen {
    private static final int HEADER_HEIGHT = 44;
    final Screen parent;
    private final Runnable closeParent;
    private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this, HEADER_HEIGHT, HeaderAndFooterLayout.DEFAULT_HEADER_AND_FOOTER_HEIGHT);
    @Nullable PaintControl selected;
    private @Nullable ControlList list;
    private @Nullable Button resetAllButton;
    private final StringWidget prompt = new StringWidget(Component.translatable("canvas.controls.pressKey").withStyle(ChatFormatting.YELLOW), font);
    private boolean returning;

    // closeParent finishes closing the parent when this screen is replaced by anything but the parent
    PaintControlsScreen(Screen parent, Runnable closeParent) {
        super(Component.translatable("canvas.controls.title"));
        this.parent = parent;
        this.closeParent = closeParent;
    }

    @Override
    protected void init() {
        layout.addTitleHeader(title, font);
        list = layout.addToContents(new ControlList(minecraft));
        LinearLayout footer = layout.addToFooter(LinearLayout.horizontal().spacing(8));
        resetAllButton = footer.addChild(Button.builder(Component.translatable("controls.resetAll"), button -> {
            ClientConfig.resetBindings();
            selected = null;
            refresh();
        }).build());
        footer.addChild(Button.builder(CommonComponents.GUI_DONE, button -> onClose()).build());
        layout.visitWidgets(this::addRenderableWidget);
        repositionElements();
        refresh();
    }

    @Override
    protected void repositionElements() {
        layout.arrangeElements();
        if (list != null) {
            list.updateSize(width, layout);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return parent.isPauseScreen();
    }

    // The parent keeps ticking beneath, so an editor still closes once it loses its canvas holder
    @Override
    public void tick() {
        parent.tick();
    }

    @Override
    public void onClose() {
        returning = true;
        minecraft.setScreen(parent);
        // Another mod may cancel returning to the editor, and this screen must then still close it when it goes
        returning = minecraft.screen == parent;
    }

    @Override
    public void removed() {
        if (!returning) {
            closeParent.run();
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        PaintControl control = selected;
        if (control == null) {
            return super.keyPressed(event);
        }
        if (event.isEscape()) {
            bind(control, ControlBinding.UNBOUND);
        } else if (!ControlBinding.isModifierKey(event.key()) && !isGlobalKey(event)) {
            bind(control, new ControlBinding(InputConstants.getKey(event), event.modifiers()));
        }
        return true;
    }

    // Minecraft takes presses of its fullscreen and screenshot keys before any screen, so only a held key's repeats get here
    private boolean isGlobalKey(KeyEvent event) {
        return minecraft.options.keyFullscreen.matches(event) || minecraft.options.keyScreenshot.matches(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
        if (selected != null) {
            // Controls take no mouse button, so a click stops waiting for a key and goes on to what it clicked
            selected = null;
            refresh();
        }
        return super.mouseClicked(event, isDoubleClick);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);
        if (selected != null) {
            // Scrolls when wider than the screen, as on the narrowest screens
            prompt.setMaxWidth(width - 20, StringWidget.TextOverflow.SCROLLING);
            prompt.setPosition((width - prompt.getWidth()) / 2, HEADER_HEIGHT - 12);
            prompt.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);
        }
    }

    private void bind(PaintControl control, ControlBinding binding) {
        ClientConfig.setBinding(control, binding);
        selected = null;
        refresh();
    }

    private void refresh() {
        if (list != null) {
            list.children().forEach(ControlList.ControlEntry::refresh);
        }
        if (resetAllButton != null) {
            boolean anyChanged = false;
            for (PaintControl control : PaintControl.values()) {
                anyChanged |= !control.binding().equals(control.defaultBinding());
            }
            resetAllButton.active = anyChanged;
        }
    }

    private final class ControlList extends ContainerObjectSelectionList<ControlList.ControlEntry> {
        ControlList(Minecraft minecraft) {
            super(minecraft, PaintControlsScreen.this.width, layout.getContentHeight(), layout.getHeaderHeight(), 20);
            for (PaintControl control : PaintControl.values()) {
                addEntry(new ControlEntry(control));
            }
        }

        // Narrower on the smallest screens, so the row and its scroll bar stay on screen
        @Override
        public int getRowWidth() {
            return Math.min(340, width - 40);
        }

        private final class ControlEntry extends ContainerObjectSelectionList.Entry<ControlEntry> {
            private final PaintControl control;
            private final StringWidget label;
            private final Button changeButton;
            private final Button resetButton;
            private boolean conflicting;

            ControlEntry(PaintControl control) {
                this.control = control;
                this.label = new StringWidget(control.label(), font);
                this.changeButton = Button.builder(Component.empty(), button -> {
                    selected = control;
                    PaintControlsScreen.this.refresh();
                }).bounds(0, 0, 120, 20).build();
                this.resetButton = Button.builder(Component.translatable("controls.reset"),
                        button -> bind(control, control.defaultBinding())).bounds(0, 0, 50, 20).build();
            }

            @Override
            public void extractContent(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, boolean isHovering, float partialTick) {
                int y = getContentY() - 2;
                resetButton.setPosition(scrollBarX() - 10 - resetButton.getWidth(), y);
                changeButton.setPosition(resetButton.getX() - 5 - changeButton.getWidth(), y);
                resetButton.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);
                changeButton.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);
                // A label too long for the room left of its key scrolls, like a long button message
                label.setMaxWidth(changeButton.getX() - 8 - getContentX(), StringWidget.TextOverflow.SCROLLING);
                label.setPosition(getContentX(), getContentYMiddle() - font.lineHeight / 2);
                label.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);
                if (conflicting) {
                    int x = changeButton.getX() - 6;
                    guiGraphics.fill(x, getContentY() - 1, x + 3, getContentBottom(), 0xFFFF5555);
                }
            }

            @Override
            public List<? extends GuiEventListener> children() {
                return List.of(changeButton, resetButton);
            }

            @Override
            public List<? extends NarratableEntry> narratables() {
                return List.of(changeButton, resetButton);
            }

            void refresh() {
                ControlBinding binding = control.binding();
                Component name = binding.displayName();
                resetButton.active = !binding.equals(control.defaultBinding());
                MutableComponent others = Component.empty();
                conflicting = false;
                if (!binding.isUnbound()) {
                    for (PaintControl other : PaintControl.values()) {
                        if (other != control && other.binding().equals(binding)) {
                            if (conflicting) {
                                others.append(", ");
                            }
                            conflicting = true;
                            others.append(other.label());
                        }
                    }
                }
                if (conflicting) {
                    name = Component.literal("[ ").append(name.copy().withStyle(ChatFormatting.WHITE)).append(" ]").withStyle(ChatFormatting.RED);
                    changeButton.setTooltip(Tooltip.create(Component.translatable("controls.keybinds.duplicateKeybinds", others)));
                } else {
                    changeButton.setTooltip(null);
                }
                if (selected == control) {
                    name = Component.literal("> ").append(name.copy().withStyle(ChatFormatting.WHITE, ChatFormatting.UNDERLINE))
                            .append(" <").withStyle(ChatFormatting.YELLOW);
                }
                changeButton.setMessage(name);
            }
        }
    }
}
