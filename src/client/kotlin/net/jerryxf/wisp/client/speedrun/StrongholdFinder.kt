package net.jerryxf.wisp.client.speedrun

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Where an eye was seen: from which place, in blocks, in which direction, in degrees as the game has them, and how far off that usually is. */
class EyeAngle(val x: Double, val z: Double, val yaw: Double, val deviation: Double)

/** A chunk that can have the stronghold, and how likely that is, from 0 to 1. */
class Spot(val chunkX: Int, val chunkZ: Int, val chance: Double) {
	/** The first staircase, in blocks. */
	val x: Int get() = chunkX * 16 + 4
	val z: Int get() = chunkZ * 16 + 4
}

/**
 * Finds the stronghold that eyes of ender point to.
 *
 * Two lines would cross somewhere, but no angle is exact. So for every chunk near those lines this asks how likely it is: whether the game
 * puts strongholds there, how well the chunk fits every angle, and whether another stronghold would not have been closer. What comes out
 * adds up to 1. It knows nothing of the game's classes, so that it can be tested with strongholds that are made up.
 *
 * How the game places them, in `ChunkGeneratorStructureState`: in rings around the middle of the world, evenly spread over the ring, each
 * at a random distance within it. Then each moves up to 7 chunks, to a biome that suits it.
 */
object StrongholdFinder {
	/** How many there are in every ring, from the inside. */
	private val RINGS = listOf(3, 6, 10, 15, 21, 28, 36, 9)

	/** In chunks. */
	private const val FIRST_RING = 128.0
	private const val BETWEEN_RINGS = 192.0
	private const val HALF_RING = 40.0
	private const val MOVES = 7.0

	/** An eye never points to anything further away than this, in chunks. */
	private const val FURTHEST = 420

	/** One in ten measurements is much worse than the others: somebody still moved, or aimed at the wrong pixel. */
	private const val BAD_PART = 0.1
	private const val BAD_TIMES = 5.0

	/** With an error of more than this many times the usual, the eyes do not belong together. */
	private const val DISAGREE = 20.0

	/** What is less likely than this, compared to the best, is left out before the slow part. */
	private const val NEGLIGIBLE = 1e-4
	private const val MOST = 400

	private const val TURNS = 16

	private class Candidate(val x: Int, val z: Int, var weight: Double)

	/** The likeliest first. Empty when no place fits all of them. */
	fun find(eyes: List<EyeAngle>): List<Spot> {
		// The most exact one leaves the fewest chunks.
		val best = eyes.minByOrNull { it.deviation } ?: return emptyList()
		val near = near(best).filter { chunk -> eyes.all { abs(error(it, chunk.x, chunk.z)) < DISAGREE * it.deviation } }
		for (chunk in near) chunk.weight = density(hypot(chunk.x + 0.5, chunk.z + 0.5)) * eyes.fold(1.0) { all, eye -> all * fit(error(eye, chunk.x, chunk.z), eye.deviation) }
		val limit = (near.maxOfOrNull { it.weight } ?: return emptyList()) * NEGLIGIBLE
		if (limit <= 0) return emptyList()
		val left = near.filter { it.weight >= limit }.sortedByDescending { it.weight }.take(MOST)
		for (chunk in left) chunk.weight *= eyes.minOf { isNearest(chunk, it.x / 16, it.z / 16) }
		val sum = left.sumOf { it.weight }
		if (sum <= 0) return emptyList()
		return left.sortedByDescending { it.weight }.map { Spot(it.x, it.z, it.weight / sum) }
	}

	/** From where the player is to the corner of the chunk, which is what an eye flies to, in degrees as the game has them. */
	fun bearing(x: Double, z: Double, chunkX: Int, chunkZ: Int): Double = Math.toDegrees(atan2(-(chunkX * 16 - x), chunkZ * 16 - z))

	private fun error(eye: EyeAngle, chunkX: Int, chunkZ: Int): Double {
		val difference = (eye.yaw - bearing(eye.x, eye.z, chunkX, chunkZ)) % 360
		return if (difference > 180) difference - 360 else if (difference < -180) difference + 360 else difference
	}

	/** The chunks along the line of one eye, as wide as it can be wrong. */
	private fun near(eye: EyeAngle): List<Candidate> {
		val angle = Math.toRadians(eye.yaw)
		val stepX = -sin(angle)
		val stepZ = cos(angle)
		// Along the axis it goes the most, so that every row of chunks comes once.
		val alongX = abs(stepX) > abs(stepZ)
		val main = if (alongX) stepX else stepZ
		val side = (if (alongX) stepZ else stepX) / main
		val startMain = (if (alongX) eye.x else eye.z) / 16
		val startSide = (if (alongX) eye.z else eye.x) / 16
		val found = ArrayList<Candidate>()
		val spread = Math.toRadians(DISAGREE * eye.deviation)
		for (step in 0..FURTHEST) {
			val row = startMain.roundToInt() + if (main > 0) step else -step
			val distance = row - startMain
			if (distance * main < 0) continue
			val center = startSide + distance * side
			// Twice, because across a diagonal line there is more to the side.
			val wide = abs(distance) * 2 * spread + 1
			for (other in (center - wide).roundToInt()..(center + wide).roundToInt()) found += if (alongX) Candidate(row, other, 0.0) else Candidate(other, row, 0.0)
		}
		return found
	}

	private fun fit(error: Double, deviation: Double): Double =
		(1 - BAD_PART) * bell(error, deviation) + BAD_PART * bell(error, deviation * BAD_TIMES)

	private fun bell(error: Double, deviation: Double): Double = exp(-error * error / (2 * deviation * deviation)) / deviation

	private fun middle(ring: Int) = FIRST_RING + BETWEEN_RINGS * ring

	/** How many strongholds there are per chunk, so far from the middle of the world. */
	private fun density(radius: Double): Double {
		if (radius < 1) return 0.0
		for ((ring, count) in RINGS.withIndex()) {
			// Even over the ring, and less where only those that moved outwards or inwards come.
			val inside = HALF_RING - abs(radius - middle(ring))
			if (inside > -MOVES) return count * min(1.0, (inside + MOVES) / (2 * MOVES)) / (2 * HALF_RING * 2 * PI * radius)
		}
		return 0.0
	}

	/** How likely it is that no other stronghold is closer to the player than this one. An eye goes to the closest. */
	private fun isNearest(chunk: Candidate, x: Double, z: Double): Double {
		val distance = hypot(chunk.x - x, chunk.z - z)
		val radius = hypot(chunk.x + 0.5, chunk.z + 0.5)
		val angle = atan2(chunk.z + 0.5, chunk.x + 0.5)
		val player = hypot(x, z)
		var chance = 1.0
		for ((ring, count) in RINGS.withIndex()) {
			// None of this ring can be closer.
			if (abs(player - middle(ring)) - HALF_RING > distance) continue
			val between = 2 * PI / count
			chance *= if (abs(radius - middle(ring)) <= HALF_RING + MOVES) {
				// The others of its own ring are at known angles from it.
				(1 until count).fold(1.0) { all, index -> all * (1 - closer(ring, angle + index * between, x, z, distance)) }
			} else {
				// How another ring is turned, nobody knows.
				(0 until TURNS).sumOf { turn ->
					(0 until count).fold(1.0) { all, index -> all * (1 - closer(ring, (index + (turn + 0.5) / TURNS) * between, x, z, distance)) }
				} / TURNS
			}
		}
		return chance
	}

	/** How likely a stronghold in this ring and at this angle is closer than [distance]. */
	private fun closer(ring: Int, angle: Double, x: Double, z: Double, distance: Double): Double {
		val alongX = cos(angle)
		val alongZ = sin(angle)
		// The point of its line that is closest to the player, and how far from there it is still closer.
		val foot = x * alongX + z * alongZ
		val aside = x * alongZ - z * alongX
		val room = distance * distance - aside * aside
		if (room <= 0) return 0.0
		val reach = sqrt(room)
		val overlap = min(foot + reach, middle(ring) + HALF_RING) - max(foot - reach, middle(ring) - HALF_RING)
		return (overlap / (2 * HALF_RING)).coerceIn(0.0, 1.0)
	}
}
