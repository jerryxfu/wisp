package net.jerryxf.wisp.client.net

import io.netty.channel.ChannelFutureListener
import net.jerryxf.wisp.client.health.ServerHealth
import net.jerryxf.wisp.client.health.ServerInfo
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.speedrun.RunTimer
import net.minecraft.network.Connection
import net.minecraft.network.ConnectionProtocol
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.PacketFlow
import net.minecraft.network.protocol.game.ClientboundBundlePacket

/**
 * Entry points called by `ConnectionMixin` for every packet crossing the client's connection.
 *
 * Both functions return true when the packet was taken over (dropped or queued for later) and
 * vanilla must not continue with it.
 *
 * What happens to a packet is what the player chose for its [PacketKind], while [control] is on and
 * [MasterSwitch] allows it, and only during PLAY; packets are logged in every protocol phase. Login
 * and configuration switch the packet codec mid-stream, so holding a packet across such a switch would
 * encode or decode it with the wrong protocol. "Terminal" packets are the ones that trigger a switch;
 * they flush the queue first and are never held themselves.
 */
object PacketTap {
	/** The switch for dropping, delaying and holding. What was chosen is kept while it is off. */
	@Volatile
	var control = false

	/** Whether any of it may happen here and now. */
	val controlling: Boolean get() = control && MasterSwitch.allowsRestricted

	/** Client thread, usually. */
	@JvmStatic
	fun onSend(connection: Connection, packet: Packet<*>, listener: ChannelFutureListener?): Boolean {
		if (PacketDelay.isResending || !isClientSide(connection)) return false

		if (packet.isTerminal || !isPlay(connection)) {
			PacketDelay.flushOutbound()
			PacketLog.record(packet, PacketAction.PASSED)
			return false
		}
		val kind = PacketKinds.of(packet.type())
		val treatment = treatment(kind)
		val action = if (treatment == Treatment.DROP) PacketAction.DROPPED
		else PacketDelay.holdOutbound(connection, packet, listener, kind, treatment, allMs(PacketDelay.outboundMs))
		PacketLog.record(packet, action)
		return action != PacketAction.PASSED
	}

	/** Netty network thread: do not touch the level, the player or any screen from here. */
	@JvmStatic
	fun onReceive(connection: Connection, packet: Packet<*>): Boolean {
		if (!isClientSide(connection)) return false
		ServerInfo.onReceive(connection, packet)

		if (packet.isTerminal || !isPlay(connection)) {
			PacketDelay.flushInbound()
			PacketLog.record(packet, PacketAction.PASSED)
			return false
		}
		if (packet is ClientboundBundlePacket) return onReceiveBundle(connection, packet)

		val kind = PacketKinds.of(packet.type())
		val treatment = treatment(kind)
		val allMs = allMs(PacketDelay.inboundMs)
		RunTimer.onReceive(packet)
		ServerHealth.onReceive(
			packet,
			heldMs = when (treatment) {
				Treatment.NORMAL -> allMs
				Treatment.DELAY -> kind!!.delayMs
				else -> 0
			},
		)
		val action = if (treatment == Treatment.DROP) PacketAction.DROPPED
		else PacketDelay.holdInbound(connection, packet, kind, treatment, allMs)
		PacketLog.record(packet, action)
		return action != PacketAction.PASSED
	}

	/**
	 * A bundle is several packets that the game handles in one go. Dropped ones are taken out. The rest
	 * stays together, so when one of them has to wait, they all do.
	 */
	private fun onReceiveBundle(connection: Connection, bundle: ClientboundBundlePacket): Boolean {
		val allMs = allMs(PacketDelay.inboundMs)
		ServerHealth.onReceive(bundle, heldMs = allMs)
		val (dropped, kept) = bundle.subPackets().partition { treatment(PacketKinds.of(it.type())) == Treatment.DROP }
		for (packet in dropped) PacketLog.record(packet, PacketAction.DROPPED, bundled = true)
		if (kept.isEmpty()) return dropped.isNotEmpty()

		val rest = if (dropped.isEmpty()) bundle else ClientboundBundlePacket(kept)
		val kinds = kept.mapNotNull { PacketKinds.of(it.type()) }
		val kind = kinds.firstOrNull { treatment(it) == Treatment.HOLD }
			?: kinds.filter { treatment(it) == Treatment.DELAY }.maxByOrNull { it.delayMs }
		val action = PacketDelay.holdInbound(connection, rest, kind, treatment(kind), allMs)
		PacketLog.record(rest, action)
		if (action != PacketAction.PASSED) return true
		if (rest === bundle) return false
		PacketDelay.handle(connection, rest)
		return true
	}

	private fun treatment(kind: PacketKind?): Treatment = if (kind != null && controlling) kind.treatment else Treatment.NORMAL

	/** Packets still pass through [PacketDelay] with no delay, so a queue that was filling drains in order. */
	private fun allMs(ms: Int): Int = if (controlling) ms else 0

	/**
	 * In singleplayer the integrated server's connections live in the same JVM and go through
	 * the same mixin. The client's own connection is the one that *receives* clientbound packets.
	 */
	private fun isClientSide(connection: Connection): Boolean = connection.receiving == PacketFlow.CLIENTBOUND

	private fun isPlay(connection: Connection): Boolean = connection.packetListener?.protocol() == ConnectionProtocol.PLAY
}
