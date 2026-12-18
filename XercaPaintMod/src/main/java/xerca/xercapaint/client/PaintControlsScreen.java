package xerca.xercapaint.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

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
    private @Nullable StringWidget prompt;
    private boolean returning;

    // closeParent finishes closing the parent when this screen is replaced by anything but the parent
    PaintControlsScreen(Screen parent, Runnable closeParent) {
        super(Component.translatable("canvas.controls.title"));
        this.parent = parent;
        this.closeParent = closeParent;
    }

    @Override
    protected void init() {
        // Made here, since a 1.21.1 screen has no font before init
        prompt = new ScrollingLabel(Component.translatable("canvas.controls.pressKey").withStyle(ChatFormatting.YELLOW), font);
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
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        PaintControl control = selected;
        if (control == null) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (keyCode == InputConstants.KEY_ESCAPE) {
            bind(control, ControlBinding.UNBOUND);
        } else if (!ControlBinding.isModifierKey(keyCode) && !isGlobalKey(keyCode, scanCode)) {
            bind(control, new ControlBinding(InputConstants.getKey(keyCode, scanCode), modifiers));
        }
        return true;
    }

    // Minecraft takes presses of its fullscreen and screenshot keys before any screen, so only a held key's repeats get here
    private boolean isGlobalKey(int keyCode, int scanCode) {
        return minecraft.options.keyFullscreen.matches(keyCode, scanCode) || minecraft.options.keyScreenshot.matches(keyCode, scanCode);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (selected != null) {
            // Controls take no mouse button, so a click stops waiting for a key and goes on to what it clicked
            selected = null;
            refresh();
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);
        if (selected != null && prompt != null) {
            // Scrolls when wider than the screen, as on the narrowest screens
            prompt.setWidth(Math.min(font.width(prompt.getMessage()), width - 20));
            prompt.setPosition((width - prompt.getWidth()) / 2, HEADER_HEIGHT - 12);
            prompt.render(guiGraphics, mouseX, mouseY, partialTick);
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
                this.label = new ScrollingLabel(control.label(), font);
                this.changeButton = Button.builder(Component.empty(), button -> {
                    selected = control;
                    PaintControlsScreen.this.refresh();
                }).bounds(0, 0, 120, 20).build();
                this.resetButton = Button.builder(Component.translatable("controls.reset"),
                        button -> bind(control, control.defaultBinding())).bounds(0, 0, 50, 20).build();
            }

            @Override
            public void render(GuiGraphics guiGraphics, int index, int top, int left, int width, int height, int mouseX, int mouseY, boolean isHovering, float partialTick) {
                int y = top;
                resetButton.setPosition(getScrollbarPosition() - 10 - resetButton.getWidth(), y);
                changeButton.setPosition(resetButton.getX() - 5 - changeButton.getWidth(), y);
                resetButton.render(guiGraphics, mouseX, mouseY, partialTick);
                changeButton.render(guiGraphics, mouseX, mouseY, partialTick);
                // A label too long for the room left of its key scrolls, like a long button message
                label.setWidth(Math.min(font.width(label.getMessage()), changeButton.getX() - 8 - left));
                label.setPosition(left, top + 2 + height / 2 - font.lineHeight / 2);
                label.render(guiGraphics, mouseX, mouseY, partialTick);
                if (conflicting) {
                    int x = changeButton.getX() - 6;
                    guiGraphics.fill(x, top + 1, x + 3, top + 2 + height, 0xFFFF5555);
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

    // 1.21.1's StringWidget clips a long message and shifts it off-centre, so this one scrolls it within its width instead
    private static final class ScrollingLabel extends StringWidget {
        ScrollingLabel(Component message, Font font) {
            super(message, font);
        }

        @Override
        public void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
            renderScrollingString(guiGraphics, getFont(), getMessage(), getX(), getY(), getX() + getWidth(), getY() + getHeight(), getColor());
        }
    }
}
