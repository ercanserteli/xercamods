package xerca.xercamusic.mixin;

import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xerca.xercamusic.client.NoteSound;

@SuppressWarnings("unused")
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
    // The engine holds pitch within an octave of the sample, which would stop a wide glissando short of its target
    @Inject(method = "calculatePitch", at = @At("HEAD"), cancellable = true)
    private void xercamusic$widenNotePitch(SoundInstance sound, CallbackInfoReturnable<Float> cir) {
        if (sound instanceof NoteSound) {
            cir.setReturnValue(Mth.clamp(sound.getPitch(), NoteSound.MIN_PITCH, NoteSound.MAX_PITCH));
        }
    }
}
