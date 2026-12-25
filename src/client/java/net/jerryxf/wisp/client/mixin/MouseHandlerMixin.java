package net.jerryxf.wisp.client.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import net.jerryxf.wisp.client.flight.ElytraHud;
import net.minecraft.client.MouseHandler;
import org.joml.Vector2i;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Gives {@link ElytraHud} the mouse wheel before it changes the hotbar slot. */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
	@Inject(
		method = "onScroll",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getInventory()Lnet/minecraft/world/entity/player/Inventory;"),
		cancellable = true
	)
	private void wisp$onScroll(long handle, double xoffset, double yoffset, CallbackInfo ci, @Local Vector2i wheel) {
		// macOS turns scrolling with Shift into scrolling sideways, where up becomes left, and that is positive too.
		if (ElytraHud.onScroll((wheel.y == 0 ? wheel.x : wheel.y) > 0)) {
			ci.cancel();
		}
	}
}
