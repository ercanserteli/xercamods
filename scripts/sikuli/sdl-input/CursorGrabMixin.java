package xercamods.sikuli.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InputConstants.class)
abstract class CursorGrabMixin {
    // MouseHandler still tracks the virtual grab while SDL leaves the desktop pointer alone.
    @Inject(method = {"grabMouse", "releaseMouse"}, at = @At("HEAD"), cancellable = true)
    private static void skipNativeCursorGrab(CallbackInfo callback) {
        callback.cancel();
    }
}
