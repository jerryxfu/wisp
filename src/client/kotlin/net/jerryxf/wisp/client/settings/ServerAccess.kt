package net.jerryxf.wisp.client.settings

import net.minecraft.client.multiplayer.resolver.ServerAddress
import net.minecraft.network.Connection
import java.util.TreeSet

/**
 * Knows where the player is and which servers they put on the list. [MasterSwitch] decides with it
 * what may run. Anything it cannot identify counts as not trusted.
 *
 * It goes by the address the game really connects to, reported by `ConnectScreenMixin`, and not by
 * vanilla's `ServerData`: when a server transfers the player to another one, vanilla keeps the
 * `ServerData` of the first.
 *
 * Changed from the client thread only. [trusted] is also read by the network thread.
 */
object ServerAccess {
	enum class Place {
		/** Not in a world. */
		NOWHERE,
		SINGLEPLAYER,
		LISTED,
		UNLISTED,

		/** On a server without an address of its own, such as a Realm. */
		UNKNOWN,
	}

	private const val DEFAULT_PORT = 25565

	private val list = TreeSet<String>()

	/** Address of the connection being made, until the world behind it is entered. */
	private var connecting: String? = null
	private var connection: Connection? = null

	/** The server the player is on, as it would appear on the list. Null in singleplayer and when unknown. */
	var address: String? = null
		private set

	var place = Place.NOWHERE
		private set

	/** In singleplayer or on a listed server. */
	@Volatile
	var trusted = false
		private set

	val servers: List<String> get() = list.toList()

	fun allow(server: String) {
		list.add(server)
		update()
	}

	fun remove(server: String) {
		list.remove(server)
		update()
	}

	fun replaceAll(servers: Collection<String>) {
		list.clear()
		list.addAll(servers)
		update()
	}

	/** Turns typed text into a list entry, or null when it is not an address. */
	fun parse(text: String): String? {
		val trimmed = text.trim()
		if (trimmed.any { it.isWhitespace() } || !ServerAddress.isValidAddress(trimmed)) return null
		return entryFor(ServerAddress.parseString(trimmed))
	}

	/** Lowercase host, plus the port when it is not the default one. */
	private fun entryFor(server: ServerAddress): String? {
		val host = server.host.lowercase().trimEnd('.').ifEmpty { return null }
		val shown = if (':' in host) "[$host]" else host
		return if (server.port == DEFAULT_PORT) shown else "$shown:${server.port}"
	}

	/** A connection attempt starts, either from the menu or because the current server transfers the player. */
	@JvmStatic
	fun onConnecting(server: ServerAddress) {
		connecting = entryFor(server)
		connection = null
		update()
	}

	/** Runs on joining, and again on the same connection each time a server sends the player back to configuration. */
	fun onEnterWorld(entered: Connection, isRealm: Boolean) {
		if (entered !== connection) {
			connection = entered
			address = if (entered.isMemoryConnection || isRealm) null else connecting
			connecting = null
		}
		update()
	}

	fun onLeaveWorld(left: Connection) {
		if (left === connection) connection = null
		update()
	}

	private fun update() {
		val current = connection
		if (current == null) address = null
		place = when {
			current == null -> Place.NOWHERE
			// Only the world this game itself runs is connected through memory.
			current.isMemoryConnection -> Place.SINGLEPLAYER
			address == null -> Place.UNKNOWN
			address in list -> Place.LISTED
			else -> Place.UNLISTED
		}
		trusted = place == Place.SINGLEPLAYER || place == Place.LISTED
	}
}
