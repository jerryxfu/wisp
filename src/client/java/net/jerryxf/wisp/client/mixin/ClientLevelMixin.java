package net.jerryxf.wisp.client.mixin;

import net.jerryxf.wisp.client.protect.CrashProtection;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets {@link CrashProtection} freeze entities that are hidden. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
	@Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true)
	private void wisp$onTick(Entity entity, CallbackInfo ci) {
		if (CrashProtection.isFrozen(entity)) {
			ci.cancel();
		}
	}
}
