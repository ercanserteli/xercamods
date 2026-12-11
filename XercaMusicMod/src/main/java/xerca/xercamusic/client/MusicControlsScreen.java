package xerca.xercamusic.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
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
import org.lwjgl.glfw.GLFW;

import java.util.List;

// Rebinds the controls of the GUI it is shown over like the vanilla key binds screen, while that GUI stays open beneath it
final class MusicControlsScreen extends Screen {
    private static final int HEADER_HEIGHT = 44;
    private final Screen parent;
    private final Runnable closeParent;
    private final List<Bindable> controls;
    private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this, HEADER_HEIGHT, HeaderAndFooterLayout.DEFAULT_HEADER_AND_FOOTER_HEIGHT);
    @Nullable Bindable selected;
    private @Nullable ControlList list;
    private @Nullable Button resetAllButton;
    private boolean returning;

    // closeParent finishes closing the parent when this screen is replaced by anything but the parent
    MusicControlsScreen(Screen parent, Runnable closeParent, List<? extends Bindable> controls) {
        super(Component.translatable("note.controls.title"));
        this.parent = parent;
        this.closeParent = closeParent;
        this.controls = List.copyOf(controls);
    }

    @Override
    protected void init() {
        layout.addTitleHeader(title, font);
        list = layout.addToContents(new ControlList(minecraft));
        LinearLayout footer = layout.addToFooter(LinearLayout.horizontal().spacing(8));
        resetAllButton = footer.addChild(Button.builder(Component.translatable("controls.resetAll"), button -> {
            ClientConfig.resetBindings(controls);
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

    @Override
    public void onClose() {
        returning = true;
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public void removed() {
        if (!returning) {
            closeParent.run();
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        Bindable control = selected;
        if (control == null) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            bind(control, ControlBinding.UNBOUND);
        } else if (!control.isDrag() && !ControlBinding.isModifierKey(keyCode) && !isGlobalKey(keyCode, scanCode)) {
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
        Bindable control = selected;
        if (control != null) {
            if (control.isDrag()) {
                if (button < MusicControl.DRAG_BUTTONS) {
                    bind(control, ControlBinding.mouse(button, ControlBinding.heldModifiers()));
                }
                return true;
            }
            // A key control takes no mouse button, so a click stops waiting for its key and goes on to what it clicked
            selected = null;
            refresh();
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);
        Bindable control = selected;
        if (control != null) {
            Component hint = Component.translatable(control.isDrag() ? "note.controls.pressDrag" : "note.controls.pressKey");
            guiGraphics.drawCenteredString(font, hint, width / 2, HEADER_HEIGHT - 12, 0xFFFFFF55);
        }
    }

    private void bind(Bindable control, ControlBinding binding) {
        ClientConfig.setBinding(control, binding);
        selected = null;
        refresh();
    }

    private void refresh() {
        if (list != null) {
            list.children().forEach(Entry::refresh);
        }
        if (resetAllButton != null) {
            boolean anyChanged = false;
            for (Bindable control : controls) {
                anyChanged |= !control.binding().equals(control.defaultBinding());
            }
            resetAllButton.active = anyChanged;
        }
    }

    private final class ControlList extends ContainerObjectSelectionList<Entry> {
        ControlList(Minecraft minecraft) {
            super(minecraft, MusicControlsScreen.this.width, layout.getContentHeight(), layout.getHeaderHeight(), 20);
            String category = "";
            for (Bindable control : controls) {
                String controlCategory = control.category().getString();
                if (!controlCategory.equals(category)) {
                    category = controlCategory;
                    addEntry(new CategoryEntry(control.category()));
                }
                addEntry(new ControlEntry(control));
            }
        }

        @Override
        public int getRowWidth() {
            return 340;
        }

        int rowRight() {
            return getScrollbarPosition() - 10;
        }
    }

    private abstract static class Entry extends ContainerObjectSelectionList.Entry<Entry> {
        // A row's hitbox starts at its top, and its content starts this far below like in newer versions
        static final int CONTENT_PADDING = 2;

        abstract void refresh();
    }

    private final class CategoryEntry extends Entry {
        private final Component name;

        CategoryEntry(Component name) {
            this.name = name;
        }

        @Override
        public void render(GuiGraphics guiGraphics, int index, int top, int left, int width, int height, int mouseX, int mouseY, boolean isHovering, float partialTick) {
            int contentTop = top + CONTENT_PADDING;
            guiGraphics.drawCenteredString(font, name, left + width / 2, contentTop + height - font.lineHeight - 1, 0xFFFFFFFF);
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return List.of();
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return List.of();
        }

        @Override
        void refresh() {
            // Category names do not change
        }
    }

    private final class ControlEntry extends Entry {
        private final Bindable control;
        private final Button changeButton;
        private final Button resetButton;
        private boolean conflicting;

        ControlEntry(Bindable control) {
            this.control = control;
            this.changeButton = Button.builder(Component.empty(), button -> {
                selected = control;
                refresh();
            }).bounds(0, 0, 120, 20).build();
            this.resetButton = Button.builder(Component.translatable("controls.reset"),
                    button -> bind(control, control.defaultBinding())).bounds(0, 0, 50, 20).build();
        }

        @Override
        public void render(GuiGraphics guiGraphics, int index, int top, int left, int width, int height, int mouseX, int mouseY, boolean isHovering, float partialTick) {
            ControlList controlList = requireList();
            int contentTop = top + CONTENT_PADDING;
            int y = contentTop - 2;
            resetButton.setPosition(controlList.rowRight() - resetButton.getWidth(), y);
            changeButton.setPosition(resetButton.getX() - 5 - changeButton.getWidth(), y);
            resetButton.render(guiGraphics, mouseX, mouseY, partialTick);
            changeButton.render(guiGraphics, mouseX, mouseY, partialTick);
            guiGraphics.drawString(font, control.label(), left, contentTop + height / 2 - font.lineHeight / 2, 0xFFFFFFFF);
            if (conflicting) {
                int x = changeButton.getX() - 6;
                guiGraphics.fill(x, contentTop - 1, x + 3, contentTop + height, 0xFFFF5555);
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

        @Override
        void refresh() {
            ControlBinding binding = control.binding();
            Component name = binding.displayName(false);
            resetButton.active = !binding.equals(control.defaultBinding());
            MutableComponent others = Component.empty();
            conflicting = false;
            if (!binding.isUnbound()) {
                for (Bindable other : controls) {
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

    private ControlList requireList() {
        return GuiMusicSheet.requireWidget(list, "list");
    }
}
