package net.jerryxf.wisp.client.flight

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Says when the player is about to crash. Not simply when something is in the way, because near the ground every dive points at it.
 * It flies on ahead in thought: when looking the same way goes wrong, and so does pulling up a moment from now, then it is time.
 *
 * A soft landing is not a crash. The game only hurts when falling faster than [HARD] or when flying into a wall.
 */
class TerrainWarning(private val terrain: Terrain) {
	enum class Kind(val text: String) {
		PULL_UP("PULL UP"),

		/** Too high to get over, even when pulling up right now. */
		TURN_AWAY("TURN AWAY"),
	}

	enum class Surface { TOP, SIDE, BOTTOM, WATER, LAVA }

	/** What the world is made of, asked for one straight line at a time. Null when nothing is in the way. */
	fun interface Terrain {
		fun hit(x: Double, y: Double, z: Double, toX: Double, toY: Double, toZ: Double): Surface?
	}

	/** Where the player is and how they move, per tick, with the way they look in degrees. */
	class Flight(
		val x: Double, val y: Double, val z: Double,
		val speedX: Double, val speedY: Double, val speedZ: Double,
		val pitch: Float, val yaw: Float, val gravity: Double = 0.08,
	)

	var kind: Kind? = null
		private set

	/** Ticks it stays after it is over. Without that it would flicker at the edge. */
	private var left = 0

	fun reset() {
		kind = null
		left = 0
	}

	/** Called every tick of a glide. */
	fun update(flight: Flight) {
		val now = check(flight)
		if (now != null) {
			kind = now
			left = LINGER
		} else if (left > 0 && --left == 0) kind = null
	}

	private fun check(flight: Flight): Kind? {
		val going = fly(flight, pullUpAfter = Int.MAX_VALUE, spare = 0.0, AHEAD)
		if (!going.hurts || !fly(flight, pullUpAfter = REACTION, spare = SPARE, AHEAD).hurts) return null
		// Longer, because a climb takes time. It has to come past what is in the way: hanging in the air before it is not over it.
		val climbing = fly(flight, pullUpAfter = 0, spare = 0.0, AHEAD_CLIMBING)
		val stopped = climbing.surface == Surface.SIDE || going.surface == Surface.SIDE && climbing.distance < going.distance + 1
		return if (stopped) Kind.TURN_AWAY else Kind.PULL_UP
	}

	/** How it ends: on what, if on anything, how far away that is, and whether it hurts. */
	private class End(val surface: Surface?, val distance: Double, val hurts: Boolean)

	/** Flies ahead with the game's own formula, for some [ticks] or until something is in the way. [spare] is how far to stay above the ground. */
	private fun fly(flight: Flight, pullUpAfter: Int, spare: Double, ticks: Int): End {
		var x = flight.x
		var y = flight.y - spare
		var z = flight.z
		var moveX = flight.speedX
		var moveY = flight.speedY
		var moveZ = flight.speedZ
		var pitch = flight.pitch.toDouble()
		val yaw = Math.toRadians(flight.yaw.toDouble())
		val lookX = -sin(yaw)
		val lookZ = cos(yaw)
		var fromX = x
		var fromY = y
		var fromZ = z
		for (tick in 0 until ticks) {
			if (tick >= pullUpAfter) pitch = (pitch - TURN).coerceAtLeast(minOf(CLIMB, flight.pitch.toDouble()))
			val lean = Math.toRadians(pitch)
			val level = cos(lean)
			val lift = level * level
			val forward = hypot(moveX, moveZ)
			moveY += flight.gravity * (-1 + lift * 0.75)
			if (moveY < 0 && level > 0) {
				val given = moveY * -0.1 * lift
				moveX += lookX * given
				moveY += given
				moveZ += lookZ * given
			}
			if (lean < 0 && level > 0) {
				val given = forward * -sin(lean) * 0.04
				moveX -= lookX * given
				moveY += given * 3.2
				moveZ -= lookZ * given
			}
			if (level > 0) {
				moveX += (lookX * forward - moveX) * 0.1
				moveZ += (lookZ * forward - moveZ) * 0.1
			}
			moveX *= 0.99
			moveY *= 0.98
			moveZ *= 0.99
			x += moveX
			y += moveY
			z += moveZ
			// Not every tick: a few blocks in one go are as good.
			if (tick % 2 == 0 && tick != ticks - 1) continue
			val hit = terrain.hit(fromX, fromY, fromZ, x, y, z)
			if (hit != null) return End(hit, hypot(x - flight.x, z - flight.z), hurts(hit, moveX, moveY, moveZ))
			fromX = x
			fromY = y
			fromZ = z
		}
		return End(null, hypot(x - flight.x, z - flight.z), hurts = false)
	}

	/** After water, or a soft landing, it is over too, but nothing went wrong. */
	private fun hurts(surface: Surface, moveX: Double, moveY: Double, moveZ: Double): Boolean = when (surface) {
		Surface.TOP -> moveY < -HARD
		Surface.SIDE -> sqrt(moveX * moveX + moveZ * moveZ) > HARD
		Surface.BOTTOM, Surface.WATER -> false
		Surface.LAVA -> true
	}

	companion object {
		/** Where to look while it warns, positive down. */
		val CLIMB_RANGE = -52f..-38f

		/** How far it looks ahead, in ticks: 4 seconds. */
		private const val AHEAD = 80
		private const val AHEAD_CLIMBING = 120

		/** What a player needs to see the warning and act, in ticks. With more, normal dives near the ground would set it off. */
		private const val REACTION = 20

		/** Degrees per tick, and how far up. Steeper gives no more height in a few seconds. */
		private const val TURN = 7.0
		private const val CLIMB = -45.0

		/** In blocks. */
		private const val SPARE = 1.5

		/** Blocks per tick. Slower than this the game does not count it as a fall, and hardly as a bump. */
		private const val HARD = 0.5

		private const val LINGER = 10
	}
}
