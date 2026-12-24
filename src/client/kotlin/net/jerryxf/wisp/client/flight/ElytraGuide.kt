package net.jerryxf.wisp.client.flight

import kotlin.math.max

/**
 * Works out where to look to keep gliding without fireworks, to gain height or to go fast.
 *
 * Gliding turns height into speed and back, and with the right angles a round gives back more height
 * than it took. The known version is 40 degrees down, then 40 up. The angles here follow the speed
 * instead, which climbs about three times as fast, and they start from whatever the player is doing
 * right now, so nothing has to be flown exactly.
 *
 * The numbers were found by trying many against the game's own formula
 * (`LivingEntity.updateFallFlyingMovement`, 26.3), flown by simulated pilots who react late and aim
 * badly. The best any pilot could do is about 1.5 blocks per second up, [HEIGHT] gives 1.0 to 1.4.
 *
 * Angles are as the game counts them: positive looks down. Speeds are in blocks per second.
 */
class ElytraGuide {
	enum class Instruction { DESCEND, CLIMB, HOLD }

	/** Whether it is going for speed. Not while there is too little room for it: then it gains height first. */
	val isFast: Boolean get() = style === SPEED

	/** Why there is nothing better to do than [Instruction.HOLD]. */
	enum class Alert(val text: String) {
		/** At this height, a bit more speed is enough to climb. */
		TOO_SLOW("TOO SLOW"),

		/** Not even the speed of a firework would be enough. */
		TOO_LOW("TOO LOW"),
	}

	private enum class Phase {
		/** Look down to build up speed. */
		DIVE,

		/** Nearly level for a moment, so that the fall turns into forward speed before pulling up. */
		LEVEL,

		/** Look up, less and less as the speed goes. */
		CLIMB,

		/** Not enough room for a dive, nor enough speed to climb. Looking level glides farthest. */
		GLIDE,
	}

	/** The numbers of one way to go down and up again. */
	private class Style(
		/** A dive looks this far down, and further with speed. */
		val diveBase: Double, val divePerSpeed: Double,
		/** The speed to pull up at. The first takes less room, the second is what it is all about. */
		val pullUpEarly: Double, val pullUp: Double,
		/** Before pulling up, look here until the fall is slower than this. */
		val level: ClosedFloatingPointRange<Float>, val levelUntil: Double,
		/** A climb looks this far up, further with speed, but not further than [steepest]. */
		val climbBase: Double, val climbPerSpeed: Double, val steepest: Double,
		/** So slow that a climb is over. */
		val topSpeed: Double,
		/** What a dive takes until the climb after it, when starting slow. */
		private val room: Double,
	) {
		fun dive(speed: Double) = around((diveBase + divePerSpeed * speed).coerceAtMost(70.0), 5.0, 5.0)

		/** Too steep costs less than not steep enough. */
		fun climb(speed: Double) = around(-(climbPerSpeed * speed + climbBase).coerceIn(0.0, steepest), 8.0, 6.0)

		/** Someone who is fast already is through with a dive sooner. */
		fun room(speed: Double) = room - 0.9 * speed

		private fun around(angle: Double, above: Double, below: Double) = (angle - above).toFloat()..(angle + below).toFloat()
	}

	private var style = HEIGHT
	private var phase = Phase.CLIMB
	private var ticksInPhase = 0

	/** Where this dive ends. Set when it starts, because the room shrinks by diving. */
	private var pullUpSpeed = 0.0
	private var speedAtStart = 0.0
	private var lastRise = 0.0
	private var roomAtStart = 0.0

	/** The range of angles to look at. */
	var from = 0f
		private set
	var to = 0f
		private set

	/** How close the next turn is, from 0 to 1. Null when there is none coming. */
	var turn: Float? = null
		private set

	/** The range after the next turn, or null when there is none coming. */
	var next: ClosedFloatingPointRange<Float>? = null
		private set

	/** Null while there is something better to do than to hold. */
	var alert: Alert? = null
		private set

	val instruction: Instruction
		get() = when (phase) {
			Phase.DIVE -> Instruction.DESCEND
			Phase.LEVEL, Phase.CLIMB -> Instruction.CLIMB
			Phase.GLIDE -> Instruction.HOLD
		}

	/** Called when a glide starts. */
	fun start() {
		style = HEIGHT
		enter(Phase.CLIMB)
	}

	/**
	 * Called every tick of a glide.
	 *
	 * @param rise how fast the player goes up, negative when falling
	 * @param room blocks between the player and the highest ground they can reach soon
	 * @param fast go for speed instead of height, where there is room for it
	 */
	fun update(speed: Double, rise: Double, room: Double, fast: Boolean) {
		ticksInPhase++
		if (!fast && isFast) {
			style = HEIGHT
			pullUpSpeed = pullUpSpeed.coerceAtMost(HEIGHT.pullUp)
		}

		// Already going up fast, for whatever reason, a firework for example. Then climbing is what to go on with.
		val rising = rise > 4 && speed > 18
		// A fast climb ends while still going up, so in a dive only going up faster and faster counts.
		val pushed = rising && rise > lastRise + 0.4
		lastRise = rise
		when (phase) {
			Phase.DIVE -> when {
				pushed -> enter(Phase.CLIMB)
				room < LOWEST && speed > 15 -> enter(Phase.CLIMB)
				speed >= pullUpSpeed -> enter(Phase.LEVEL)
				room < LOWEST -> enter(Phase.GLIDE)
			}

			Phase.LEVEL -> if (rise >= style.levelUntil || room < LOWEST || ticksInPhase > 40) enter(Phase.CLIMB)

			Phase.CLIMB -> {
				// The second case is for a player who did not follow and lost the climb early.
				val over = speed <= HEIGHT.topSpeed || rise <= 0 && speed < 30 && ticksInPhase > 20
				// Coming from the other style it takes some more, not to go back and forth between them.
				val roomForSpeed = SPEED.room(speed) + if (isFast) 0 else 10
				when {
					fast && (over || speed <= SPEED.topSpeed) && room >= roomForSpeed -> startDive(SPEED, speed, room)
					over && room >= HEIGHT.room(speed) -> startDive(HEIGHT, speed, room)
					over -> enter(Phase.GLIDE)
					// Too low for the next fast dive: climb on, all the way.
					isFast && speed <= SPEED.topSpeed -> {
						style = HEIGHT
						enter(Phase.CLIMB)
					}
				}
			}

			Phase.GLIDE -> when {
				rising -> {
					style = if (fast) SPEED else HEIGHT
					enter(Phase.CLIMB)
				}
				fast && room >= SPEED.room(speed) + 5 -> startDive(SPEED, speed, room)
				room >= HEIGHT.room(speed) + 5 -> startDive(HEIGHT, speed, room)
				speed >= speedToClimb(room) -> {
					style = HEIGHT
					enter(Phase.CLIMB)
				}
			}
		}

		if (ticksInPhase == 0) {
			speedAtStart = speed
			roomAtStart = room
		}

		val range = when (phase) {
			Phase.DIVE -> style.dive(speed)
			Phase.LEVEL -> style.level
			Phase.CLIMB -> style.climb(speed)
			Phase.GLIDE -> FLAT
		}
		from = range.start
		to = range.endInclusive

		next = when (phase) {
			Phase.DIVE -> style.level
			Phase.LEVEL -> style.climb(speed)
			Phase.CLIMB -> when {
				isFast && room < SPEED.room(SPEED.topSpeed) -> HEIGHT.climb(SPEED.topSpeed)
				room >= style.room(style.topSpeed) -> style.dive(style.topSpeed)
				else -> FLAT
			}
			Phase.GLIDE -> null
		}
		alert = when {
			phase != Phase.GLIDE -> null
			speedToClimb(room) <= FIREWORK_SPEED -> Alert.TOO_SLOW
			else -> Alert.TOO_LOW
		}
		turn = when (phase) {
			// Whichever comes first, the speed or the ground.
			Phase.DIVE -> max(progress(speedAtStart, pullUpSpeed, speed), progress(roomAtStart, LOWEST, room))
			Phase.LEVEL -> 0f
			Phase.CLIMB -> progress(speedAtStart, style.topSpeed, speed)
			Phase.GLIDE -> null
		}
	}

	private fun progress(start: Double, end: Double, now: Double): Float =
		if (start == end) 1f else ((now - start) / (end - start)).coerceIn(0.0, 1.0).toFloat()

	private fun enter(next: Phase) {
		phase = next
		ticksInPhase = 0
	}

	/** Pulling up earlier takes less room, but gives back less height. */
	private fun startDive(next: Style, speed: Double, room: Double) {
		style = next
		val spare = (room - next.room(speed)) / 25
		pullUpSpeed = next.pullUpEarly + (next.pullUp - next.pullUpEarly) * spare.coerceIn(0.0, 1.0)
		enter(Phase.DIVE)
	}

	/**
	 * The speed from which climbing at once ends high enough for a dive. Above 25 every block per
	 * second gives about 3.3 blocks of height.
	 */
	private fun speedToClimb(room: Double) = max(28.0, 25 + (HEIGHT.room(HEIGHT.topSpeed) + 3 - room) / 3.3)

	companion object {
		/** The angles that glide farthest without any turns. All of these are within 1% of the best. */
		val FLAT = 0f..5f

		/** Gains the most height. Known as the 40/40 method, but the angles follow the speed. */
		private val HEIGHT = Style(
			diveBase = 27.0, divePerSpeed = 0.45, pullUpEarly = 36.0, pullUp = 43.0,
			level = 2f..12f, levelUntil = -9.0,
			climbBase = -9.0, climbPerSpeed = 1.35, steepest = 69.0, topSpeed = 9.0, room = 62.0,
		)

		/** Goes the farthest per second without losing height: longer dives, and never slow. */
		private val SPEED = Style(
			diveBase = 30.0, divePerSpeed = 0.26, pullUpEarly = 46.0, pullUp = 50.0,
			level = 8f..18f, levelUntil = -7.0,
			climbBase = -12.0, climbPerSpeed = 1.16, steepest = 50.0, topSpeed = 28.0, room = 100.0,
		)

		/** What a firework gives when looking level. */
		private const val FIREWORK_SPEED = 34.0

		/** Pull up now, whatever the speed. */
		private const val LOWEST = 14.0
	}
}
