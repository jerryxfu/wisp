package net.jerryxf.wisp.client.baritone

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.loader.api.FabricLoader
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.settings.Option

/**
 * One of Baritone's settings. The [option]'s key is Baritone's own name for it. Its name is the same,
 * or a plainer one for the most used settings.
 */
class BaritoneSetting(
	val option: Option,
	/** What [reset] goes back to, as text. */
	val default: String,
	val isChanged: () -> Boolean,
	val reset: () -> Unit,
	/** For a setting that is a color. */
	val color: (() -> Int)? = null,
)

class SettingGroup(val name: String, val settings: List<BaritoneSetting>) {
	val changed: Int get() = settings.count { it.isChanged() }
}

/**
 * Baritone as the rest of Wisp sees it. Baritone is a mod of its own that may not be there, so this
 * must not mention its classes. They are only touched by [BaritoneSettings] and [BaritoneStop],
 * which are loaded when Baritone is.
 */
object Baritone {
	private val isInstalled = FabricLoader.getInstance().isModLoaded("baritone")

	/**
	 * Whether it may do anything. A switch of its own: the master switch and the server list are for
	 * Wisp's features and do not count for it.
	 */
	var enabled = true

	/** All its settings, or nothing without Baritone. */
	val groups: List<SettingGroup> by lazy {
		if (!isInstalled) return@lazy emptyList()
		try {
			BaritoneSettings.groups()
		} catch (e: LinkageError) {
			Wisp.logger.error("This version of Baritone does not fit, its settings are not in the menu", e)
			emptyList()
		}
	}

	fun register() {
		if (!isInstalled) return
		ClientLifecycleEvents.CLIENT_STARTED.register {
			try {
				BaritoneStop.register()
				ClientTickEvents.START_CLIENT_TICK.register { BaritoneStop.tick() }
			} catch (e: LinkageError) {
				Wisp.logger.error("This version of Baritone does not fit, it cannot be switched off", e)
			}
		}
	}

	/** Whether this chat message is a command for Baritone, which it keeps from being sent. */
	fun takes(message: String): Boolean = isInstalled && try {
		BaritoneSettings.takes(message)
	} catch (_: LinkageError) {
		false
	}

	fun saveIfChanged() {
		if (groups.isNotEmpty()) BaritoneSettings.saveIfChanged()
	}
}
