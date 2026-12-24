package net.jerryxf.wisp.client.net

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Substring filters over packet ids such as `clientbound/minecraft:set_entity_motion`, for what gets
 * recorded. What happens to a packet is chosen per [PacketKind] instead.
 *
 * Read from the network thread and written from the client thread, hence the concurrent lists.
 */
object PacketFilter {
	/** If not empty, only ids containing one of these are recorded. */
	val include = CopyOnWriteArrayList<String>()

	/** Ids containing one of these are never recorded. */
	val exclude = CopyOnWriteArrayList<String>()

	fun shouldRecord(id: String): Boolean =
		(include.isEmpty() || include.any { it in id }) && exclude.none { it in id }

	fun clear() {
		include.clear()
		exclude.clear()
	}
}
