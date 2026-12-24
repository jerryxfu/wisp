package net.jerryxf.wisp.client.net

import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.BundlePacket
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.PacketFlow
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.LongAdder

enum class PacketAction { PASSED, DELAYED, DROPPED }

class PacketEntry(
	val seq: Long,
	val nanos: Long,
	val id: String,
	val packet: Packet<*>,
	val action: PacketAction,
	val bundled: Boolean,
) {
	val flow: PacketFlow get() = packet.type().flow()

	/** `#12 ← clientbound/minecraft:set_time`, plus a marker when the packet was not passed straight through. */
	fun summary(): String {
		val arrow = if (flow == PacketFlow.CLIENTBOUND) "←" else "→"
		val notes = buildString {
			if (bundled) append(" (bundled)")
			if (action != PacketAction.PASSED) append(" [").append(action.name.lowercase()).append(']')
		}
		return "#$seq $arrow $id$notes"
	}
}

/**
 * Recent packets and per-type counters.
 *
 * Clientbound packets are recorded on the netty network thread and serverbound ones mostly on
 * the client thread, so everything here is thread-safe.
 */
object PacketLog {
	const val CAPACITY = 1024

	private val fileLogger = LoggerFactory.getLogger("wisp/packets")
	private val ring = ArrayDeque<PacketEntry>(CAPACITY)
	private val counts = ConcurrentHashMap<String, LongAdder>()
	private val nextSeq = AtomicLong(1)

	/** Off by default: a full buffer keeps up to [CAPACITY] packets, chunks included, in memory. */
	@Volatile
	var enabled = false

	/** Write every recorded packet, with its fields, to `logs/latest.log`. */
	@Volatile
	var toFile = false

	/** Echo every recorded packet to chat. Set an include filter first or this floods. */
	@Volatile
	var toChat = false

	fun record(packet: Packet<*>, action: PacketAction, bundled: Boolean = false) {
		if (!enabled || !MasterSwitch.allowsSafe) return

		// A bundle is only a wrapper the server uses to apply several packets in the same tick.
		if (packet is BundlePacket<*>) {
			for (sub in packet.subPackets()) record(sub, action, bundled = true)
			return
		}

		val id = packet.type().toString()
		counts.computeIfAbsent(id) { LongAdder() }.increment()
		if (!PacketFilter.shouldLog(id)) return

		val entry = PacketEntry(nextSeq.getAndIncrement(), System.nanoTime(), id, packet, action, bundled)
		synchronized(ring) {
			if (ring.size >= CAPACITY) ring.removeFirst()
			ring.addLast(entry)
		}

		if (toFile) fileLogger.info("{} {}", entry.summary(), PacketDescriber.describe(packet))
		if (toChat) {
			val minecraft = Minecraft.getInstance()
			// Chat may only be touched from the client thread.
			minecraft.execute { minecraft.player?.sendSystemMessage(Component.literal(entry.summary())) }
		}
	}

	fun tail(count: Int): List<PacketEntry> = synchronized(ring) { ring.takeLast(count) }

	fun find(seq: Long): PacketEntry? = synchronized(ring) { ring.firstOrNull { it.seq == seq } }

	/** Packet ids seen this session with how often, most frequent first. Counts ignore the log filters. */
	fun stats(): List<Pair<String, Long>> =
		counts.map { it.key to it.value.sum() }.sortedByDescending { it.second }

	fun knownIds(): Set<String> = counts.keys

	fun reset() {
		synchronized(ring) { ring.clear() }
		counts.clear()
	}
}
