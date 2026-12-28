package net.jerryxf.wisp.client.mixin;

import net.jerryxf.wisp.client.speedrun.EyeThrows;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tells {@link EyeThrows} when F3 + C copies where the player is and looks. */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {
	@Inject(
		method = "handleDebugKeys",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyboardHandler;setClipboard(Ljava/lang/String;)V")
	)
	private void wisp$onCopyLocation(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
		EyeThrows.onCopyLocation();
	}
}
