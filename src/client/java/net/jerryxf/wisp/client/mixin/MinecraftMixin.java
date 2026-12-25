package net.jerryxf.wisp.client.mixin;

import net.jerryxf.wisp.client.render.BlockMarks;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells {@link BlockMarks} that the player pressed the key to pick a block. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
	@Inject(method = "pickBlockOrEntity", at = @At("HEAD"), cancellable = true)
	private void wisp$onPick(CallbackInfo ci) {
		if (BlockMarks.onPickKey()) {
			ci.cancel();
		}
	}
}
