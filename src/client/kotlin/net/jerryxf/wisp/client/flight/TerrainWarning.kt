package net.jerryxf.wisp.client.flight

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Says when the player is about to crash or fall, and what to do about it. Both answers come from flying on ahead in thought:
 *
 * - Does looking the same way end hard, and would the best way out a moment from now be too late? Not simply when something is in the
 *   way, because near the ground every dive points at it.
 * - Looking up, does that become a fast fall? That is a stall, also far from the ground.
 *
 * There are two ways out. Up is the one with speed. Without it, looking up only makes the fall harder, and nearly level is where the
 * elytra carries best. A soft landing is not a crash: the game only hurts when falling faster than [HARD] or when flying into a wall.
 */
class TerrainWarning(private val terrain: Terrain) {
	/** [range] is where to look, positive down. */
	enum class Kind(val text: String, val range: ClosedFloatingPointRange<Float>) {
		PULL_UP("PULL UP", -52f..-38f),
		STALL("STALL", -25f..-5f),

		/** Too high to get over, even when pulling up right now. */
		TURN_AWAY("TURN AWAY", -52f..-38f),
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

	/** Called every tick of a glide. It can look out for a [crash], a [stall], or both. */
	fun update(flight: Flight, crash: Boolean, stall: Boolean) {
		val now = (if (crash) crash(flight) else null) ?: Kind.STALL.takeIf { stall && isStalling(flight) }
		if (now != null) {
			kind = now
			left = LINGER
		} else if (left > 0 && --left == 0) kind = null
	}

	private fun crash(flight: Flight): Kind? {
		val pitch = flight.pitch.toDouble()
		val going = fly(flight, to = pitch, AHEAD)
		if (going.harm == 0.0) return null
		// Looking up more than this already is as far up as it gets.
		val up = minOf(CLIMB, pitch)
		// Longer, because a climb takes time. It has to come past what is in the way: hanging in the air before it is not over it.
		val climbing = fly(flight, to = up, AHEAD_CLIMBING)
		// Looking down it is a dive. Low over lava, level can still be the better way out of that, but nobody would call it a stall.
		val isStall = pitch <= 0 && climbing.harm > fly(flight, to = LEVEL, AHEAD_CLIMBING).harm
		if (fly(flight, to = if (isStall) LEVEL else up, AHEAD, after = REACTION).harm == 0.0) return null
		val stopped = climbing.surface == Surface.SIDE || going.surface == Surface.SIDE && climbing.distance < going.distance + 1
		return if (isStall) Kind.STALL else if (stopped) Kind.TURN_AWAY else Kind.PULL_UP
	}

	private fun isStalling(flight: Flight): Boolean = flight.pitch < LEVEL && fly(flight, to = flight.pitch.toDouble(), SOON).fall > HARD

	/** How it ends: on what, if on anything, how far away that is, how hard, and how fast it still falls when nothing was in the way. */
	private class End(val surface: Surface?, val distance: Double, val harm: Double, val fall: Double)

	/**
	 * Flies ahead with the game's own formula, for some [ticks] or until something is in the way. The look goes [to] an angle, [after]
	 * some ticks.
	 */
	private fun fly(flight: Flight, to: Double, ticks: Int, after: Int = 0): End {
		var x = flight.x
		var y = flight.y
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
			if (tick >= after) pitch += (to - pitch).coerceIn(-TURN, TURN)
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
			if (hit != null) return End(hit, hypot(x - flight.x, z - flight.z), harm(hit, hypot(moveX, moveZ), -moveY), fall = 0.0)
			fromX = x
			fromY = y
			fromZ = z
		}
		return End(null, hypot(x - flight.x, z - flight.z), harm = 0.0, fall = -moveY)
	}

	/** How hard it is, or 0. After water, or a soft landing, it is over too, but nothing went wrong. */
	private fun harm(surface: Surface, forward: Double, fall: Double): Double = when (surface) {
		Surface.TOP -> if (fall > HARD) fall else 0.0
		Surface.SIDE -> if (forward > HARD) forward else 0.0
		Surface.BOTTOM, Surface.WATER -> 0.0
		// However soft, but falling slower still gives more time.
		Surface.LAVA -> 1 + abs(fall)
	}

	companion object {
		/** How far it looks ahead, in ticks: 4 seconds. */
		private const val AHEAD = 80
		private const val AHEAD_CLIMBING = 120

		/** For a stall. Further ahead it would warn in every good climb. */
		private const val SOON = 20

		/** What a player needs to see the warning and act, in ticks. With more, normal dives near the ground would set it off. */
		private const val REACTION = 22

		/** Degrees per tick, and how far up. Steeper gives no more height in a few seconds. */
		private const val TURN = 7.0
		private const val CLIMB = -45.0

		/** Where a fall without speed ends softest, whatever the height. */
		private const val LEVEL = -15.0

		/** Blocks per tick. Slower than this the game does not count it as a fall, and hardly as a bump. */
		private const val HARD = 0.5

		private const val LINGER = 10
	}
}
