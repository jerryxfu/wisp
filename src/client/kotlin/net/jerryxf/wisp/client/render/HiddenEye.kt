package net.jerryxf.wisp.client.render

import net.jerryxf.wisp.client.menu.Colors
import net.minecraft.gizmos.Gizmo
import net.minecraft.gizmos.GizmoPrimitives
import net.minecraft.world.phys.Vec3

/**
 * A crossed-out eye that always faces the camera, for what is there but invisible. All gray, and the eye itself is faint, to not be in
 * the way. [right] and [up] are one pixel of it in the world, and [visible] is from 0 to 1.
 */
internal class HiddenEye(private val middle: Vec3, private val right: Vec3, private val up: Vec3, private val visible: Double) : Gizmo {
	override fun emit(primitives: GizmoPrimitives, alpha: Float) {
		for (run in RUNS) {
			fun corner(x: Int, y: Int) = middle.add(right.scale(x - WIDTH / 2.0)).add(up.scale(PICTURE.size / 2.0 - y))
			primitives.addQuad(
				corner(run.start, run.row), corner(run.start, run.row + 1), corner(run.end, run.row + 1), corner(run.end, run.row),
				Draw.faded(run.color, run.strength * visible * alpha),
			)
		}
	}

	/** Pixels of the same kind next to each other. */
	private class Run(val row: Int, val start: Int, val end: Int, val color: Int, val strength: Double)

	companion object {
		/** `#` is the eye, `X` the line through it, and `s` the dark edge that sets that apart, as on the firework of the flight directors. */
		private val PICTURE = listOf(
			"..........Xs.",
			"....#####Xs..",
			"..##....Xs#..",
			".#...##Xs..#.",
			"#....#Xs....#",
			".#...Xs#...#.",
			"..##Xs...##..",
			"...Xs####....",
			"..Xs.........",
		)
		private val WIDTH = PICTURE[0].length

		private val RUNS = PICTURE.flatMapIndexed { row, line ->
			Regex("#+|X+|s+").findAll(line).map { match ->
				val (color, strength) = when (match.value[0]) {
					'#' -> Colors.GRAY_LIGHT to 0.6
					'X' -> Colors.GRAY_LIGHT to 0.95
					else -> Colors.TEXT_ON_MAIN to 0.6
				}
				Run(row, match.range.first, match.range.last + 1, color, strength)
			}
		}
	}
}
