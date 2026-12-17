package net.jerryxf.wisp.client.mixin;

import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import net.jerryxf.wisp.client.net.PacketTap;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Taps every packet that crosses a {@link Connection}.
 *
 * <p>Mixins have to be written in Java: the Mixin processor rewrites this class's bytecode into
 * the target class, and it does not understand what the Kotlin compiler emits. Keep the logic in
 * Kotlin and only forward to it from here.
 */
@Mixin(Connection.class)
public abstract class ConnectionMixin {
	/**
	 * Serverbound. The two shorter {@code send} overloads both end up in this one, so hooking it
	 * sees every outgoing packet exactly once.
	 */
	@Inject(
		method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V",
		at = @At("HEAD"),
		cancellable = true
	)
	private void wisp$onSend(Packet<?> packet, @Nullable ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
		if (PacketTap.onSend((Connection) (Object) this, packet, listener, flush)) {
			ci.cancel();
		}
	}

	/**
	 * Clientbound. Injected right before the packet is handed to its listener, i.e. after vanilla
	 * has checked that the channel is open and the listener still accepts messages. This runs on
	 * the netty network thread.
	 */
	@Inject(
		method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/network/Connection;genericsFtw(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;)V"
		),
		cancellable = true
	)
	private void wisp$onReceive(ChannelHandlerContext ctx, Packet<?> packet, CallbackInfo ci) {
		if (PacketTap.onReceive((Connection) (Object) this, packet)) {
			ci.cancel();
		}
	}
}
