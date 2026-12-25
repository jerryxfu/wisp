package net.jerryxf.wisp.client.mixin;

import net.jerryxf.wisp.client.protect.CrashProtection;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Stops a particle packet that asks for too many.
 *
 * <p>Vanilla calls {@code tryAddParticle} once per particle, in a loop as long as the server says,
 * and leaves that loop when it returns false.
 */
@Mixin(ClientPacketListener.class)
public abstract class ParticlePacketMixin {
	@Inject(method = "tryAddParticle", at = @At("HEAD"), cancellable = true)
	private void wisp$onParticle(
		ClientboundLevelParticlesPacket packet, double x, double y, double z, double xa, double ya, double za, CallbackInfoReturnable<Boolean> cir
	) {
		if (!CrashProtection.allowFromPacket()) {
			cir.setReturnValue(false);
		}
	}
}
