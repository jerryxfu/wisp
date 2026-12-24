package net.jerryxf.wisp.client.net

import io.netty.channel.ChannelFutureListener
import net.jerryxf.wisp.Wisp
import net.minecraft.client.Minecraft
import net.minecraft.network.Connection
import net.minecraft.network.PacketListener
import net.minecraft.network.protocol.Packet
import java.util.concurrent.RejectedExecutionException

/**
 * Holds packets back for a fixed time to simulate latency in either direction.
 *
 * Each direction is a FIFO queue. While a queue is not empty every new packet joins the back of
 * it, even if the delay has since been set to 0, so packets are never reordered. Due packets are
 * released by [pump], which runs every client tick and every frame, so the real delay is the
 * configured one rounded up to the next frame.
 */
object PacketDelay {
	const val MAX_MS = 10_000

	@Volatile
	var outboundMs = 0

	@Volatile
	var inboundMs = 0

	private class Held(
		val connection: Connection,
		val packet: Packet<*>,
		val listener: ChannelFutureListener?,
		val flush: Boolean,
		val dueNanos: Long,
	)

	private val outbound = ArrayDeque<Held>()
	private val inbound = ArrayDeque<Held>()

	/** True while [release] is re-sending, so the send hook lets those packets through untouched. */
	private val resending = ThreadLocal.withInitial { false }

	val isResending: Boolean get() = resending.get()

	val heldOutbound: Int get() = synchronized(outbound) { outbound.size }
	val heldInbound: Int get() = synchronized(inbound) { inbound.size }

	/** Queues an outgoing packet. Returns false when it should be sent right away instead. */
	fun holdOutbound(connection: Connection, packet: Packet<*>, listener: ChannelFutureListener?, flush: Boolean, delayMs: Int): Boolean =
		hold(outbound, delayMs, connection, packet, listener, flush)

	/** Queues an incoming packet. Returns false when it should be handled right away instead. */
	fun holdInbound(connection: Connection, packet: Packet<*>, delayMs: Int): Boolean =
		hold(inbound, delayMs, connection, packet, null, false)

	private fun hold(
		queue: ArrayDeque<Held>, delayMs: Int,
		connection: Connection, packet: Packet<*>, listener: ChannelFutureListener?, flush: Boolean,
	): Boolean = synchronized(queue) {
		if (delayMs <= 0 && queue.isEmpty()) return false
		queue.addLast(Held(connection, packet, listener, flush, System.nanoTime() + delayMs * 1_000_000L))
		true
	}

	/** Releases every packet whose delay has elapsed. */
	fun pump() {
		release(outbound, all = false, ::sendNow)
		release(inbound, all = false, ::handleNow)
	}

	/** Releases everything held for sending, in order. Used right before a packet that must not be overtaken. */
	fun flushOutbound() = release(outbound, all = true, ::sendNow)

	fun flushInbound() = release(inbound, all = true, ::handleNow)

	/** Forgets everything held, e.g. because the connection is gone. */
	fun clear() {
		synchronized(outbound) { outbound.clear() }
		synchronized(inbound) { inbound.clear() }
	}

	// Releasing happens inside the queue lock so a packet that skips the queue (because it just
	// became empty) can never slip in front of one that is being released on another thread.
	private fun release(queue: ArrayDeque<Held>, all: Boolean, action: (Held) -> Unit) = synchronized(queue) {
		val now = System.nanoTime()
		while (queue.isNotEmpty() && (all || queue.first().dueNanos <= now)) {
			val held = queue.removeFirst()
			if (!held.connection.isConnected) continue
			try {
				action(held)
			} catch (e: Exception) {
				Wisp.logger.warn("Could not release delayed {}", held.packet.type(), e)
			}
		}
	}

	private fun sendNow(held: Held) {
		resending.set(true)
		try {
			held.connection.send(held.packet, held.listener, held.flush)
		} finally {
			resending.set(false)
		}
	}

	private fun handleNow(held: Held) {
		val listener = held.connection.packetListener ?: return
		try {
			// Same hand-off vanilla does from the network thread: queue the packet for the client
			// thread, which also gives it vanilla's error handling.
			@Suppress("UNCHECKED_CAST")
			Minecraft.getInstance().packetProcessor().scheduleIfPossible(listener, held.packet as Packet<PacketListener>)
		} catch (_: RejectedExecutionException) {
			// The game is shutting down.
		}
	}
}
