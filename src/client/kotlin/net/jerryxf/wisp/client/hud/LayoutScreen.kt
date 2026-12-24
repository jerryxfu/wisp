package net.jerryxf.wisp.client.hud

import com.mojang.blaze3d.platform.InputConstants
import net.jerryxf.wisp.client.menu.Colors
import net.jerryxf.wisp.client.menu.FlatButton
import net.jerryxf.wisp.client.settings.SettingsFile
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import kotlin.math.abs
import kotlin.math.roundToInt

/** Moves the parts of the display with the mouse, or the chosen one with the arrow keys. */
class LayoutScreen(private val parent: Screen?) : Screen(Component.literal("Wisp layout")) {
	private val parts = HudLayout.parts.filter { it.isOn() }
	private var chosen: HudPart? = null

	/** Where in the part it was grabbed, while it is being dragged. */
	private var grip: Pair<Double, Double>? = null

	/** The lines it sticks to right now. */
	private var guideX: Int? = null
	private var guideY: Int? = null

	override fun init() {
		val top = height - 24
		addRenderableWidget(FlatButton("Reset all", 70, 19) { HudLayout.parts.forEach(HudPart::reset) }).setPosition(width / 2 - 73, top)
		addRenderableWidget(FlatButton("Done", 70, 19) { onClose() }).setPosition(width / 2 + 3, top)
	}

	private fun HudPart.place(): ScreenRectangle = place(width, height)

	/** The smallest one there, or a small part inside the box of a large one could not be reached. */
	private fun partAt(x: Double, y: Double): HudPart? = parts
		.filter { part -> part.place().let { x >= it.left() - SLOP && x < it.right() + SLOP && y >= it.top() - SLOP && y < it.bottom() + SLOP } }
		.minByOrNull { part -> part.place().let { it.width() * it.height() } }

	override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
		if (super.mouseClicked(event, doubleClick)) return true
		val part = partAt(event.x, event.y)
		chosen = part
		if (part == null) return false
		if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) part.reset()
		else if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) part.place().let { grip = event.x - it.left() to event.y - it.top() }
		return true
	}

	override fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
		val part = chosen
		val (gripX, gripY) = grip ?: return super.mouseDragged(event, dx, dy)
		if (part == null) return false
		val size = part.place()
		var left = (event.x - gripX).roundToInt().coerceIn(0, width - size.width())
		var top = (event.y - gripY).roundToInt().coerceIn(0, height - size.height())
		guideX = null
		guideY = null
		if (!event.hasShiftDown()) {
			val others = parts.filter { it != part }.map { it.place() }
			// Also the other parts mirrored, to have two of them equally far from the crosshair.
			val across = others.flatMap { listOf(it.left(), it.right(), width - it.left(), width - it.right()) } + listOf(MARGIN, width - MARGIN)
			val down = others.flatMap { listOf(it.top(), it.bottom()) } + listOf(MARGIN, height - MARGIN)
			stick(left, size.width(), width / 2, others.map { it.left() + it.width() / 2 }, across)?.let { (to, guide) ->
				left = to
				guideX = guide
			}
			stick(top, size.height(), height / 2, others.map { it.top() + it.height() / 2 }, down)?.let { (to, guide) ->
				top = to
				guideY = guide
			}
		}
		part.moveTo(left, top, width, height)
		return true
	}

	/**
	 * The nearest place, if one is near enough, and the line that it is on. The middle of a part goes on
	 * the middle of the screen or of another part, and its sides on [sides].
	 */
	private fun stick(start: Int, length: Int, middle: Int, middles: List<Int>, sides: List<Int>): Pair<Int, Int>? {
		val places = (middles + middle).map { it - length / 2 to it } + sides.flatMap { listOf(it to it, it - length to it) }
		return places.filter { abs(it.first - start) <= STICKY }.minByOrNull { abs(it.first - start) }
	}

	override fun mouseReleased(event: MouseButtonEvent): Boolean {
		grip = null
		guideX = null
		guideY = null
		return super.mouseReleased(event)
	}

	override fun keyPressed(event: KeyEvent): Boolean {
		val part = chosen ?: return super.keyPressed(event)
		val step = if (event.hasShiftDown()) 10 else 1
		val (x, y) = when (event.key()) {
			InputConstants.KEY_LEFT -> -step to 0
			InputConstants.KEY_RIGHT -> step to 0
			InputConstants.KEY_UP -> 0 to -step
			InputConstants.KEY_DOWN -> 0 to step
			else -> return super.keyPressed(event)
		}
		val now = part.place()
		part.moveTo((now.left() + x).coerceIn(0, width - now.width()), (now.top() + y).coerceIn(0, height - now.height()), width, height)
		return true
	}

	/** Nothing over the world, to see how it will look. */
	override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
		if (minecraft.level == null) super.extractBackground(graphics, mouseX, mouseY, a)
	}

	override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
		guideX?.let { graphics.fill(it, 0, it + 1, height, Colors.SELECTED) }
		guideY?.let { graphics.fill(0, it, width, it + 1, Colors.SELECTED) }

		val pointed = if (grip != null) chosen else partAt(mouseX.toDouble(), mouseY.toDouble())
		for (part in parts) {
			val place = part.place()
			val lit = part == pointed || part == chosen
			graphics.fill(place.left() - SLOP, place.top() - SLOP, place.right() + SLOP, place.bottom() + SLOP, if (lit) Colors.SELECTED else Colors.PANEL)
			graphics.outline(place.left() - SLOP, place.top() - SLOP, place.width() + 2 * SLOP, place.height() + 2 * SLOP, if (lit) Colors.MAIN else Colors.LINE)
			part.sample(graphics, place)
		}
		(pointed ?: chosen)?.let { extractName(graphics, it) }

		val help = if (parts.isEmpty()) "Nothing to move: the elytra guide and server health are switched off." else "Drag to move, right-click to put back."
		// On something dark, or the hearts would show through.
		val half = font.width(help) / 2 + 6
		graphics.fill(width / 2 - half, height - 52, width / 2 + half, height - 27, Colors.CONTROL)
		graphics.centeredText(font, help, width / 2, height - 49, Colors.TEXT)
		if (parts.isNotEmpty()) graphics.centeredText(font, "Hold Shift to move freely.", width / 2, height - 38, Colors.TEXT)
		super.extractRenderState(graphics, mouseX, mouseY, a)
	}

	/** Above the part, or under it at the top of the screen. */
	private fun extractName(graphics: GuiGraphicsExtractor, part: HudPart) {
		val place = part.place()
		val left = (place.left() + (place.width() - font.width(part.name)) / 2).coerceIn(2, width - 2 - font.width(part.name))
		val top = if (place.top() - SLOP - 11 >= 0) place.top() - SLOP - 11 else place.bottom() + SLOP + 3
		graphics.text(font, part.name, left, top, Colors.MAIN)
	}

	override fun removed() = SettingsFile.saveIfChanged()

	override fun onClose() = minecraft.gui.setScreen(parent)

	private companion object {
		/** Around a part, to grab it more easily. */
		const val SLOP = 3

		/** How near it has to come to stick, and how far from the edges of the screen it does. */
		const val STICKY = 3
		const val MARGIN = 4
	}
}
