package net.jerryxf.wisp.client.flight

import net.jerryxf.wisp.client.flight.ElytraGuide.Boost
import net.jerryxf.wisp.client.hud.SHADOW
import net.jerryxf.wisp.client.hud.faded
import net.jerryxf.wisp.client.menu.Colors
import net.minecraft.client.gui.GuiGraphicsExtractor

/** A little firework beside the instruction: lit when it is time for one, empty when one would do no harm, and crossed out when it would. */
internal object BoostIcon {
	const val WIDTH = 7

	/** With the space before it. */
	const val ROOM = WIDTH + 5

	/** `#` is the edge, `o` is inside, and `*` is the flame. */
	private val ROCKET = listOf(
		"   #   ",
		"  #o#  ",
		"  #o#  ",
		"  #o#  ",
		" ##o## ",
		" #ooo# ",
		" ##### ",
		"  ***  ",
		"   *   ",
	)

	fun draw(graphics: GuiGraphicsExtractor, left: Int, top: Int, boost: Boost) {
		val edge = when (boost) {
			Boost.USE -> Colors.YELLOW_VIVID
			Boost.CAN -> faded(Colors.TEXT, 0.8)
			Boost.DONT -> faded(Colors.TEXT, 0.55)
		}
		ROCKET.forEachIndexed { row, line ->
			line.forEachIndexed { column, part ->
				val color = when (part) {
					'#' -> edge
					'o' -> if (boost == Boost.USE) Colors.TEXT else 0
					'*' -> if (boost == Boost.USE) Colors.ORANGE_VIVID else 0
					else -> 0
				}
				if (color != 0) graphics.fill(left + column, top + row, left + column + 1, top + row + 1, color)
			}
		}
		if (boost != Boost.DONT) return
		// From the bottom left to the top right, with a dark edge to stand out from the rocket.
		for (step in 0 until WIDTH) graphics.fill(left + step, top + WIDTH - step, left + step + 1, top + WIDTH - step + 2, SHADOW)
		for (step in 0 until WIDTH) graphics.fill(left + step, top + WIDTH - 1 - step, left + step + 1, top + WIDTH - step, Colors.RED)
	}
}
