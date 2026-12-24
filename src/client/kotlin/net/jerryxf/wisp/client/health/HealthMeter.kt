package net.jerryxf.wisp.client.health

import kotlin.math.max
import kotlin.math.min

/**
 * Works out how a server is doing from when its packets come in. All times are in seconds.
 *
 * Two things tell a server that hangs from a connection that is gone. Everything the game itself
 * sends stops when the server is stuck, but its network threads still answer pings.
 *
 * Packets come in on the network thread and the questions come from the client thread.
 */
class HealthMeter {
	enum class State {
		FINE,

		/** Pings are answered, but nothing else has come for a while. */
		HANGING,

		/** Nothing comes at all. */
		LOST,

		/** Nothing comes, and this server never answered a ping, so there is no telling which of the two it is. */
		SILENT,
	}

	private class Clock(val at: Double, val ticks: Long)

	/** What the server said its clock was, for the last [WINDOW] seconds. */
	private val clocks = ArrayDeque<Clock>()

	private var lastSign = 0.0
	private var lastPong: Double? = null
	private var lastAnswered = 0.0

	/** The last round trip in milliseconds, or null when no ping was answered yet. */
	@get:Synchronized
	var ping: Int? = null
		private set

	@Synchronized
	fun start(now: Double) {
		clocks.clear()
		lastSign = now
		lastPong = null
		ping = null
	}

	/** The server did something. Only for packets that a server sends while it is ticking. */
	@Synchronized
	fun sign(now: Double) {
		lastSign = now
	}

	/** The server's clock, which it sends every 20 ticks. */
	@Synchronized
	fun clock(now: Double, ticks: Long) {
		lastSign = now
		val last = clocks.lastOrNull()
		// Sent an extra time, as after a command, or by a server that made it up.
		if (last?.ticks == ticks) return
		if (last != null && ticks < last.ticks) clocks.clear()
		clocks.addLast(Clock(now, ticks))
		while (clocks.size > 2 && now - clocks[1].at >= WINDOW) clocks.removeFirst()
	}

	/** While the clock is stopped on purpose, it says nothing about the server. */
	@Synchronized
	fun forgetClock() = clocks.clear()

	@Synchronized
	fun pong(now: Double, sent: Double, extraMs: Int = 0) {
		lastPong = now
		lastAnswered = sent
		ping = ((now - sent) * 1000).toInt().coerceAtLeast(0) + extraMs
	}

	/** How long there has been no sign of the server. */
	@Synchronized
	fun silence(now: Double): Double = now - lastSign

	@Synchronized
	fun state(now: Double): State {
		// A slow server sends its clock less often, and when nothing moves nearby that is all it sends.
		val gap = if (clocks.size < 2) 1.0 else clocks[clocks.size - 1].at - clocks[clocks.size - 2].at
		if (now - lastSign < max(PATIENCE, 1.5 * min(gap, 4.0))) return State.FINE
		val pong = lastPong ?: return State.SILENT
		if (now - pong >= PATIENCE) return State.LOST
		// A ping from before the silence may still have been answered on a connection that was about to go.
		return if (lastAnswered > lastSign + 1) State.HANGING else State.FINE
	}

	/** Ticks per second over the last [WINDOW] seconds, or null when the server's clock does not say. [goal] is what it should be. */
	@Synchronized
	fun tps(now: Double, goal: Double): Double? {
		val first = clocks.firstOrNull() ?: return null
		val last = clocks.last()
		if (last === first || now - last.at > 2 * WINDOW) return null
		val ticks = last.ticks - first.ticks
		// Without a new clock there have been less than 20 ticks since the last one, so it can only be slower than this.
		return minOf(ticks / (last.at - first.at), (ticks + 20) / (now - first.at), goal)
	}

	private companion object {
		const val WINDOW = 5.0

		/** Seconds of silence before it means something. */
		const val PATIENCE = 2.0
	}
}
