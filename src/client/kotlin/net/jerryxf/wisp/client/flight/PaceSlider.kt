package net.jerryxf.wisp.client.flight

import net.jerryxf.wisp.client.hud.SHADOW
import net.jerryxf.wisp.client.hud.faded
import net.jerryxf.wisp.client.hud.shaded
import net.jerryxf.wisp.client.hud.triangle
import net.jerryxf.wisp.client.menu.Colors
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.util.ARGB
import net.minecraft.util.Util
import kotlin.math.exp

/**
 * The slider under the instruction, from the most height to the most speed. It is clear while Shift is held, to scroll with, and for
 * a moment after it was moved. Then it stays there faintly. The arrow slides to its new place.
 */
class PaceSlider {
	private var shownAt = 0L
	private var movedAt = 0L
	private var drawnAt = 0L

	/** How clear it is, from 0 to 1. */
	private var visible = FAINT

	/** Where the arrow is, in steps. */
	private var at = -1f

	/** Whether the player scrolled just now. */
	val wasMoved: Boolean get() = Util.getMillis() - movedAt < CLEAR_MS

	fun onMove() {
		movedAt = Util.getMillis()
	}

	fun show() {
		shownAt = Util.getMillis()
	}

	fun draw(graphics: GuiGraphicsExtractor, x: Int, top: Int, isHeld: Boolean, clear: Double) {
		val now = Util.getMillis()
		val goal = ElytraHud.pace.toFloat()
		// After a while out of sight there is nothing to follow with the eye.
		at = if (at < 0 || now - drawnAt > 500) goal else goal + (at - goal) * exp(-(now - drawnAt) / SLIDE_MS).toFloat()
		val passed = (now - drawnAt).coerceAtMost(500) * (1 - FAINT)
		visible = (if (isHeld || now - shownAt < CLEAR_MS) visible + passed / FADE_IN_MS else visible - passed / FADE_OUT_MS).coerceIn(FAINT, 1.0)
		drawnAt = now
		draw(graphics, x, top, at, visible * clear)
	}

	companion object {
		/** With the arrow under it. */
		const val HEIGHT = 13

		/** With both ends. */
		const val WIDTH = 91

		/** Between two steps. */
		private const val STEP = 18
		private const val LINE = 3

		private const val CLEAR_MS = 2000
		private const val FADE_IN_MS = 150.0
		private const val FADE_OUT_MS = 700.0
		private const val FAINT = 0.4
		private const val SLIDE_MS = 60.0

		/** Between the color of height and that of speed. */
		fun color(pace: Float): Int = ARGB.srgbLerp(pace / (ElytraGuide.PACES - 1), Colors.PURPLE_VIVID, Colors.PINK_VIVID)

		/** A line with a mark for every step, closed off at both ends, and an arrow under it. [x] is its middle. */
		fun draw(graphics: GuiGraphicsExtractor, x: Int, top: Int, pace: Float, visible: Double) {
			val length = STEP * (ElytraGuide.PACES - 1)
			val left = x - length / 2
			val middle = top + LINE
			graphics.pose().pushMatrix()
			graphics.pose().translate(1f, 1f)
			line(graphics, left, length, middle) { faded(SHADOW, visible) }
			graphics.pose().popMatrix()
			line(graphics, left, length, middle) { column -> faded(color(((column - left).toFloat() / STEP).coerceIn(0f, ElytraGuide.PACES - 1f)), visible) }
			graphics.pose().pushMatrix()
			// By parts of a pixel, or it would shake while it slides.
			graphics.pose().translate(left + pace * STEP, 0f)
			shaded(graphics, visible = visible) { color -> triangle(graphics, 0, middle + 4, 1, color) }
			graphics.pose().popMatrix()
		}

		private fun line(graphics: GuiGraphicsExtractor, left: Int, length: Int, middle: Int, shade: (column: Int) -> Int) {
			for (column in left - 3..left + length + 3) graphics.fill(column, middle, column + 1, middle + 1, shade(column))
			for (step in 0 until ElytraGuide.PACES) (left + step * STEP).let { graphics.fill(it, middle - 2, it + 1, middle + 3, shade(it)) }
			// The ends point at the line.
			for (row in -LINE..LINE) {
				val out = if (row < 0) -row else row
				graphics.fill(left - 4 - out, middle + row, left - 2 - out, middle + row + 1, shade(left))
				graphics.fill(left + length + 3 + out, middle + row, left + length + 5 + out, middle + row + 1, shade(left + length))
			}
		}
	}
}
