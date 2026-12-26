package net.jerryxf.wisp.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.jerryxf.wisp.client.protect.CrashProtection;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Iris draws the shadows of entities from its own list. Without this, what {@link CrashProtection} hides
 * would still have a shadow, and still cost the time to draw it.
 *
 * <p>Iris may not be there, or may change, and that should not stop the game from starting.
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.shadows.ShadowRenderer", remap = false)
public abstract class IrisShadowMixin {
	@ModifyExpressionValue(
		method = "extractVisibleEntities",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;entitiesForRendering()Ljava/lang/Iterable;"),
		require = 0
	)
	private Iterable<Entity> wisp$limitShadows(Iterable<Entity> all) {
		var level = Minecraft.getInstance().level;
		return level == null ? all : CrashProtection.entitiesToDraw(level);
	}
}
