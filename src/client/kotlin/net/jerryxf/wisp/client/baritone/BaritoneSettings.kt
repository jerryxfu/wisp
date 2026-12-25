package net.jerryxf.wisp.client.baritone

import baritone.api.BaritoneAPI
import baritone.api.Settings
import baritone.api.utils.SettingsUtil
import net.jerryxf.wisp.client.settings.Option
import java.awt.Color

/**
 * Reads and changes Baritone's settings the way its `#set` command does, on the same objects, so the
 * two always agree. Uses only `baritone.api`, because the released jar has other names for the rest.
 */
internal object BaritoneSettings {
	private const val HIGHEST_FALL = "maxFallHeightNoWater"

	/** With a plainer name each, in menu order. Not every version of Baritone has all of them. */
	private val mostUsed = linkedMapOf(
		"freeLook" to "Free look",
		"allowBreak" to "Break blocks",
		"allowPlace" to "Place blocks",
		"allowSprint" to "Sprint",
		"sprintJumping" to "Sprint jump",
		"allowParkour" to "Parkour",
		"allowSwimming" to "Swim",
		HIGHEST_FALL to "Highest fall",
		"allowWaterBucketFall" to "Water bucket falls",
		"allowInventory" to "Take from the inventory",
		"itemSaver" to "Save tools from breaking",
		"legitMine" to "Mine without X-ray",
		"avoidance" to "Stay away from mobs",
		"pauseOnInput" to "Pause when you take over",
		"renderPath" to "Show the path",
		"disconnectOnArrival" to "Disconnect on arrival",
	)

	/** The other groups in menu order, with what is in a name that belongs there. */
	private val patterns = linkedMapOf(
		"Moving" to "^allow|^assume|^sprint|^headHit|^overshoot|^maxFall|Avoidance|^consider|^jumpPenalty|^walkOnWater",
		"Breaking and placing" to "[bB]reak|[pP]lace|^blocksTo|^acceptable|[tT]ool|^itemSaver|^rightClickSpeed|ReachDistance|InventoryMoves|FallingBlocks",
		"Mining" to "[mM]ine|[mM]ining|Ores|^exploreForBlocks|SilkTouch|^useSword|^maxCachedWorldScan|^extendCache",
		"Building" to "^build|^layer|^schematic|^okIf|^mapArt|^startAtLayer|^skipFailed|^incorrectSize|(Inc|C)orrectBlock|[bB]reakFromAbove|^distanceTrim",
		"Farming, exploring, following" to "^farm|^replant|^explore|^worldExploring|^follow|^disableCompletion|^axisHeight|^backfill|^rightClickContainer|^enterPortal|^blacklistClosest",
		"Elytra" to "^elytra",
		"Looking and anticheat" to "Look(Ticks)?$|^randomLooking|^antiCheat|TurnPerTick|^turnAccel|^remainWith|^resumeAfter|OnlyIfStationary",
		"Drawing" to "^render|^fadePath|LineWidth|^yLevelBox",
		"Colors" to "^color|Opacity$",
		"Chat and messages" to "^chat(Debug|Control)|^prefix|Prefix$|^useMessageTag|^echo|^censor|^notification|^desktopNot|^logAsToast|^verbose|Waypoints$",
		"Finding a path" to "[pP]ath|[cC]ost|[cC]hunk|Timeout|^cutoff|^cancelOn|^minimumImprovement|^pruneRegions|^simplify|^strictLiquid|^repack|^planning",
	).mapValues { Regex(it.value) }

	/** Which group gets a setting when several fit: a precise one before a broad one. */
	private val precedence = listOf(
		"Elytra", "Colors", "Drawing", "Building", "Mining", "Farming, exploring, following", "Chat and messages",
		"Looking and anticheat", "Breaking and placing", "Moving", "Finding a path",
	)

	private val settings: Settings = BaritoneAPI.getSettings()
	private var unsaved = false

	fun groups(): List<SettingGroup> {
		// The ones for other mods, such as where messages go, cannot be written as text.
		val all = settings.allSettings.filter { !it.isJavaOnly }.sortedBy { it.name.lowercase() }
		val byGroup = all.filter { it.name !in mostUsed }.groupBy { setting ->
			precedence.firstOrNull { patterns.getValue(it).containsMatchIn(setting.name) } ?: "Other"
		}
		val first = mostUsed.keys.mapNotNull { name -> all.find { it.name == name } }
		return (listOf("Most used" to first) + (patterns.keys + "Other").map { it to byGroup[it].orEmpty() })
			.filter { it.second.isNotEmpty() }
			.map { (name, settings) -> SettingGroup(name, settings.map(::describe)) }
	}

	fun takes(message: String): Boolean = BaritoneAPI.getSettings().let { it.prefixControl.value && message.startsWith(it.prefix.value) }

	/** Baritone writes its file on every `#set`. Called once a tick, so that dragging a slider does not write it for every pixel. */
	fun saveIfChanged() {
		if (!unsaved) return
		unsaved = false
		SettingsUtil.save(settings)
	}

	private fun describe(setting: Settings.Setting<*>) = BaritoneSetting(
		option(setting),
		default = SettingsUtil.settingDefaultToString(setting),
		isChanged = { setting.value != setting.defaultValue },
		reset = {
			setting.reset()
			unsaved = true
		},
		color = if (setting.valueClass == Color::class.java) ({ (setting.value as Color).rgb }) else null,
	)

	private fun option(setting: Settings.Setting<*>): Option {
		val key = setting.name
		val name = mostUsed[key] ?: key
		val type = setting.valueClass
		return when {
			type == Boolean::class.javaObjectType -> Option.Switch(key, name, get = { setting.value as Boolean }, set = { change(setting, it) })

			type.isEnum -> {
				val choices = type.enumConstants.map { it as Enum<*> }
				Option.Choice(
					key, name, choices.map { it.name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase) },
					get = { choices.indexOf(setting.value) }, set = { change(setting, choices[it]) },
				)
			}

			key == HIGHEST_FALL && type == Int::class.javaObjectType ->
				Option.Slider(key, name, get = { setting.value as Int }, set = { change(setting, it) }, range = 1..20, step = 1, unit = "blocks")

			else -> Option.Text(
				key, name, get = { SettingsUtil.settingValueToString(setting) }, set = { type(setting, it) },
				isLong = List::class.java.isAssignableFrom(type) || Map::class.java.isAssignableFrom(type),
			)
		}
	}

	private fun change(setting: Settings.Setting<*>, value: Any) {
		@Suppress("UNCHECKED_CAST")
		(setting as Settings.Setting<Any>).value = value
		changed(setting)
	}

	/** Whether Baritone could make something of the text. */
	private fun type(setting: Settings.Setting<*>, typed: String): Boolean {
		// Baritone does not expect the spaces people put after commas.
		val text = if (setting.valueClass == String::class.java) typed.trim() else typed.filterNot(Char::isWhitespace)
		if (text.isEmpty()) {
			// Baritone's file cannot hold an empty value. It would be back at its default after a restart.
			if (SettingsUtil.settingDefaultToString(setting).isNotEmpty()) return false
			setting.reset()
		} else {
			try {
				SettingsUtil.parseAndApply(settings, setting.name.lowercase(), text)
			} catch (_: Exception) {
				return false
			}
		}
		changed(setting)
		return true
	}

	private fun changed(setting: Settings.Setting<*>) {
		// Baritone writes everything to its file that is not the very same object as the default.
		if (setting.value == setting.defaultValue) setting.reset()
		unsaved = true
	}
}
