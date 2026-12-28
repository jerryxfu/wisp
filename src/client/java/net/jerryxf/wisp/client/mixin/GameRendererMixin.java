package net.jerryxf.wisp.client.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.CrossFrameResourcePool;
import net.jerryxf.wisp.client.speedrun.EyeZoom;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.GameRenderState;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets the world be drawn into the picture of {@link EyeZoom}. Everything asks this class for the main picture, so for as long as the world
 * is drawn it is another one. The interface goes into the normal one again.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	@Mutable
	@Shadow
	@Final
	private RenderTarget mainRenderTarget;

	@Shadow
	@Final
	private RenderTarget hud3DTarget;

	@Shadow
	@Final
	private CrossFrameResourcePool resourcePool;

	@Shadow
	@Final
	private GameRenderState gameRenderState;

	@Shadow
	@Final
	private Minecraft minecraft;

	/** The normal picture and the size of the window, while the other one is in its place. */
	@Unique
	private @Nullable RenderTarget wisp$normal;
	@Unique
	private int wisp$width;
	@Unique
	private int wisp$height;

	@Inject(method = "update", at = @At("HEAD"))
	private void wisp$beginFrame(DeltaTracker deltaTracker, CallbackInfo ci) {
		EyeZoom.beginFrame();
	}

	@Inject(method = "render", at = @At("HEAD"))
	private void wisp$swapIn(CallbackInfo ci) {
		// Only when the frame before this one failed halfway.
		this.wisp$swapBack();
		RenderTarget tall = EyeZoom.getTarget();
		var window = this.gameRenderState.windowRenderState;
		if (tall != null && this.gameRenderState.shouldRenderLevel) {
			this.wisp$normal = this.mainRenderTarget;
			this.wisp$width = window.width;
			this.wisp$height = window.height;
			this.mainRenderTarget = tall;
			window.width = tall.width;
			window.height = tall.height;
		}
		// These belong to the main picture and need its size. Only at the start and the end of a zoom.
		if (this.hud3DTarget.width != window.width || this.hud3DTarget.height != window.height) {
			this.resourcePool.clear();
			this.hud3DTarget.resize(window.width, window.height);
			this.minecraft.levelRenderer.resize(window.width, window.height);
		}
	}

	@Inject(
		method = "render",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/fog/FogRenderer;endFrame()V")
	)
	private void wisp$worldIsDrawn(CallbackInfo ci) {
		this.wisp$swapBack();
	}

	@Unique
	private void wisp$swapBack() {
		if (this.wisp$normal == null) {
			return;
		}
		this.mainRenderTarget = this.wisp$normal;
		this.wisp$normal = null;
		this.gameRenderState.windowRenderState.width = this.wisp$width;
		this.gameRenderState.windowRenderState.height = this.wisp$height;
		// The window can get another size during a zoom.
		if (this.mainRenderTarget.width != this.wisp$width || this.mainRenderTarget.height != this.wisp$height) {
			this.mainRenderTarget.resize(this.wisp$width, this.wisp$height);
		}
	}

	/** A hand would cover all of it. */
	@Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true)
	private void wisp$onHand(CallbackInfo ci) {
		if (this.wisp$normal != null) {
			ci.cancel();
		}
	}

	/** The picture of the world in the list of worlds should not be this one. */
	@Inject(method = "tryTakeScreenshotIfNeeded", at = @At("HEAD"), cancellable = true)
	private void wisp$onWorldPicture(CallbackInfo ci) {
		if (this.wisp$normal != null) {
			ci.cancel();
		}
	}
}
