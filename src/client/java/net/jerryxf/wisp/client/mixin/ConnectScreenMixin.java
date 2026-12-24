package net.jerryxf.wisp.client.mixin;

import net.jerryxf.wisp.client.settings.ServerAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.TransferState;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells {@link ServerAccess} which address the game is about to connect to.
 *
 * <p>Joining from the server list, direct connect, quick play and transfers all go through
 * {@code connect}, and for a transfer its address is the new server's.
 */
@Mixin(ConnectScreen.class)
public abstract class ConnectScreenMixin {
	@Inject(method = "connect", at = @At("HEAD"))
	private void wisp$onConnect(Minecraft minecraft, ServerAddress hostAndPort, ServerData server, @Nullable TransferState transferState, CallbackInfo ci) {
		ServerAccess.onConnecting(hostAndPort);
	}
}
