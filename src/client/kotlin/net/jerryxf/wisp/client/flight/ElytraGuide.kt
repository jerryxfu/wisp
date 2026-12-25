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
 * There are five [PACES], from the most height to the most speed. Each gives up more height than the one before it, and
 * gets more speed for that: the longer a dive goes on, the less the slow climb after it counts.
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
	val isFast: Boolean get() = style !== HEIGHT

	/** Why there is nothing better to do than [Instruction.HOLD]. */
	enum class Alert(val text: String) {
		/** At this height, a bit more speed is enough to climb. */
		TOO_SLOW("TOO SLOW"),

		/** Not even the speed of a firework would be enough. */
		TOO_LOW("TOO LOW"),
	}

	/** What a firework would do now. It pulls towards [FIREWORK_SPEED] where the player looks, so in anything faster it is a brake. */
	enum class Boost {
		/** It would slow down, or push down. */
		DONT,

		/** It would give height. */
		CAN,

		/** Height is what is missing. */
		USE,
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
		/** Before pulling up, look here until the fall is slower than this. */
		val level: ClosedFloatingPointRange<Float>, val levelUntil: Double,
		/** A climb looks this far up, further with speed, but not further than [steepest]. */
		val climbBase: Double, val climbPerSpeed: Double, val steepest: Double,
		/** So slow that a climb is over. */
		val topSpeed: Double,
		/** What a dive takes until the climb after it, when starting slow. For a long dive, what makes it worth starting. */
		private val room: Double,
		/** The speed to pull up at. The first takes less room, the second is what it is all about. */
		val pullUpEarly: Double = 0.0, val pullUp: Double = 0.0,
		/**
		 * How long a dive lasts, instead of a speed to pull up at. A long dive gets close to its top speed and stays there, so
		 * the speed would not say when to pull up. Null when it goes by speed.
		 */
		val seconds: Double? = null,
	) {
		/** One angle to hold for as long as there is room. */
		val isSteady: Boolean get() = seconds == Double.POSITIVE_INFINITY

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

	var boost = Boost.CAN
		private set

	val instruction: Instruction
		get() = when (phase) {
			Phase.DIVE -> if (style.isSteady) Instruction.HOLD else Instruction.DESCEND
			Phase.LEVEL, Phase.CLIMB -> Instruction.CLIMB
			Phase.GLIDE -> Instruction.HOLD
		}

	/** The player has to pull up now, for the ground or a mountain. So a dive is over, or it would say to go on with it right after. */
	fun pullUp() {
		if (phase == Phase.DIVE || phase == Phase.LEVEL) enter(Phase.CLIMB)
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
	 * @param pace which of the [PACES] to go for, where there is room for it
	 */
	fun update(speed: Double, rise: Double, room: Double, pace: Int) {
		ticksInPhase++
		val wanted = STYLES[pace]
		val fast = wanted !== HEIGHT
		if (style !== wanted) when {
			!fast -> {
				style = HEIGHT
				pullUpSpeed = HEIGHT.pullUp
			}
			// Right away, so that the player sees what the change does. From gaining height only when there is room.
			isFast || phase == Phase.DIVE && room >= wanted.room(speed) + 10 -> style = wanted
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
				isFast && room < lowest(rise) && speed > 15 -> enter(Phase.CLIMB)
				isDiveOver(speed) -> enter(Phase.LEVEL)
				room < LOWEST -> enter(Phase.GLIDE)
			}

			Phase.LEVEL -> if (rise >= style.levelUntil || room < LOWEST || ticksInPhase > 40) enter(Phase.CLIMB)

			Phase.CLIMB -> {
				// The second case is for a player who did not follow and lost the climb early.
				val over = speed <= HEIGHT.topSpeed || rise <= 0 && speed < 30 && ticksInPhase > 20
				// Coming from gaining height it takes some more, not to go back and forth between them.
				val roomForSpeed = wanted.room(speed) + if (isFast) 0 else 10
				when {
					fast && (over || speed <= wanted.topSpeed) && room >= roomForSpeed -> startDive(wanted, speed, room)
					over && room >= HEIGHT.room(speed) -> startDive(HEIGHT, speed, room)
					over -> enter(Phase.GLIDE)
					// Too low for the next fast dive: climb on, all the way.
					isFast && speed <= style.topSpeed -> {
						style = HEIGHT
						enter(Phase.CLIMB)
					}
				}
			}

			Phase.GLIDE -> when {
				rising -> {
					style = wanted
					enter(Phase.CLIMB)
				}
				fast && room >= wanted.room(speed) + 5 -> startDive(wanted, speed, room)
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
				isFast && room < style.room(style.topSpeed) -> HEIGHT.climb(style.topSpeed)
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
		// Slightly past it to change back, or it would flicker.
		val quick = speed >= if (boost == Boost.DONT) FIREWORK_SPEED else FIREWORK_SPEED + 2
		boost = when {
			alert != null -> Boost.USE
			phase == Phase.DIVE || phase == Phase.LEVEL || quick -> Boost.DONT
			fast && !isFast -> Boost.USE
			else -> Boost.CAN
		}
		turn = when (phase) {
			// Whichever comes first, the end of the dive or the ground. Holding one angle, only the ground counts.
			Phase.DIVE -> when (val seconds = style.seconds) {
				null -> max(progress(speedAtStart, pullUpSpeed, speed), progress(roomAtStart, LOWEST, room))
				Double.POSITIVE_INFINITY -> if (room < NEAR_GROUND) progress(NEAR_GROUND, lowest(rise), room) else null
				else -> max(progress(0.0, seconds * TICKS_PER_SECOND, ticksInPhase.toDouble()), progress(roomAtStart, lowest(rise), room))
			}
			Phase.LEVEL -> 0f
			Phase.CLIMB -> progress(speedAtStart, style.topSpeed, speed)
			Phase.GLIDE -> null
		}
	}

	private fun isDiveOver(speed: Double): Boolean {
		val seconds = style.seconds ?: return speed >= pullUpSpeed
		// Someone who did not look down has nothing to climb with yet.
		return ticksInPhase >= seconds * TICKS_PER_SECOND && speed >= CLIMB_SPEED
	}

	/** Pull up now, or the ground comes first. The faster it goes down, the sooner. */
	private fun lowest(rise: Double) = max(LOWEST, 10 - rise * 1.4)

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
			diveBase = 27.0, divePerSpeed = 0.45,
			level = 2f..12f, levelUntil = -9.0,
			climbBase = -9.0, climbPerSpeed = 1.35, steepest = 69.0, topSpeed = 9.0, room = 62.0,
			pullUpEarly = 36.0, pullUp = 43.0,
		)

		/**
		 * From the most height to the most speed. In blocks per second forward, and blocks of height per 1000 forward: 22 and 50
		 * up, 30 and none, 37 and 50 down, 44 and 100 down, 63 and 195 down.
		 */
		private val STYLES = listOf(
			HEIGHT,
			Style(
				diveBase = 34.0, divePerSpeed = 0.16, seconds = 12.0,
				level = 1f..11f, levelUntil = -8.0,
				climbBase = -12.0, climbPerSpeed = 1.15, steepest = 55.0, topSpeed = 18.0, room = 100.0,
			),
			Style(
				diveBase = 34.0, divePerSpeed = 0.12, seconds = 17.0,
				level = 7f..17f, levelUntil = -8.5,
				climbBase = -14.0, climbPerSpeed = 1.25, steepest = 42.0, topSpeed = 22.0, room = 100.0,
			),
			Style(
				diveBase = 33.0, divePerSpeed = 0.12, seconds = 29.0,
				level = 7f..17f, levelUntil = -8.5,
				climbBase = -14.0, climbPerSpeed = 1.25, steepest = 42.0, topSpeed = 22.0, room = 100.0,
			),
			// No turns: the climb is only for when the ground is near. Steeper is faster still, but with fireworks to climb back it is slower.
			Style(
				diveBase = 43.0, divePerSpeed = 0.0, seconds = Double.POSITIVE_INFINITY,
				level = 7f..17f, levelUntil = -8.5,
				climbBase = -14.0, climbPerSpeed = 1.25, steepest = 42.0, topSpeed = 22.0, room = 100.0,
			),
		)

		/** How many there are to choose from. The first gains the most height, the last is the fastest. */
		val PACES = STYLES.size

		private const val TICKS_PER_SECOND = 20

		/** From here on a climb is worth it after a long dive. */
		private const val CLIMB_SPEED = 46.0

		/** Where it starts to show that the ground will end a steady dive. */
		private const val NEAR_GROUND = 60.0

		/** What a firework gives when looking level. */
		const val FIREWORK_SPEED = 34.0

		/** Pull up now, whatever the speed. */
		private const val LOWEST = 14.0
	}
}
