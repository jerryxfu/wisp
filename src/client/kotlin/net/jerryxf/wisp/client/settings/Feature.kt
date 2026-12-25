package net.jerryxf.wisp.client.settings

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonPrimitive
import net.jerryxf.wisp.client.chat.ChatLock
import net.jerryxf.wisp.client.flight.ElytraHud
import net.jerryxf.wisp.client.flight.PathMarker
import net.jerryxf.wisp.client.health.ServerHealth
import net.jerryxf.wisp.client.menu.PacketPanel
import net.jerryxf.wisp.client.menu.ProtectionPanel
import net.jerryxf.wisp.client.net.PacketDelay
import net.jerryxf.wisp.client.net.PacketFilter
import net.jerryxf.wisp.client.net.PacketLog
import net.jerryxf.wisp.client.net.PacketTap
import net.jerryxf.wisp.client.protect.CrashProtection
import net.jerryxf.wisp.client.render.BlockMarks
import net.jerryxf.wisp.client.render.EntityEsp
import kotlin.reflect.KMutableProperty0

/**
 * One value the player can change. It does not hold the value, it points at the property of the
 * feature that does, so the menu, the commands and the settings file can never disagree.
 */
sealed class Option(val key: String, val name: String) {
	/** Whether it is doing something, for the count behind the feature's name. Null when it cannot be off, like a range. */
	open val isOn: Boolean? get() = null

	abstract fun write(): JsonElement
	abstract fun read(json: JsonElement)

	class Switch(key: String, name: String, val get: () -> Boolean, val set: (Boolean) -> Unit) : Option(key, name) {
		constructor(key: String, name: String, property: KMutableProperty0<Boolean>) : this(key, name, property::get, property::set)

		override val isOn get() = get()
		override fun write() = JsonPrimitive(get())
		override fun read(json: JsonElement) = set(json.asBoolean)
	}

	/** [range] is what the slider spans, [limits] what is accepted from a command or the file. */
	class Slider(
		key: String, name: String,
		val get: () -> Int, val set: (Int) -> Unit,
		val range: IntRange, val step: Int, val unit: String,
		private val limits: IntRange = range,
	) : Option(key, name) {
		constructor(
			key: String, name: String, property: KMutableProperty0<Int>,
			range: IntRange, step: Int, unit: String, limits: IntRange = range,
		) : this(key, name, property::get, property::set, range, step, unit, limits)

		override val isOn get() = if (range.first == 0) get() > 0 else null
		override fun write() = JsonPrimitive(get())
		override fun read(json: JsonElement) = set(json.asInt.coerceIn(limits))
	}

	/** One of a few named choices. Saved by name, so that the order can change. */
	class Choice(key: String, name: String, val labels: List<String>, val get: () -> Int, val set: (Int) -> Unit) : Option(key, name) {
		override fun write() = JsonPrimitive(labels[get()].lowercase())
		override fun read(json: JsonElement) {
			val index = labels.indexOfFirst { it.equals(json.asString, ignoreCase = true) }
			if (index >= 0) set(index)
		}
	}

	/** Edited as one line of text. */
	sealed class Line(key: String, name: String) : Option(key, name) {
		abstract val text: String

		/** Whether [typed] makes sense. If it does not, nothing changes. */
		abstract fun accept(typed: String): Boolean
	}

	/** A value that is typed, such as a number without a known range. [isLong] asks for a wide text box. */
	class Text(
		key: String, name: String,
		val get: () -> String, val set: (String) -> Boolean,
		val isLong: Boolean = false,
	) : Line(key, name) {
		override val text get() = get()
		override fun accept(typed: String) = set(typed)
		override fun write() = JsonPrimitive(text)
		override fun read(json: JsonElement) {
			accept(json.asString)
		}
	}

	/** A list of short texts, separated by commas. */
	class Words(key: String, name: String, private val list: MutableList<String>) : Line(key, name) {
		override val text get() = list.joinToString(", ")

		override fun accept(typed: String): Boolean {
			replace(typed.split(','))
			return true
		}

		private fun replace(words: List<String>) {
			val clean = words.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
			if (clean == list.toList()) return
			list.clear()
			list.addAll(clean)
		}

		override val isOn get() = list.isNotEmpty()
		override fun write() = JsonArray().also { array -> list.forEach(array::add) }
		override fun read(json: JsonElement) = replace(json.asJsonArray.map { it.asString })
	}
}

/**
 * Something the player can switch on. [needsPermission] marks what many servers forbid. Whatever its
 * own switch says, a feature only runs while [allowed] is true.
 */
class Feature(
	val id: String,
	val name: String,
	val description: String,
	val needsPermission: Boolean,
	enabled: KMutableProperty0<Boolean>,
	val options: List<Option> = emptyList(),
	/** Options that are somewhere else in the menu than under the feature. They are saved with it. */
	val elsewhere: List<Option> = emptyList(),
) {
	val enabled = Option.Switch("enabled", name, enabled)

	/** Whether [MasterSwitch] lets it run here and now. */
	val allowed: Boolean get() = if (needsPermission) MasterSwitch.allowsRestricted else MasterSwitch.allowsSafe
}

/** Every feature, in menu order. Adding one here gives it a row in the menu and a place in the settings file. */
object Features {
	val elytraGuide = Feature(
		"elytra_guide", "Elytra flight directors", "Shows where to look to gain height or glide far.",
		needsPermission = false, ElytraHud::enabled,
		listOf(
			Option.Choice(
				"mode", "Mode", ElytraHud.Mode.entries.map { it.label },
				get = { ElytraHud.mode.ordinal }, set = { ElytraHud.mode = ElytraHud.Mode.entries[it] },
			),
			Option.Switch("sneak_switches", "Sneak in the air to cycle between modes.", ElytraHud::sneakSwitches),
			Option.Switch("numbers", "Display speed, heights, and elytra time left.", ElytraHud::numbers),
			Option.Switch("wear_sign", "Alert when the elytra is almost worn out", ElytraHud::wearSign),
			Option.Switch("path_marker", "Flight path marker", PathMarker::enabled),
		),
	)

	val serverHealth = Feature(
		"server_health", "Server health display", "Shows how fast the server runs, and says when it hangs.",
		needsPermission = false, ServerHealth::enabled,
		listOf(
			Option.Switch("line", "TPS and ping", ServerHealth::line),
			Option.Switch("signs", "Signs when it hangs or is gone", ServerHealth::signs),
		),
	)

	val entityBoxes = Feature(
		"entity_boxes", "ESP", "Extrasensory perception: outlines players, mobs and items.",
		needsPermission = true, EntityEsp::enabled,
		listOf(
			Option.Choice(
				"style", "Style", EntityEsp.Style.entries.map { it.label },
				get = { EntityEsp.style.ordinal }, set = { EntityEsp.style = EntityEsp.Style.entries[it] },
			),
			Option.Switch("through_walls", "Through walls", EntityEsp::throughWalls),
			Option.Switch("tracers", "Lines from the crosshair", EntityEsp::tracers),
			Option.Switch("labels", "Name and distance", EntityEsp::labels),
			Option.Slider("range", "Range", EntityEsp::range, 1..EntityEsp.MAX_RANGE, step = 8, unit = "blocks"),
			target("players", "Players", EntityEsp.Target.PLAYERS),
			target("hostile", "Hostile mobs", EntityEsp.Target.HOSTILE),
			target("passive", "Other mobs", EntityEsp.Target.PASSIVE),
			target("items", "Dropped items", EntityEsp.Target.ITEMS),
		),
	)

	val blockMarks = Feature(
		"block_marks", "Block markers", "Highlights a block for a while with Shift and a middle click.",
		needsPermission = false, BlockMarks::enabled,
		listOf(
			Option.Switch("shift_click", "Shift + middle click marks a block", BlockMarks::shiftClick),
			Option.Slider("seconds", "Gone after", BlockMarks::seconds, BlockMarks.SECONDS_RANGE, step = 10, unit = "seconds"),
			Option.Switch("distance", "Show how far away it is", BlockMarks::distance),
			Option.Switch("through_walls", "Through walls", BlockMarks::throughWalls),
		),
	)

	/** On the Packets page. */
	val delayAllSent = Option.Slider("delay_out_ms", "Delay everything sent", PacketDelay::outboundMs, 0..2000, step = 50, unit = "ms", limits = 0..PacketDelay.MAX_MS)
	val delayAllReceived = Option.Slider("delay_in_ms", "Delay everything received", PacketDelay::inboundMs, 0..2000, step = 50, unit = "ms", limits = 0..PacketDelay.MAX_MS)

	val packetControl = Feature(
		"packet_control", "Packet control", "Delays, holds or drops the packets you choose on the Packets page.",
		needsPermission = true, PacketTap::control,
		listOf(Option.Switch("panel", "Panels in the inventory", PacketPanel::enabled)),
		elsewhere = listOf(delayAllSent, delayAllReceived),
	)

	val packetLog = Feature(
		"packet_log", "Packet recorder", "Remembers the latest packets for /wisp packets. Changes nothing.",
		needsPermission = false, PacketLog::enabled,
		listOf(
			Option.Words("include", "Only record these", PacketFilter.include),
			Option.Words("exclude", "Never record these", PacketFilter.exclude),
		),
	)

	val chatLock = Feature(
		"chat_lock", "Chat lock", "Does not send your chat messages until you click on them. Commands still work.",
		needsPermission = false, ChatLock::enabled,
	)

	val maxEntities = Option.Slider("max_entities", "Max entities drawn", CrashProtection::maxEntities, CrashProtection.ENTITY_RANGE, step = 100, unit = "entities")

	/** A button behind the name on the Client page. */
	val pinProtection = Option.Switch("panel", "Pin to the inventory", ProtectionPanel::enabled)

	/** Its options are on the Client page. */
	val crashProtection = Feature(
		"crash_protection", "Crash protection", "Leaves out what is too much to draw.",
		needsPermission = false, CrashProtection::enabled,
		elsewhere = listOf(
			maxEntities,
			Option.Switch("alerts", "Alert on too many or low memory", CrashProtection::alerts),
			pinProtection,
		),
	)

	/** How the menu groups them. */
	val groups = listOf(
		"Display" to listOf(elytraGuide, serverHealth, entityBoxes, blockMarks),
		"Packets" to listOf(packetControl, packetLog),
		"Chat" to listOf(chatLock),
		"Protection" to listOf(crashProtection),
	)

	val all = groups.flatMap { it.second }

	private fun target(key: String, name: String, target: EntityEsp.Target) = Option.Switch(
		key, name,
		get = { target in EntityEsp.targets },
		set = { if (it) EntityEsp.targets.add(target) else EntityEsp.targets.remove(target) },
	)
}
