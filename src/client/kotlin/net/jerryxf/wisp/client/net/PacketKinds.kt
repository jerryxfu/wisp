package net.jerryxf.wisp.client.net

import com.google.gson.JsonObject
import net.jerryxf.wisp.Wisp
import net.minecraft.network.ProtocolInfo
import net.minecraft.network.protocol.PacketFlow
import net.minecraft.network.protocol.PacketType
import net.minecraft.network.protocol.game.GamePacketTypes
import net.minecraft.network.protocol.game.GameProtocols

/** What Wisp does with a kind of packet. */
enum class Treatment(val label: String) {
	/** Goes through, or waits as long as everything in its direction does. */
	NORMAL("Normal"),

	/** Waits for its own time. */
	DELAY("Delay"),

	/** Waits until the player releases it. */
	HOLD("Hold"),

	/** Never arrives. */
	DROP("Drop"),
}

/**
 * One kind of packet, and what the player chose for it.
 *
 * Changed from the client thread, read from the network thread too.
 */
class PacketKind internal constructor(
	internal val type: PacketType<*>,
	/** Such as `serverbound/minecraft:container_click`. */
	val id: String,
	/** The game's own name, such as `container_click`. */
	val name: String,
	val sent: Boolean,
	/** What it does, in plain words. */
	val words: String,
	/** What goes wrong when it does not arrive. */
	val warning: String?,
) {
	/** Packets with the same one never overtake each other. */
	internal val order: Any = ORDERED.firstOrNull { sent && name in it } ?: this

	private val pinnedAtFirst = sent && name in PINNED

	@Volatile
	var treatment = Treatment.NORMAL
		private set

	/** For [Treatment.DELAY]. */
	@Volatile
	var delayMs = FIRST_DELAY_MS

	/** Show it in chat. */
	@Volatile
	var log = false

	/** Whether it is on the panel in the inventory. */
	@Volatile
	var pinned = pinnedAtFirst

	/** The last one that was seen in this world, to look at. */
	@Volatile
	var latest: LatestPacket? = null
		internal set

	val isChanged: Boolean get() = treatment != Treatment.NORMAL || log

	/** The name for commands. The game uses some names in both directions. */
	val commandName: String get() = (if (sent) "sent." else "received.") + name.replace('/', '.')

	val arrow: String get() = if (sent) "→" else "←"

	/** Anything but normal also turns on packet control, or choosing it would do nothing. */
	fun choose(treatment: Treatment) {
		if (treatment != Treatment.NORMAL) PacketTap.control = true
		if (treatment == this.treatment) return
		this.treatment = treatment
		PacketDelay.onChosen(this)
	}

	/** Back to the start. What was on hold for it goes. */
	fun reset() {
		choose(Treatment.NORMAL)
		delayMs = FIRST_DELAY_MS
		log = false
		pinned = pinnedAtFirst
	}

	/** Whatever was on hold is gone by then. */
	internal fun leaveWorld() {
		latest = null
		if (treatment == Treatment.HOLD) treatment = Treatment.NORMAL
	}

	/** Null when nothing differs from the start. Holding is for one visit, so that clicks never vanish by surprise. */
	internal fun write(): JsonObject? = JsonObject().apply {
		if (treatment == Treatment.DELAY || treatment == Treatment.DROP) addProperty("do", treatment.label.lowercase())
		if (delayMs != FIRST_DELAY_MS) addProperty("delay_ms", delayMs)
		if (log) addProperty("log", true)
		if (pinned != pinnedAtFirst) addProperty("pinned", pinned)
	}.takeIf { it.size() > 0 }

	internal fun read(json: JsonObject) {
		treatment = Treatment.entries.firstOrNull { it != Treatment.HOLD && it.label.equals(json.get("do")?.asString, ignoreCase = true) } ?: Treatment.NORMAL
		delayMs = (json.get("delay_ms")?.asInt ?: FIRST_DELAY_MS).coerceIn(0, PacketDelay.MAX_MS)
		log = json.get("log")?.asBoolean ?: false
		pinned = json.get("pinned")?.asBoolean ?: pinnedAtFirst
	}

	private companion object {
		const val FIRST_DELAY_MS = 500

		val PINNED = setOf("container_click", "container_close")

		/**
		 * Where the order matters to the server. A menu that is closed ignores the clicks that come
		 * after it, a second position without the end of a tick in between gets you kicked, and so
		 * does chat that is out of order.
		 */
		val ORDERED = listOf(
			setOf(
				"container_click", "container_close", "container_button_click", "container_slot_state_changed", "place_recipe", "rename_item",
				"select_trade", "set_beacon", "set_creative_mode_slot", "bundle_item_selected",
			),
			setOf(
				"move_player_pos", "move_player_rot", "move_player_pos_rot", "move_player_status_only", "client_tick_end", "accept_teleportation", "move_vehicle",
			),
			setOf("chat", "chat_command", "chat_command_signed", "chat_ack", "chat_session_update"),
		)
	}
}

class PacketGroup internal constructor(val name: String, val kinds: List<PacketKind>)

/** Every kind of packet there is while playing. The kinds come from the game, the words from [PacketNames]. */
object PacketKinds {
	private val byType: Map<PacketType<*>, PacketKind>

	val sent: List<PacketGroup>
	val received: List<PacketGroup>
	val all: List<PacketKind>

	/** Kinds without words, after an update of the game. */
	val unknown: List<PacketKind> get() = all.filter { it.words.isEmpty() }

	/** Names with words that the game does not have. */
	val outdated: List<String>

	init {
		val types = HashMap<PacketType<*>, PacketKind>()
		val leftOver = ArrayList<String>()

		fun groups(text: String, details: ProtocolInfo.Details): List<PacketGroup> {
			val present = LinkedHashMap<String, PacketType<*>>()
			details.listPackets { type, _ -> if (type !in NOT_LISTED) present[type.id().let { if (it.namespace == "minecraft") it.path else it.toString() }] = type }

			fun kind(name: String, words: String, warning: String?): PacketKind? {
				val type = present.remove(name)
				if (type == null) {
					leftOver += name
					return null
				}
				return PacketKind(type, type.toString(), name, details.flow() == PacketFlow.SERVERBOUND, words, warning).also { types[type] = it }
			}

			val groups = LinkedHashMap<String, MutableList<PacketKind>>()
			var group = ""
			for (line in text.lines()) {
				if (line.startsWith("# ")) {
					group = line.drop(2)
					continue
				}
				val parts = line.split('|').map { it.trim() }
				kind(parts[0], parts[1], parts.getOrNull(2))?.let { groups.getOrPut(group, ::ArrayList).add(it) }
			}
			for (name in present.keys.toList()) kind(name, "", null)?.let { groups.getOrPut("Other", ::ArrayList).add(it) }
			return groups.map { (name, kinds) -> PacketGroup(name, kinds) }
		}

		sent = groups(PacketNames.SENT, GameProtocols.SERVERBOUND_TEMPLATE.details())
		received = groups(PacketNames.RECEIVED, GameProtocols.CLIENTBOUND_TEMPLATE.details())
		all = (sent + received).flatMap { it.kinds }
		byType = types
		outdated = leftOver
	}

	/** Null for packets from outside of playing, which are never touched. */
	fun of(type: PacketType<*>): PacketKind? = byType[type]

	/** By its id, its [PacketKind.commandName], or its name alone when only one direction has it. */
	fun find(text: String): PacketKind? =
		all.firstOrNull { it.id == text || it.commandName == text } ?: all.filter { it.name == text }.singleOrNull()

	/** What was on hold or seen in this world stays in this world. */
	fun onLeaveWorld() = all.forEach(PacketKind::leaveWorld)

	fun write() = JsonObject().apply {
		for (kind in all) kind.write()?.let { add(kind.id, it) }
	}

	fun read(json: JsonObject) {
		for (kind in all) {
			try {
				kind.read(json.get(kind.id) as? JsonObject ?: JsonObject())
			} catch (e: Exception) {
				Wisp.logger.warn("Ignoring what was saved for {}", kind.id, e)
			}
		}
	}

	/**
	 * Bundles are only a wrapper, and the packets inside have kinds of their own. The other two switch
	 * the connection to another protocol, and are never held or dropped. See [PacketTap].
	 */
	private val NOT_LISTED: Set<PacketType<*>>
		get() = setOf(
			GamePacketTypes.CLIENTBOUND_BUNDLE, GamePacketTypes.CLIENTBOUND_BUNDLE_DELIMITER,
			GamePacketTypes.CLIENTBOUND_START_CONFIGURATION, GamePacketTypes.SERVERBOUND_CONFIGURATION_ACKNOWLEDGED,
		)
}
