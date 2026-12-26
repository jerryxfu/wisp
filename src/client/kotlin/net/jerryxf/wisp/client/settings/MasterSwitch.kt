package net.jerryxf.wisp.client.settings

/**
 * The switch above all others. Features ask it whether they may run; their own switch comes on top.
 *
 * Changed from the client thread only, read from the network thread too.
 */
object MasterSwitch {
	enum class Mode(val key: String, val label: String, val description: String) {
		AUTO("auto", "Auto", "Safe features can run everywhere, the others only in singleplayer and on your safelist."),
		SAFE_ONLY("safe", "Safe only", "Only safe features can run, even on your safelist."),
		ALL_ON("on", "All on", "All features can run, even on servers that are not on your safelist. Goes back to Auto when you leave."),
		ALL_OFF("off", "All off", "No features can run."),
	}

	@Volatile
	var mode = Mode.AUTO

	/** For features that are fine on any server. */
	val allowsSafe: Boolean get() = mode != Mode.ALL_OFF

	/** For features that many servers forbid. */
	val allowsRestricted: Boolean
		get() = when (mode) {
			Mode.AUTO -> ServerAccess.trusted
			Mode.ALL_ON -> true
			Mode.SAFE_ONLY, Mode.ALL_OFF -> false
		}

	/** [Mode.ALL_ON] is a choice for one visit, so that it can never be on by surprise on the next server. */
	fun onLeaveWorld() {
		if (mode == Mode.ALL_ON) mode = Mode.AUTO
	}

	/** What to save: never [Mode.ALL_ON], for the same reason. */
	fun write(): String = (if (mode == Mode.ALL_ON) Mode.AUTO else mode).key

	fun read(key: String) {
		mode = Mode.entries.firstOrNull { it.key == key && it != Mode.ALL_ON } ?: Mode.AUTO
	}
}
