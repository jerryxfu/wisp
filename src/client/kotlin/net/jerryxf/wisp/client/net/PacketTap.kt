package net.jerryxf.wisp.client.net

import io.netty.channel.ChannelFutureListener
import net.minecraft.network.Connection
import net.minecraft.network.ConnectionProtocol
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.PacketFlow

/**
 * Entry points called by `ConnectionMixin` for every packet crossing the client's connection.
 *
 * Both functions return true when the packet was taken over (dropped or queued for later) and
 * vanilla must not continue with it.
 *
 * Everything is logged in every protocol phase, but packets are only dropped or delayed during
 * PLAY. Login and configuration switch the packet codec mid-stream, so holding a packet across
 * such a switch would encode or decode it with the wrong protocol. "Terminal" packets are the
 * ones that trigger a switch; they flush the queue first and are never held themselves.
 */
object PacketTap {
	/** Client thread, usually. */
	@JvmStatic
	fun onSend(connection: Connection, packet: Packet<*>, listener: ChannelFutureListener?, flush: Boolean): Boolean {
		if (PacketDelay.isResending || !isClientSide(connection)) return false

		if (packet.isTerminal || !isPlay(connection)) {
			PacketDelay.flushOutbound()
			PacketLog.record(packet, PacketAction.PASSED)
			return false
		}
		if (PacketFilter.shouldDrop(packet.type().toString())) {
			PacketLog.record(packet, PacketAction.DROPPED)
			return true
		}
		if (PacketDelay.holdOutbound(connection, packet, listener, flush)) {
			PacketLog.record(packet, PacketAction.DELAYED)
			return true
		}
		PacketLog.record(packet, PacketAction.PASSED)
		return false
	}

	/** Netty network thread: do not touch the level, the player or any screen from here. */
	@JvmStatic
	fun onReceive(connection: Connection, packet: Packet<*>): Boolean {
		if (!isClientSide(connection)) return false

		if (packet.isTerminal || !isPlay(connection)) {
			PacketDelay.flushInbound()
			PacketLog.record(packet, PacketAction.PASSED)
			return false
		}
		if (PacketFilter.shouldDrop(packet.type().toString())) {
			PacketLog.record(packet, PacketAction.DROPPED)
			return true
		}
		if (PacketDelay.holdInbound(connection, packet)) {
			PacketLog.record(packet, PacketAction.DELAYED)
			return true
		}
		PacketLog.record(packet, PacketAction.PASSED)
		return false
	}

	/**
	 * In singleplayer the integrated server's connections live in the same JVM and go through
	 * the same mixin. The client's own connection is the one that *receives* clientbound packets.
	 */
	private fun isClientSide(connection: Connection): Boolean = connection.receiving == PacketFlow.CLIENTBOUND

	private fun isPlay(connection: Connection): Boolean = connection.packetListener?.protocol() == ConnectionProtocol.PLAY
}
