package net.jerryxf.wisp.client.render

import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.Minecraft
import java.util.EnumSet
import kotlin.math.sqrt

/** One category. The key is its name in the settings file and in the command. */
interface EspTarget {
	val key: String
	val label: String
	val color: Int
}

/**
 * What [EntityEsp] and [StorageEsp] have in common: the settings, and how strong and how large everything is at a distance.
 * Only draws where [MasterSwitch] allows it. [targets] is what has a box.
 */
abstract class Esp<T>(val targets: EnumSet<T>) : FrameListener where T : Enum<T>, T : EspTarget {
	var enabled = false
	var throughWalls = true
	var range = 128
	var tracerRange = 64

	/** What gets a line from the crosshair, with or without a box. */
	val tracerTargets: EnumSet<T> = none()

	/** For all of them at once. Switched on, what has a box gets one. */
	var tracers: Boolean
		get() = tracerTargets.isNotEmpty()
		set(on) {
			if (!on) tracerTargets.clear() else if (tracerTargets.isEmpty()) tracerTargets.addAll(targets)
		}

	/** What has its name and distance above it, with or without a box. */
	val labelTargets: EnumSet<T> = none()

	/** For all of them at once, like [tracers]. */
	var labels: Boolean
		get() = labelTargets.isNotEmpty()
		set(on) {
			if (!on) labelTargets.clear() else if (labelTargets.isEmpty()) labelTargets.addAll(targets)
		}

	/** How many were highlighted in the most recent frame. */
	@Volatile
	var lastDrawn = 0
		private set

	final override fun onFrame(frame: FrameContext) {
		lastDrawn = 0
		if (enabled && MasterSwitch.allowsRestricted) lastDrawn = draw(frame)
	}

	/** Returns how many it drew. */
	protected abstract fun draw(frame: FrameContext): Int

	/**
	 * How strong a box is, with its name, from 0 to 1. Up close it would be in the way, so it grows over the first blocks.
	 * From half the range on it gets weaker, but it stays visible until the range ends.
	 */
	fun strength(distance: Double): Double {
		val near = NEAR_LEAST + (1 - NEAR_LEAST) * (distance / NEAR).coerceIn(0.0, 1.0)
		val half = range / 2.0
		return near * (1 - (1 - LEAST) * ((distance - half) / half).coerceIn(0.0, 1.0))
	}

	/**
	 * The same for a tracer. It is not in the way up close. Further away it soon gets weaker and then more slowly, because twice as far there
	 * are about four times as many, and all their lines come together at the crosshair.
	 */
	fun tracerStrength(distance: Double): Double {
		if (distance <= TRACER_NEAR) return 1.0
		val left = 1 - ((distance - TRACER_NEAR) / (tracerRange - TRACER_NEAR)).coerceIn(0.0, 1.0)
		return TRACER_LEAST + (1 - TRACER_LEAST) * left * left
	}

	/** How far a box has opened into only its corners, from 0 to 1, to see better what is inside. */
	fun openness(distance: Double): Double = ((CLOSED - distance) / (CLOSED - OPEN)).coerceIn(0.0, 1.0)

	/**
	 * Further away there are more and more of them, so they get smaller on the screen, down to half. Less in a low window, where the lines
	 * of the letters would get thinner than a pixel, and nobody could read them.
	 */
	protected fun labelScale(distance: Double): Float {
		val least = (READABLE_HEIGHT / Minecraft.getInstance().window.height).coerceIn(0.5, 1.0)
		return Draw.labelScale(distance) * sqrt(SHRINKING / distance.coerceAtLeast(SHRINKING)).coerceAtLeast(least).toFloat()
	}

	/** An empty set for the same categories. */
	private fun none(): EnumSet<T> = targets.clone().apply { clear() }

	companion object {
		const val MAX_RANGE = 512

		private const val LEAST = 0.2
		private const val NEAR = 10.0
		private const val NEAR_LEAST = 0.5
		private const val TRACER_NEAR = 20.0
		private const val TRACER_LEAST = 0.2

		/** From here on labels get smaller. Before that they do as everything does. */
		private const val SHRINKING = 14.0

		/** In a window this high, in pixels, labels are as small as they can be read without getting smaller. */
		private const val READABLE_HEIGHT = 780.0

		/** From where to where a box opens. */
		private const val CLOSED = 24.0
		private const val OPEN = 16.0
	}
}
