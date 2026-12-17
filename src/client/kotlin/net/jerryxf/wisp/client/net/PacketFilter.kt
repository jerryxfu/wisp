package net.jerryxf.wisp.client.net

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Substring filters over packet ids such as `clientbound/minecraft:set_entity_motion`.
 *
 * Read from the network thread and written from the client thread, hence the concurrent lists.
 */
object PacketFilter {
	/** If not empty, only ids containing one of these are logged. */
	val include = CopyOnWriteArrayList<String>()

	/** Ids containing one of these are never logged. */
	val exclude = CopyOnWriteArrayList<String>()

	/** Ids containing one of these are discarded instead of being sent or handled. */
	val drop = CopyOnWriteArrayList<String>()

	fun shouldLog(id: String): Boolean =
		(include.isEmpty() || include.any { it in id }) && exclude.none { it in id }

	fun shouldDrop(id: String): Boolean = drop.any { it in id }

	fun clear() {
		include.clear()
		exclude.clear()
		drop.clear()
	}
}
