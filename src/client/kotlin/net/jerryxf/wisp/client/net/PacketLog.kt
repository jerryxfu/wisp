package net.jerryxf.wisp.client.net

import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.protocol.BundlePacket
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.PacketFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.LongAdder

enum class PacketAction { PASSED, DELAYED, HELD, DROPPED, CUSTOM }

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
	fun summary(short: Boolean = false): String {
		val arrow = if (flow == PacketFlow.CLIENTBOUND) "←" else "→"
		val notes = buildString {
			if (bundled) append(" (bundled)")
			if (action != PacketAction.PASSED) append(" [").append(action.name.lowercase()).append(']')
		}
		return "#$seq $arrow ${if (short) id.substringAfter('/').removePrefix("minecraft:") else id}$notes"
	}
}

/** The last one that was seen of its kind. */
class LatestPacket(val packet: Packet<*>, val nanos: Long)

/**
 * Recent packets and per-type counters.
 *
 * Clientbound packets are recorded on the netty network thread and serverbound ones mostly on
 * the client thread, so everything here is thread-safe.
 */
object PacketLog {
	const val CAPACITY = 1024
	private const val LINES_PER_TICK = 5

	private val ring = ArrayDeque<PacketEntry>(CAPACITY)
	private val counts = ConcurrentHashMap<String, LongAdder>()
	private val nextSeq = AtomicLong(1)

	/** Off by default: a full buffer keeps up to [CAPACITY] packets, chunks included, in memory. */
	@Volatile
	var enabled = false

	/** Lines for chat that were not shown yet, and how many more there were. */
	private val lines = ArrayList<PacketEntry>()
	private var skipped = 0

	/** Counts every packet. Records it when recording is on, or when the player wants its kind in chat. */
	fun record(packet: Packet<*>, action: PacketAction, bundled: Boolean = false) {
		if (!MasterSwitch.allowsSafe) return

		// A bundle is only a wrapper the server uses to apply several packets in the same tick.
		if (packet is BundlePacket<*>) {
			for (sub in packet.subPackets()) record(sub, action, bundled = true)
			return
		}

		val kind = PacketKinds.of(packet.type())
		val id = kind?.id ?: packet.type().toString()
		counts.computeIfAbsent(id) { LongAdder() }.increment()
		if (action != PacketAction.CUSTOM) kind?.latest = LatestPacket(packet, System.nanoTime())
		val toChat = kind?.log == true
		if (!toChat && !(enabled && PacketFilter.shouldRecord(id))) return

		val entry = PacketEntry(nextSeq.getAndIncrement(), System.nanoTime(), id, packet, action, bundled)
		synchronized(ring) {
			if (ring.size >= CAPACITY) ring.removeFirst()
			ring.addLast(entry)
		}
		if (toChat) synchronized(lines) { if (lines.size < LINES_PER_TICK) lines += entry else skipped++ }
	}

	/** Shows what came in since the last tick in chat. Not more than a few lines: the game also writes its chat to the log file. */
	fun tick(minecraft: Minecraft) {
		val (entries, more) = synchronized(lines) {
			if (lines.isEmpty()) return
			(lines.toList() to skipped).also {
				lines.clear()
				skipped = 0
			}
		}
		val player = minecraft.player ?: return
		for (entry in entries) {
			val fields = HoverEvent.ShowText(Component.literal(PacketDescriber.describe(entry.packet)))
			player.sendSystemMessage(Component.literal(entry.summary(short = true)).withStyle { it.withHoverEvent(fields) })
		}
		if (more > 0) player.sendSystemMessage(Component.literal("and $more more").withStyle(ChatFormatting.GRAY))
	}

	fun tail(count: Int): List<PacketEntry> = synchronized(ring) { ring.takeLast(count) }

	fun find(seq: Long): PacketEntry? = synchronized(ring) { ring.firstOrNull { it.seq == seq } }

	fun count(kind: PacketKind): Long = counts[kind.id]?.sum() ?: 0

	/** Packet ids seen this session with how often, most frequent first. Counts ignore the filters. */
	fun stats(): List<Pair<String, Long>> =
		counts.map { it.key to it.value.sum() }.sortedByDescending { it.second }

	fun knownIds(): Set<String> = counts.keys

	fun reset() {
		synchronized(ring) { ring.clear() }
		counts.clear()
	}
}
