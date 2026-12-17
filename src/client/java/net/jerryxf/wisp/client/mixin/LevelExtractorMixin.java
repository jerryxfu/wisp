package net.jerryxf.wisp.client.mixin;

import net.jerryxf.wisp.client.render.WorldRender;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Gives Wisp a once-per-frame callback while the level is being extracted for rendering.
 *
 * <p>{@code extract} ends by calling {@code extractGizmos()}, which hands all gizmos collected
 * during this frame to the renderer. Injecting right before that call means anything drawn from
 * the callback shows up in the same frame instead of one frame late.
 */
@Mixin(LevelExtractor.class)
public abstract class LevelExtractorMixin {
	@Shadow
	private @Nullable ClientLevel level;

	@Inject(
		method = "extract",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extractGizmos()V")
	)
	private void wisp$onFrame(DeltaTracker deltaTracker, Camera camera, float worldPartialTicks, CallbackInfo ci) {
		if (this.level != null) {
			WorldRender.dispatch(this.level, camera, worldPartialTicks);
		}
	}
}
