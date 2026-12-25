package net.jerryxf.wisp.client.hud

import net.jerryxf.wisp.client.menu.Colors
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import kotlin.math.roundToInt

internal const val SHADOW = 0xB0121212.toInt()

/** Draws something twice, first as its own shadow, the way the game does with text. */
internal fun shaded(graphics: GuiGraphicsExtractor, color: Int = Colors.TEXT, visible: Double = 1.0, shape: (Int) -> Unit) {
	graphics.pose().pushMatrix()
	graphics.pose().translate(1f, 1f)
	shape(faded(SHADOW, visible))
	graphics.pose().popMatrix()
	shape(faded(color, visible))
}

/** A triangle with its tip at the given place. [direction] 1 points up, -1 down. */
internal fun triangle(graphics: GuiGraphicsExtractor, x: Int, y: Int, direction: Int, color: Int, rows: Int = 4) {
	for (row in 0 until rows) graphics.fill(x - row, y + row * direction, x + row + 1, y + row * direction + 1, color)
}

internal fun faded(color: Int, visible: Double): Int = ((visible * (color ushr 24)).roundToInt() shl 24) or (color and 0xFFFFFF)

/** A word on a dark sign with a light edge, to be readable against the sky and the ground. [room] is kept free behind the word. Returns its width. */
internal fun sign(graphics: GuiGraphicsExtractor, font: Font, text: String, x: Int, y: Int, fill: Int, edge: Int, room: Int = 0, visible: Double = 1.0): Int {
	val width = font.width(text) - 1 + 12 + room
	val left = x - width / 2
	graphics.fill(left + 1, y + 1, left + width - 1, y + 14, faded(fill, 0.85 * visible))
	graphics.outline(left, y, width, 15, faded(edge, visible))
	graphics.text(font, text, left + 6, y + 4, faded(Colors.TEXT, visible), false)
	return width
}
