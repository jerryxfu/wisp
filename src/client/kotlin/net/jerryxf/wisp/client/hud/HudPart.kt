package net.jerryxf.wisp.client.hud

import com.google.gson.JsonObject
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.navigation.ScreenRectangle
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A part of what Wisp draws over the game, which the player can move in [LayoutScreen].
 *
 * [size] is the room it takes at a height of the screen. [home] is where its top left corner is until
 * it is moved, for the width and height of the screen and its own size.
 */
class HudPart(
	val id: String,
	val name: String,
	val isOn: () -> Boolean,
	private val size: (screenHeight: Int) -> Pair<Int, Int>,
	private val home: (screenWidth: Int, screenHeight: Int, width: Int, height: Int) -> Pair<Int, Int>,
	/** Draws it with made-up values, for while it is being moved. */
	val sample: (GuiGraphicsExtractor, ScreenRectangle) -> Unit,
) {
	/**
	 * What its distance counts from: a side of the screen, or the middle. Beside the middle it is the
	 * near side of the part that keeps its distance, or it would grow over the crosshair at a larger GUI scale.
	 */
	private enum class Side { START, BEFORE_MIDDLE, MIDDLE, AFTER_MIDDLE, END }

	/**
	 * Where the player put it: how far from the nearest side or from the middle, as a part of the
	 * height of the screen. So it stays where it is in another window and at another GUI scale.
	 */
	private class Spot(val across: Side, val down: Side, val x: Double, val y: Double)

	private var spot: Spot? = null

	val isMoved: Boolean get() = spot != null

	/** Where it is until it is moved, for a part that belongs beside it. */
	fun home(screenWidth: Int, screenHeight: Int): ScreenRectangle {
		val (width, height) = size(screenHeight)
		val (left, top) = home(screenWidth, screenHeight, width, height)
		return ScreenRectangle(left, top, width, height)
	}

	/** Where it is now, always as a whole on the screen. */
	fun place(screenWidth: Int, screenHeight: Int): ScreenRectangle {
		val (width, height) = size(screenHeight)
		val (left, top) = spot?.let {
			position(it.across, (it.x * screenHeight).roundToInt(), screenWidth, width) to position(it.down, (it.y * screenHeight).roundToInt(), screenHeight, height)
		} ?: home(screenWidth, screenHeight, width, height)
		return ScreenRectangle(left.coerceIn(0, max(0, screenWidth - width)), top.coerceIn(0, max(0, screenHeight - height)), width, height)
	}

	fun moveTo(left: Int, top: Int, screenWidth: Int, screenHeight: Int) {
		val (width, height) = size(screenHeight)
		val across = nearest(left, width, screenWidth)
		val down = nearest(top, height, screenHeight)
		// Asking for position 0 gives where that side starts, so the difference is the distance.
		val x = left - position(across, 0, screenWidth, width)
		val y = top - position(down, 0, screenHeight, height)
		spot = Spot(across, down, x.toDouble() / screenHeight, y.toDouble() / screenHeight)
	}

	fun reset() {
		spot = null
	}

	fun write(): JsonObject? = spot?.let {
		JsonObject().apply {
			addProperty("across", it.across.name.lowercase())
			addProperty("down", it.down.name.lowercase())
			addProperty("x", it.x)
			addProperty("y", it.y)
		}
	}

	fun read(json: JsonObject) {
		fun side(key: String) = Side.valueOf(json.get(key).asString.uppercase())
		fun distance(key: String) = json.get(key).asDouble.also { require(it.isFinite()) { "$key is $it" } }.coerceIn(-10.0, 10.0)
		spot = Spot(side("across"), side("down"), distance("x"), distance("y"))
	}

	private fun nearest(start: Int, length: Int, screen: Int): Side = when {
		start + length / 2 < screen / 3 -> Side.START
		start + length / 2 > screen - screen / 3 -> Side.END
		start + length <= screen / 2 -> Side.BEFORE_MIDDLE
		start >= screen / 2 -> Side.AFTER_MIDDLE
		else -> Side.MIDDLE
	}

	private fun position(side: Side, distance: Int, screen: Int, length: Int): Int = distance + when (side) {
		Side.START -> 0
		Side.BEFORE_MIDDLE -> screen / 2 - length
		Side.MIDDLE -> (screen - length) / 2
		Side.AFTER_MIDDLE -> screen / 2
		Side.END -> screen - length
	}
}

/**
 * Where something of this [width] starts inside a part, to line up with what the part is closest to:
 * the side of the screen or the middle of it.
 */
internal fun ScreenRectangle.lineUp(width: Int, screenWidth: Int): Int {
	val middle = screenWidth / 2
	val toTheLeft = when {
		right() <= middle -> left() < middle - right()
		left() >= middle -> left() - middle <= screenWidth - right()
		else -> return left() + (width() - width) / 2
	}
	return if (toTheLeft) left() else right() - width
}
