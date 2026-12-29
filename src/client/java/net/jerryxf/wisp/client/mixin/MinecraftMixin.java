package net.jerryxf.wisp.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.jerryxf.wisp.client.render.BlockMarks;
import net.jerryxf.wisp.client.speedrun.PieDisplay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.minecraft.util.profiling.ContinuousProfiler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells {@link BlockMarks} that the player pressed the key to pick a block, and lets the game measure for {@link PieDisplay}. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
	@Shadow
	@Final
	private ContinuousProfiler fpsPieProfiler;

	@Shadow
	public abstract DebugScreenOverlay getDebugOverlay();

	@Inject(method = "pickBlockOrEntity", at = @At("HEAD"), cancellable = true)
	private void wisp$onPick(CallbackInfo ci) {
		if (BlockMarks.onPickKey()) {
			ci.cancel();
		}
	}

	@ModifyExpressionValue(
		method = "run",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/DebugScreenOverlay;showProfilerChart()Z")
	)
	private boolean wisp$onProfile(boolean shown) {
		return shown || PieDisplay.isWanted();
	}

	/** The game adds up everything since its chart was opened. Started again after each frame, it says what is in view now. */
	@Inject(method = "finishProfilers", at = @At("TAIL"))
	private void wisp$onProfiled(CallbackInfo ci) {
		if (!this.getDebugOverlay().showProfilerChart()) {
			this.fpsPieProfiler.disable();
		}
	}
}
