package net.jerryxf.wisp.client.flight

/**
 * Says when the player looks up without the speed for it, and starts to fall instead of climb.
 *
 * It does not compare where they look with where they go, as a real plane would: pulling up fast always puts those far apart. In this
 * game the lift only depends on the angle, so what counts is that the speed is gone and the climb is over, or nearly.
 */
class StallWarning {
	var isStalling = false
		private set

	private var ticks = 0
	private var left = 0
	private var lastRise = 0.0

	fun reset() {
		isStalling = false
		ticks = 0
		left = 0
		lastRise = 0.0
	}

	/**
	 * Called every tick of a glide.
	 *
	 * @param pitch positive looks down, as the game counts
	 * @param forward and [rise] are in blocks per second
	 * @param height above the ground, or null when there is none
	 */
	fun update(pitch: Float, forward: Double, rise: Double, height: Int?) {
		ticks++
		val soon = rise + (rise - lastRise) * SOON
		lastRise = rise
		// Taking off starts without speed, and landing softly is done by looking up.
		val counts = ticks > TAKE_OFF && (height == null || height > LANDING)
		if (counts && pitch < -LOOKING_UP && forward < SLOW && soon < 0) {
			isStalling = true
			left = LINGER
		} else if (left > 0 && --left == 0) isStalling = false
	}

	private companion object {
		/** Degrees. A climb that ends well is nearly level by then. */
		const val LOOKING_UP = 15f

		/** Blocks per second. */
		const val SLOW = 12.0

		/** In ticks. */
		const val SOON = 8
		const val TAKE_OFF = 30
		const val LINGER = 10

		/** In blocks. */
		const val LANDING = 6
	}
}
