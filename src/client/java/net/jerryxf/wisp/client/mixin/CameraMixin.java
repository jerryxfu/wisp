package net.jerryxf.wisp.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.jerryxf.wisp.client.speedrun.EyeZoom;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Gives the view the shape of the picture of {@link EyeZoom}. */
@Mixin(Camera.class)
public abstract class CameraMixin {
	@WrapOperation(
		method = "update",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setupPerspective(FFFFF)V")
	)
	private void wisp$onPerspective(Camera camera, float near, float far, float fov, float width, float height, Operation<Void> original) {
		RenderTarget tall = EyeZoom.getTarget();
		if (tall == null) {
			original.call(camera, near, far, fov, width, height);
		} else {
			original.call(camera, near, far, EyeZoom.FOV, (float) tall.width, (float) tall.height);
		}
	}
}
