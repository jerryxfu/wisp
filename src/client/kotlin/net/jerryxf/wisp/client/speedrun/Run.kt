package net.jerryxf.wisp.client.speedrun

import com.google.gson.JsonObject
import java.util.EnumMap
import java.util.Locale
import kotlin.math.abs

/** What a run passes, in the usual order. Any order counts. [advancement] is the game's own sign that a player did it, if there is one. */
enum class Split(val label: String, val advancement: String?) {
	NETHER("Nether", "story/enter_the_nether"),
	BASTION("Bastion", "nether/find_bastion"),
	FORTRESS("Fortress", "nether/find_fortress"),
	STRONGHOLD("Stronghold", "story/follow_ender_eye"),
	END("End", "story/enter_the_end"),
	DRAGON("Dragon", "end/kill_dragon"),
	FINISH("Finish", null);

	val key = name.lowercase()

	/** What its title is called in the message that everybody gets. */
	val titleKey: String? = advancement?.let { "advancements.${it.replace('/', '.')}.title" }

	companion object {
		fun ofAdvancement(path: String) = entries.firstOrNull { it.advancement == path }
	}
}

/** The time in the game, in ticks, and the real one. */
class RunTime(val ticks: Long, val realMs: Long) {
	fun write() = JsonObject().apply {
		addProperty("ticks", ticks)
		addProperty("real_ms", realMs)
	}

	companion object {
		fun read(json: JsonObject) = RunTime(json.get("ticks").asLong, json.get("real_ms").asLong)
	}
}

/** One run, with when it passed what. */
class Run {
	enum class State { RUNNING, STOPPED, FINISHED }

	var state = State.RUNNING
	var ticks = 0L
	var realMs = 0L
	val splits = EnumMap<Split, RunTime>(Split::class.java)

	fun write() = JsonObject().apply {
		addProperty("state", state.name.lowercase())
		addProperty("ticks", ticks)
		addProperty("real_ms", realMs)
		add("splits", JsonObject().also { json -> for ((split, time) in splits) json.add(split.key, time.write()) })
	}

	companion object {
		fun read(json: JsonObject) = Run().apply {
			state = State.valueOf(json.get("state").asString.uppercase())
			ticks = json.get("ticks").asLong
			realMs = json.get("real_ms").asLong
			val times = json.getAsJsonObject("splits")
			for (split in Split.entries) times.getAsJsonObject(split.key)?.let { splits[split] = RunTime.read(it) }
		}
	}
}

/** `1:02:03.4`, or without the last part. */
fun timeText(ms: Long, tenths: Boolean = true): String {
	val seconds = ms / 1000
	val hours = seconds / 3600
	val text = if (hours > 0) String.format(Locale.ROOT, "%d:%02d:%02d", hours, seconds / 60 % 60, seconds % 60)
	else String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
	return if (tenths) "$text.${ms % 1000 / 100}" else text
}

/** `+0:12` or `-1:05`. Under a minute with tenths, where they matter. */
fun differenceText(ms: Long): String = (if (ms < 0) "-" else "+") + timeText(abs(ms), tenths = abs(ms) < 60_000)

internal const val TICK_MS = 50
