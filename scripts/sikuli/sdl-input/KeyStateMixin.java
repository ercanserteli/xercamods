package xercamods.sikuli.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xercamods.sikuli.SikuliSdlInput;

@Mixin(InputConstants.class)
abstract class KeyStateMixin {
    // Held-modifier checks such as hasShiftDown read SDL's keyboard state, which the posted keys never reach
    @Inject(method = "isKeyDown", at = @At("HEAD"), cancellable = true)
    private static void reportPostedKeys(int key, CallbackInfoReturnable<Boolean> callback) {
        if (SikuliSdlInput.isHeld(key)) {
            callback.setReturnValue(true);
        }
    }
}
