package net.jerryxf.wisp.client.settings

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonPrimitive
import net.jerryxf.wisp.client.chat.ChatLock
import net.jerryxf.wisp.client.flight.ElytraGuide
import net.jerryxf.wisp.client.flight.ElytraHud
import net.jerryxf.wisp.client.flight.PaceSlider
import net.jerryxf.wisp.client.flight.PathMarker
import net.jerryxf.wisp.client.health.ServerHealth
import net.jerryxf.wisp.client.menu.PacketPanel
import net.jerryxf.wisp.client.menu.ProtectionPanel
import net.jerryxf.wisp.client.net.PacketDelay
import net.jerryxf.wisp.client.net.PacketFilter
import net.jerryxf.wisp.client.net.PacketLog
import net.jerryxf.wisp.client.net.PacketTap
import net.jerryxf.wisp.client.notes.Notes
import net.jerryxf.wisp.client.protect.CrashProtection
import net.jerryxf.wisp.client.render.BlockMarks
import net.jerryxf.wisp.client.render.EntityEsp
import net.jerryxf.wisp.client.render.Esp
import net.jerryxf.wisp.client.render.EspTarget
import net.jerryxf.wisp.client.render.StorageEsp
import net.jerryxf.wisp.client.speedrun.EyeThrows
import net.jerryxf.wisp.client.speedrun.EyeZoom
import net.jerryxf.wisp.client.speedrun.PieDisplay
import net.jerryxf.wisp.client.speedrun.RunTimer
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

	/**
	 * [color] is what it shows in the world, for a swatch in front of its name. [more] are switches in columns of their own, behind it in
	 * the same row. They have to be in [Feature.elsewhere] to be saved.
	 */
	class Switch(
		key: String, name: String, val get: () -> Boolean, val set: (Boolean) -> Unit,
		val color: Int? = null, val more: List<Switch> = emptyList(),
	) : Option(key, name) {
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

	/**
	 * One of a few named choices. Saved by name, so that the order can change. With [steps] the first choice is not a button but
	 * a slider, and moving that also chooses it.
	 */
	class Choice(key: String, name: String, val labels: List<String>, val get: () -> Int, val set: (Int) -> Unit, val steps: Steps? = null) : Option(key, name) {
		override fun write() = JsonPrimitive(labels[get()].lowercase())
		override fun read(json: JsonElement) {
			val index = labels.indexOfFirst { it.equals(json.asString, ignoreCase = true) }
			if (index >= 0) set(index)
		}
	}

	/** A few steps between two ends, which have a name. [stepName] is what the one that is chosen is called. It has to be in [Feature.elsewhere] to be saved. */
	class Steps(
		key: String, name: String, val get: () -> Int, val set: (Int) -> Unit,
		val count: Int, val start: String, val end: String, val stepName: () -> String,
		/** From the first step to the last, also in between. */
		val color: (step: Float) -> Int,
	) : Option(key, name) {
		override fun write() = JsonPrimitive(get())
		override fun read(json: JsonElement) = set(json.asInt.coerceIn(0, count - 1))
	}

	/** Edited as one line of text. */
	sealed class Line(key: String, name: String) : Option(key, name) {
		abstract val text: String

		/** Shown in the box while there is no text. */
		open val empty: String get() = "none"

		/** Whether [typed] makes sense. If it does not, nothing changes. */
		abstract fun accept(typed: String): Boolean
	}

	/** A value that is typed, such as a number without a known range. [isLong] asks for a wide text box. */
	class Text(
		key: String, name: String,
		val get: () -> String, val set: (String) -> Boolean,
		val isLong: Boolean = false,
		override val empty: String = "none",
	) : Line(key, name) {
		override val text get() = get()
		override fun accept(typed: String) = set(typed)
		override fun write() = JsonPrimitive(text)
		override fun read(json: JsonElement) {
			accept(json.asString)
		}
	}

	/** A list of short texts, separated by commas. [empty] says what it means when there are none. */
	class Words(key: String, name: String, private val list: MutableList<String>, override val empty: String = "none") : Line(key, name) {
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
	/** For where several features are named in one line. */
	val shortName: String = name,
	/** What is good to know, below the options in the menu. */
	val note: String? = null,
) {
	val enabled = Option.Switch("enabled", name, enabled)

	/** What a search looks through, besides the name and description. */
	val optionNames: List<String> get() = options.flatMap { option ->
		listOfNotNull(option.name, (option as? Option.Choice)?.steps?.name) + (option as? Option.Switch)?.more.orEmpty().map { it.name }
	}

	/** Whether [MasterSwitch] lets it run here and now. */
	val allowed: Boolean get() = if (needsPermission) MasterSwitch.allowsRestricted else MasterSwitch.allowsSafe
}

/** Every feature, in menu order. Adding one here gives it a row in the menu and a place in the settings file. */
object Features {
	private val elytraPace = Option.Steps(
		"pace", "Height or speed", { ElytraHud.pace }, { ElytraHud.pace = it },
		ElytraGuide.PACES, start = "more height", end = "more speed", stepName = { ElytraHud.paceName }, color = PaceSlider::color,
	)

	val elytraGuide = Feature(
		"elytra_guide", "Elytra flight directors", "Shows where to look to gain height, go fast or glide far.",
		needsPermission = false, ElytraHud::enabled,
		listOf(
			Option.Choice(
				"mode", "Mode", ElytraHud.Mode.entries.map { it.label },
				get = { ElytraHud.mode.ordinal }, set = { ElytraHud.mode = ElytraHud.Mode.entries[it] }, steps = elytraPace,
			),
			Option.Switch("sneak_switches", "Sneak in the air to cycle between modes", ElytraHud::sneakSwitches),
			Option.Switch("numbers", "Display speed, heights, and elytra time left", ElytraHud::numbers),
			Option.Switch("wear_sign", "Alert when your elytra is about to break", ElytraHud::wearSign),
			Option.Switch("terrain_sign", "Alert when you are about to hit terrain", ElytraHud::terrainSign),
			Option.Switch("stall_sign", "Alert when you are about to stall", ElytraHud::stallSign),
			Option.Switch("path_marker", "Flight path marker", PathMarker::enabled),
		),
		elsewhere = listOf(elytraPace),
		note = "If you are on Lunar Client, make sure HUD Caching is disabled for a smoother interface.",
	)

	val serverHealth = Feature(
		"server_health", "Server health display", "Shows some server metrics and detects hangs.",
		needsPermission = false, ServerHealth::enabled,
		listOf(
			Option.Switch("line", "TPS and ping", ServerHealth::line),
			Option.Switch("signs", "Alert on a hang or when the connection is lost", ServerHealth::signs),
		),
	)

	private val espTargets = espTargets(EntityEsp, EntityEsp.Target.entries)

	val entityBoxes = Feature(
		"entity_boxes", "Extrasensory perception (ESP)", "Boxes around entities.",
		needsPermission = true, EntityEsp::enabled,
		espRanges(EntityEsp) + espTargets,
		elsewhere = espTargets.flatMap { it.more },
		shortName = "ESP",
	)

	private val storageTargets = espTargets(StorageEsp, StorageEsp.Target.entries)

	val storageBoxes = Feature(
		"storage_boxes", "Storage ESP", "Boxes around storage block entities.",
		needsPermission = true, StorageEsp::enabled,
		espRanges(StorageEsp) + storageTargets,
		elsewhere = storageTargets.flatMap { it.more },
	)

	val blockMarks = Feature(
		"block_marks", "Block markers", "Highlights a block for a while with Shift + middle click.",
		needsPermission = false, BlockMarks::enabled,
		listOf(
			Option.Slider("seconds", "Remove after", BlockMarks::seconds, BlockMarks.SECONDS_RANGE, step = 10, unit = "seconds"),
			Option.Switch("distance", "Show distance", BlockMarks::distance),
			Option.Switch("through_walls", "Through walls", BlockMarks::throughWalls),
		),
	)

	val notes = Feature(
		"notes", "Notes", "Your own notes for every world, optionally with a location.",
		needsPermission = false, Notes::enabled,
		listOf(
			Option.Switch("panel", "Show the panel in the inventory", Notes::panel),
			Option.Switch("on_screen", "Show pinned notes on the screen", Notes::onScreen),
		),
	)

	/** On the Packets page. */
	val delayAllSent = Option.Slider("delay_out_ms", "Delay everything sent", PacketDelay::outboundMs, 0..2000, step = 50, unit = "ms", limits = 0..PacketDelay.MAX_MS)
	val delayAllReceived = Option.Slider("delay_in_ms", "Delay everything received", PacketDelay::inboundMs, 0..2000, step = 50, unit = "ms", limits = 0..PacketDelay.MAX_MS)

	val packetControl = Feature(
		"packet_control", "Packet control", "Delays, holds or drops packets you choose.",
		needsPermission = true, PacketTap::control,
		listOf(Option.Switch("panel", "Show panels in the inventory", PacketPanel::enabled)),
		elsewhere = listOf(delayAllSent, delayAllReceived),
	)

	val packetLog = Feature(
		"packet_log", "Packet recorder", "Remembers the latest packets for /wisp packets. Changes nothing.",
		needsPermission = false, PacketLog::enabled,
		listOf(
			Option.Words("include", "Only record these", PacketFilter.include, empty = "all"),
			Option.Words("exclude", "Never record these", PacketFilter.exclude),
		),
	)

	val chatLock = Feature(
		"chat_lock", "Chat lock", "Prevents you from accidentally sending chat messages unless you click on them. Commands still work.",
		needsPermission = false, ChatLock::enabled,
	)

	val maxEntities = Option.Slider("max_entities", "Max entities drawn", CrashProtection::maxEntities, CrashProtection.ENTITY_RANGE, step = 100, unit = "entities")

	/** A button behind the name on the Client page. */
	val pinProtection = Option.Switch("panel", "Pin to the inventory", ProtectionPanel::enabled)

	/** Its options are on the Client page. */
	val crashProtection = Feature(
		"crash_protection", "Crash protection", "Hides excessive entities to prevent your game from crashing.",
		needsPermission = false, CrashProtection::enabled,
		elsewhere = listOf(
			maxEntities,
			Option.Switch("alerts", "Alert on low memory or too many entities", CrashProtection::alerts),
			pinProtection,
		),
	)

	val eyeZoom = Feature(
		"eye_zoom", "Eye zoom", "Hold Z to measure an eye of ender pixel by pixel. You can change the key under Controls.",
		needsPermission = false, EyeZoom::enabled,
		listOf(Option.Slider("mouse_speed", "Mouse speed while zooming", EyeZoom::mouseSpeed, 1..30, step = 1, unit = "%", limits = 1..100)),
	)

	val pie = Feature(
		"pie", "Pie chart", "Shows in the eye zoom when there are spawners or chests that way. It is a part of the pie chart of F3.",
		needsPermission = false, PieDisplay::enabled,
		listOf(Option.Switch("always", "Show without the eye zoom too", PieDisplay::always)),
	)

	val eyeThrows = Feature(
		"stronghold", "Stronghold calculator", "Look at an eye of ender and press F3 + C. The chat then says where the stronghold is.",
		needsPermission = false, EyeThrows::enabled,
		listOf(Option.Switch("automatic", "Calculate after every eye, without a click", EyeThrows::automatic)),
	)

	val runTimer = Feature(
		"timer", "Speedrun timer", "Times how fast you beat the game, with splits and your best run. Press U to start or stop it.",
		needsPermission = false, RunTimer::enabled,
		listOf(
			Option.Switch("automatic", "Start by itself in a new singleplayer world", RunTimer::automatic),
			Option.Switch("real", "Show real time", RunTimer::showReal),
			Option.Switch("splits", "Show splits", RunTimer::showSplits),
			Option.Switch("friends", "Count what friends reach too", RunTimer::friends),
		),
	)

	/** How the menu groups them. */
	val groups = listOf(
		"Display" to listOf(elytraGuide, serverHealth, entityBoxes, storageBoxes, blockMarks, notes),
		"Packets" to listOf(packetControl, packetLog),
		"Chat" to listOf(chatLock),
		"Protection" to listOf(crashProtection),
		"Speedrun" to listOf(eyeZoom, pie, eyeThrows, runTimer),
	)

	val all = groups.flatMap { it.second }

	/** What every option is for a new player. This runs before the settings file is read. */
	private val defaults = all.flatMap { it.options + it.elsewhere + it.enabled }.associateWith { it.write() }

	fun reset(options: List<Option>) = options.forEach { option -> defaults[option]?.let(option::read) }

	private fun espRanges(esp: Esp<*>) = listOf(
		Option.Switch("through_walls", "Through walls", esp::throughWalls),
		Option.Slider("range", "Box range", esp::range, 8..Esp.MAX_RANGE, step = 8, unit = "blocks", limits = 1..Esp.MAX_RANGE),
		Option.Slider("tracer_range", "Tracer range", esp::tracerRange, 8..Esp.MAX_RANGE, step = 8, unit = "blocks", limits = 1..Esp.MAX_RANGE),
	)

	/** Per category a switch for its boxes, and behind it one for its tracers and one for its labels. */
	private fun <T> espTargets(esp: Esp<T>, all: List<T>) where T : Enum<T>, T : EspTarget = all.map { target ->
		target(target.key, target.label, target, esp.targets, more = listOf(
			target("tracer_${target.key}", "${target.label} tracers", target, esp.tracerTargets),
			// Named after what it shows too, for the search.
			target("label_${target.key}", "${target.label} labels, name and distance", target, esp.labelTargets),
		))
	}

	private fun <T : EspTarget> target(key: String, name: String, target: T, chosen: MutableSet<T>, more: List<Option.Switch> = emptyList()) = Option.Switch(
		key, name,
		get = { target in chosen },
		set = { if (it) chosen.add(target) else chosen.remove(target) },
		color = target.color, more = more,
	)
}
