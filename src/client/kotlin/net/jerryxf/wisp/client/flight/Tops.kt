package net.jerryxf.wisp.client.flight

/** The top of the latest climb, and whether it was higher than the one before. */
class Tops {
	enum class Trend { NONE, HIGHER, LOWER }

	var height = 0.0
		private set
	var trend = Trend.NONE
		private set

	private var previous = 0.0
	private var bottom = 0.0

	/** The highest point of the climb going on, or null while falling. */
	private var peak: Double? = null

	/** The height a flight starts from is the first one to beat. */
	fun start(y: Double) {
		height = y
		previous = y
		bottom = y
		trend = Trend.NONE
		peak = null
	}

	fun update(y: Double, rise: Double) {
		if (rise > 0) {
			peak = y
			// Past the last top this is the new one, so there is no need to wait for the end.
			if (y > previous) {
				height = y
				trend = Trend.HIGHER
			}
			return
		}

		val top = peak
		if (top != null && (top > previous || top - bottom >= SMALLEST_CLIMB)) {
			trend = if (top > previous) Trend.HIGHER else Trend.LOWER
			height = top
			previous = top
		}
		peak = null
		bottom = y
	}

	private companion object {
		/** Less than this is not a climb but a wobble. */
		const val SMALLEST_CLIMB = 4.0
	}
}
