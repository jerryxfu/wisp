package net.jerryxf.wisp.client.mixin;

import java.util.Map;
import java.util.Queue;
import net.jerryxf.wisp.client.protect.CrashProtection;
import net.jerryxf.wisp.client.protect.ParticleCounter;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleGroup;
import net.minecraft.client.particle.ParticleRenderType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets {@link CrashProtection} count the particles and refuse new ones. Every particle goes through {@code add}. */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineMixin implements ParticleCounter {
	@Shadow
	@Final
	private Map<ParticleRenderType, ParticleGroup<?>> particles;

	@Shadow
	@Final
	private Queue<Particle> particlesToAdd;

	@Override
	public int countAll() {
		int count = this.particlesToAdd.size();
		for (ParticleGroup<?> group : this.particles.values()) {
			count += group.size();
		}
		return count;
	}

	@Inject(method = "add", at = @At("HEAD"), cancellable = true)
	private void wisp$onAdd(Particle particle, CallbackInfo ci) {
		if (!CrashProtection.allowParticle(this.particlesToAdd.size())) {
			ci.cancel();
		}
	}
}
