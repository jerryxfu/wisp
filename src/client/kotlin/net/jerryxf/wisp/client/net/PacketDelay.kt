package net.jerryxf.wisp.client.net

import io.netty.channel.ChannelFutureListener
import net.jerryxf.wisp.Wisp
import net.minecraft.client.Minecraft
import net.minecraft.network.Connection
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ClientCommonPacketListener
import java.util.concurrent.RejectedExecutionException
import kotlin.math.max

/**
 * Keeps packets waiting, in either direction: for a time, or on hold until the player releases them.
 *
 * Every waiting packet has a time at which it is due, and one that must not overtake another is never
 * due before it. That goes for packets of the same [PacketKind.order], also when only one of them was
 * chosen to wait, and for all packets that only wait because their whole direction is delayed. Due
 * packets leave in [pump], which runs every client tick and every frame, so a real delay is the
 * configured one rounded up to the next frame.
 */
object PacketDelay {
	const val MAX_MS = 10_000

	/** For everything that is sent, or received, and has no time of its own. */
	@Volatile
	var outboundMs = 0

	@Volatile
	var inboundMs = 0

	private class Held(
		val connection: Connection,
		val packet: Packet<*>,
		val listener: ChannelFutureListener?,
		val kind: PacketKind?,
		/** Waits only because its whole direction does. */
		val withAll: Boolean,
		var due: Long,
	) {
		val onHold: Boolean get() = due == UNTIL_RELEASED

		fun keepsOrderWith(other: PacketKind?): Boolean = kind != null && other != null && kind.order == other.order
	}

	private const val UNTIL_RELEASED = Long.MAX_VALUE

	/** Counting from the start, because the clock itself may start anywhere. */
	private val start = System.nanoTime()
	private fun now(): Long = System.nanoTime() - start

	private val outbound = ArrayDeque<Held>()
	private val inbound = ArrayDeque<Held>()

	/** True while packets are being sent from here, so the send hook lets those through untouched. */
	private val resending = ThreadLocal.withInitial { false }

	val isResending: Boolean get() = resending.get()

	/** Everything that waits. */
	val heldOutbound: Int get() = synchronized(outbound) { outbound.size }
	val heldInbound: Int get() = synchronized(inbound) { inbound.size }

	/** What waits for the player. */
	val onHold: Int get() = synchronized(outbound) { outbound.count { it.onHold } } + synchronized(inbound) { inbound.count { it.onHold } }

	/** Lets an outgoing packet wait. [PacketAction.PASSED] when it should be sent right away instead. */
	fun holdOutbound(connection: Connection, packet: Packet<*>, listener: ChannelFutureListener?, kind: PacketKind?, treatment: Treatment, allMs: Int): PacketAction =
		hold(outbound, connection, packet, listener, kind, treatment, allMs)

	/** Lets an incoming packet wait. [PacketAction.PASSED] when it should be handled right away instead. */
	fun holdInbound(connection: Connection, packet: Packet<*>, kind: PacketKind?, treatment: Treatment, allMs: Int): PacketAction =
		hold(inbound, connection, packet, null, kind, treatment, allMs)

	private fun hold(
		queue: ArrayDeque<Held>, connection: Connection, packet: Packet<*>, listener: ChannelFutureListener?,
		kind: PacketKind?, treatment: Treatment, allMs: Int,
	): PacketAction = synchronized(queue) {
		val now = now()
		val own = when (treatment) {
			Treatment.HOLD -> UNTIL_RELEASED
			Treatment.DELAY -> now + kind!!.delayMs * 1_000_000L
			else -> now + allMs * 1_000_000L
		}
		var due = own
		var waits = false
		if (treatment == Treatment.NORMAL) for (other in queue) {
			if (!other.withAll) continue
			waits = true
			due = max(due, other.due)
		}
		val dueWithAll = due
		for (other in queue) {
			if (!other.keepsOrderWith(kind)) continue
			waits = true
			due = max(due, other.due)
		}
		if (!waits && own <= now) return PacketAction.PASSED
		queue.addLast(Held(connection, packet, listener, kind, treatment == Treatment.NORMAL && due == dueWithAll, due))
		if (due == UNTIL_RELEASED) PacketAction.HELD else PacketAction.DELAYED
	}

	/** Lets every packet go whose time has come, and also what is on hold once packet control may not run anymore. */
	fun pump() {
		if (!PacketTap.controlling) release()
		leave(outbound, ::sendNow)
		leave(inbound, ::handleNow)
	}

	/** Lets go of everything on hold, in the order it came. Returns how much that was. */
	fun release(): Int = letGo { true }

	/** Forgets everything on hold. Returns how much that was. */
	fun discard(): Int = listOf(outbound, inbound).sumOf { queue ->
		synchronized(queue) {
			val before = queue.size
			queue.removeAll { it.onHold }
			before - queue.size
		}
	}

	/**
	 * The player chose something else for this kind. What was on hold for it goes now, or never when it
	 * is dropped from now on. Packets behind another one that is still on hold keep waiting.
	 */
	internal fun onChosen(kind: PacketKind) {
		if (kind.treatment == Treatment.DROP) {
			val queue = if (kind.sent) outbound else inbound
			synchronized(queue) { queue.removeAll { it.onHold && it.kind === kind } }
		}
		letGo { it?.treatment != Treatment.HOLD }
	}

	private fun letGo(mayGo: (PacketKind?) -> Boolean): Int = letGo(outbound, ::sendNow, mayGo) + letGo(inbound, ::handleNow, mayGo)

	private fun letGo(queue: ArrayDeque<Held>, action: (Held, Boolean) -> Unit, mayGo: (PacketKind?) -> Boolean): Int = synchronized(queue) {
		val now = now()
		var count = 0
		queue.forEachIndexed { index, held ->
			if (!held.onHold) return@forEachIndexed
			val before = queue.subList(0, index).filter { it.keepsOrderWith(held.kind) }
			if (!mayGo(held.kind) || before.any { it.onHold }) return@forEachIndexed
			// Not before a delayed one that came earlier.
			held.due = before.maxOfOrNull { it.due }?.coerceAtLeast(now) ?: now
			count++
		}
		if (count > 0) leave(queue, action)
		count
	}

	/** Releases everything waiting to be sent, in order. Used right before a packet that must not be overtaken. */
	fun flushOutbound() = leave(outbound, ::sendNow, all = true)

	fun flushInbound() = leave(inbound, ::handleNow, all = true)

	/** Forgets everything that waits, e.g. because the connection is gone. */
	fun clear() {
		synchronized(outbound) { outbound.clear() }
		synchronized(inbound) { inbound.clear() }
	}

	// Packets leave inside the queue lock, so that one that does not have to wait (because the queue
	// just became empty) can never slip in front of one that is leaving on another thread.
	private fun leave(queue: ArrayDeque<Held>, action: (Held, Boolean) -> Unit, all: Boolean = false): Unit = synchronized(queue) {
		if (queue.isEmpty()) return
		val now = now()
		// Sorting keeps the order of the ones that are due at the same time.
		val leaving = if (all) queue.toList() else queue.filter { it.due <= now }.sortedBy { it.due }
		if (leaving.isEmpty()) return
		if (leaving.size == queue.size) queue.clear() else queue.removeAll(leaving.toSet())
		leaving.forEachIndexed { index, held ->
			if (!held.connection.isConnected) return@forEachIndexed
			try {
				action(held, index == leaving.lastIndex)
			} catch (e: Exception) {
				Wisp.logger.warn("Could not release {}", held.packet.type(), e)
			}
		}
	}

	/** Only the last one is flushed, so that they travel together and the server handles them in the same tick. */
	private fun sendNow(held: Held, last: Boolean) {
		resending.set(true)
		try {
			held.connection.send(held.packet, held.listener, last)
		} finally {
			resending.set(false)
		}
	}

	/** Sends a packet of the player's own right away, a number of times. */
	internal fun sendOwn(connection: Connection, packet: Packet<*>, times: Int) = synchronized(outbound) {
		resending.set(true)
		try {
			for (i in 1..times) connection.send(packet, null, i == times)
		} finally {
			resending.set(false)
		}
	}

	private fun handleNow(held: Held, last: Boolean) = handle(held.connection, held.packet)

	/**
	 * Hands an incoming packet to the game the way vanilla does from the network thread: it goes in the
	 * queue of the client thread, which also gives it vanilla's error handling.
	 */
	internal fun handle(connection: Connection, packet: Packet<*>) {
		val listener = connection.packetListener as? ClientCommonPacketListener ?: return
		try {
			@Suppress("UNCHECKED_CAST")
			Minecraft.getInstance().packetProcessor().scheduleIfPossible(listener, packet as Packet<ClientCommonPacketListener>)
		} catch (_: RejectedExecutionException) {
			// The game is shutting down.
		}
	}
}
