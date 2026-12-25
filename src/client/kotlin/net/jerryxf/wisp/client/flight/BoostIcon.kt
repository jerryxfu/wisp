package net.jerryxf.wisp.client.flight

import net.jerryxf.wisp.client.flight.ElytraGuide.Boost
import net.jerryxf.wisp.client.hud.SHADOW
import net.jerryxf.wisp.client.hud.faded
import net.jerryxf.wisp.client.menu.Colors
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.resources.Identifier

/**
 * The game's own firework rocket beside the instruction: on a bright background when it is time for one, just there when one would do no
 * harm, and faint and crossed out when it would.
 */
internal object BoostIcon {
	const val WIDTH = 8

	/** With the space before it. */
	const val ROOM = WIDTH + 5

	/** As high as the inside of the sign. */
	private const val HEIGHT = 13

	/** The rest of the picture is empty: this is where the rocket begins. */
	private const val PICTURE_LEFT = 6f
	private const val PICTURE_TOP = 2f
	private const val PICTURE_SIZE = 16
	private val PICTURE = Identifier.withDefaultNamespace("textures/item/firework_rocket.png")

	/** [right] and [top] are the corner of the inside of the sign. */
	fun draw(graphics: GuiGraphicsExtractor, right: Int, top: Int, boost: Boost, visible: Double) {
		val left = right - 3 - WIDTH
		if (boost == Boost.USE) graphics.fill(left - 3, top, right, top + HEIGHT, faded(Colors.YELLOW_VIVID, visible))
		val strength = if (boost == Boost.DONT) 0.45 else 1.0
		graphics.blit(
			RenderPipelines.GUI_TEXTURED, PICTURE, left, top, PICTURE_LEFT, PICTURE_TOP, WIDTH, HEIGHT, PICTURE_SIZE, PICTURE_SIZE,
			faded(0xFFFFFFFF.toInt(), strength * visible),
		)
		if (boost != Boost.DONT) return
		// From the bottom left to the top right, with a dark edge to stand out from the rocket.
		for (step in 0..WIDTH) (top + HEIGHT - 2 - step).let { graphics.fill(left - 1 + step, it, left + step, it + 2, faded(SHADOW, visible)) }
		for (step in 0..WIDTH) (top + HEIGHT - 3 - step).let { graphics.fill(left - 1 + step, it, left + step, it + 2, faded(Colors.RED, visible)) }
	}
}
