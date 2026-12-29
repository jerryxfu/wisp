package net.jerryxf.wisp.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.jerryxf.wisp.client.protect.CrashProtection;
import net.jerryxf.wisp.client.render.WorldRender;
import net.jerryxf.wisp.client.speedrun.EyeZoom;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Gives Wisp a once-per-frame callback while the level is being extracted for rendering, and lets
 * {@link CrashProtection} choose which entities are. In an {@link EyeZoom} only what is in its narrow picture counts.
 *
 * <p>{@code extract} ends by calling {@code extractGizmos()}, which hands all gizmos collected
 * during this frame to the renderer. Injecting right before that call means anything drawn from
 * the callback shows up in the same frame instead of one frame late.
 */
@Mixin(LevelExtractor.class)
public abstract class LevelExtractorMixin {
	@Shadow
	private @Nullable ClientLevel level;

	@Shadow
	@Final
	private LevelRenderer levelRenderer;

	@Inject(
		method = "extract",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extractGizmos()V")
	)
	private void wisp$onFrame(DeltaTracker deltaTracker, Camera camera, float worldPartialTicks, CallbackInfo ci) {
		if (this.level != null) {
			WorldRender.dispatch(this.level, camera, worldPartialTicks);
		}
	}

	@ModifyExpressionValue(
		method = "extractVisibleEntities",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;entitiesForRendering()Ljava/lang/Iterable;")
	)
	private Iterable<Entity> wisp$limitEntities(Iterable<Entity> all) {
		return this.level == null ? all : CrashProtection.entitiesToDraw(this.level);
	}

	/** The chunk sections in the strip of {@link EyeZoom}, or null without a zoom. */
	@Unique
	private @Nullable ObjectArrayList<SectionRenderDispatcher.RenderSection> wisp$strip;

	/** In a zoom only the entities in its strip are drawn and counted. The sections are looked up here, so that this takes no time from the block entities. */
	@WrapOperation(
		method = "extract",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extractVisibleEntities(Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/culling/Frustum;Lnet/minecraft/client/DeltaTracker;Lnet/minecraft/client/renderer/state/level/LevelRenderState;)V"
		)
	)
	private void wisp$onEntities(LevelExtractor extractor, Camera camera, Frustum frustum, DeltaTracker deltaTracker, LevelRenderState output, Operation<Void> original) {
		Frustum strip = EyeZoom.strip(camera);
		this.wisp$strip = null;
		if (strip != null) {
			this.wisp$strip = new ObjectArrayList<>();
			for (SectionRenderDispatcher.RenderSection section : this.levelRenderer.visibleSections()) {
				if (strip.isVisible(section.getBoundingBox())) {
					this.wisp$strip.add(section);
				}
			}
		}
		original.call(extractor, camera, strip == null ? frustum : strip, deltaTracker, output);
	}

	@ModifyExpressionValue(
		method = "extractVisibleBlockEntities",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections()Lit/unimi/dsi/fastutil/objects/ObjectArrayList;")
	)
	private ObjectArrayList<SectionRenderDispatcher.RenderSection> wisp$onBlockEntities(ObjectArrayList<SectionRenderDispatcher.RenderSection> sections) {
		return this.wisp$strip == null ? sections : this.wisp$strip;
	}
}
