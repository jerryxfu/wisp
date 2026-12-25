package net.jerryxf.wisp.client.mixin;

import net.jerryxf.wisp.client.render.EntityEsp;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets {@link EntityEsp} give an entity the outline of one that glows, in a color of its own. */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void wisp$outline(Entity entity, EntityRenderState state, float partialTicks, CallbackInfo ci) {
		int color = EntityEsp.outline(entity);
		if (color != 0) {
			state.outlineColor = color;
		}
	}
}
