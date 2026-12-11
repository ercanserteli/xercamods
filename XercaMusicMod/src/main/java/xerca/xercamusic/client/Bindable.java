package xerca.xercamusic.client;

import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.stream.Stream;

// Something the controls screen binds and the client config saves: a named control or a note key
sealed interface Bindable permits MusicControl, NoteKey {
    // The name the binding is saved under in the client config
    String id();

    Component category();

    Component label();

    ControlBinding defaultBinding();

    boolean isDrag();

    default ControlBinding binding() {
        return ClientConfig.binding(this);
    }

    // Drags take one of the three mouse buttons, and every other control a key
    default boolean accepts(ControlBinding binding) {
        if (binding.isUnbound()) {
            return true;
        }
        int value = binding.key().getValue();
        return isDrag() ? binding.isMouse() && value >= 0 && value < MusicControl.DRAG_BUTTONS : !binding.isMouse();
    }

    default boolean matchesKey(int keyCode, int scanCode, int modifiers) {
        return !isDrag() && binding().matchesKey(keyCode, scanCode, modifiers);
    }

    static List<Bindable> all() {
        return Stream.of(List.of(MusicControl.values()), NoteKey.SHEET, NoteKey.INSTRUMENT).<Bindable>flatMap(List::stream).toList();
    }
}
