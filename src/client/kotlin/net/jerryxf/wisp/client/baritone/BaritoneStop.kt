package net.jerryxf.wisp.client.baritone

import baritone.api.BaritoneAPI
import baritone.api.IBaritone
import baritone.api.process.IBaritoneProcess
import baritone.api.process.PathingCommand
import baritone.api.process.PathingCommandType
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component

/**
 * Keeps one Baritone still while [Baritone.enabled] is off. For Baritone it is one more task, one that
 * goes before all others and does nothing, so that not a single tick of the others runs. They are
 * cancelled too, or they would go on when it is switched on again.
 *
 * It stops as with Baritone's own `#cancel`: a jump or fall that has begun is finished first.
 */
internal class BaritoneStop private constructor(private val baritone: IBaritone) : IBaritoneProcess {
	private val tasks: List<IBaritoneProcess> = with(baritone) {
		listOf(customGoalProcess, getToBlockProcess, mineProcess, builderProcess, farmProcess, followProcess, exploreProcess, elytraProcess)
	}

	/** Since the last tick. What is running at the moment of switching off needs no message. */
	private var wasOff = false

	private fun tick() {
		if (isActive) {
			val hasTask = tasks.any { it.isActive }
			// A path stays until it is safe to stop.
			if (hasTask || baritone.pathingBehavior.hasPath()) baritone.pathingBehavior.cancelEverything()
			if (hasTask && wasOff) {
				Minecraft.getInstance().player?.sendSystemMessage(Component.literal("Baritone is switched off in Wisp's menu."))
			}
		}
		wasOff = isActive
	}

	override fun isActive() = !Baritone.enabled

	override fun onTick(calcFailed: Boolean, isSafeToCancel: Boolean): PathingCommand {
		// As Baritone's own pause does.
		if (isSafeToCancel) baritone.inputOverrideHandler.clearAllKeys()
		return PathingCommand(null, PathingCommandType.REQUEST_PAUSE)
	}

	/** Baritone only accepts that a task stays after everything is cancelled when it is temporary. */
	override fun isTemporary() = true
	override fun onLostControl() {}
	override fun priority() = Double.MAX_VALUE
	override fun displayName0() = "Switched off in Wisp"

	companion object {
		private var all = emptyList<BaritoneStop>()

		/** Once the game has started, because Baritone is made while it starts. */
		fun register() {
			all = BaritoneAPI.getProvider().allBaritones.map(::BaritoneStop)
			for (stop in all) stop.baritone.pathingControlManager.registerProcess(stop)
		}

		fun tick() = all.forEach(BaritoneStop::tick)
	}
}
