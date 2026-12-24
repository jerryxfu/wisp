package net.jerryxf.wisp.client.flight

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The little plane of a flight display: a circle with wings on the spot the player is really moving
 * to, which is mostly not where they look. It is the direction of this moment, not the curve ahead.
 *
 * When that spot is not on the screen, an arrow at the edge points to it.
 */
object PathMarker {
	var enabled = true

	/** From the middle of the screen, in GUI pixels, right and down. */
	class Place(val x: Double, val y: Double, val atEdge: Boolean, val visible: Double)

	/** Where it was drawn last, or null when it was not. */
	var place: Place? = null
		private set

	private var movement = Vec3.ZERO
	private var lastMovement = Vec3.ZERO

	fun tick(movement: Vec3, starting: Boolean) {
		lastMovement = if (starting) movement else this.movement
		this.movement = movement
	}

	fun draw(graphics: GuiGraphicsExtractor, partialTick: Float) {
		place = if (enabled) find(lastMovement.lerp(movement, partialTick.toDouble()), graphics.guiWidth(), graphics.guiHeight()) else null
		val place = place ?: return
		// In whole pixels of the screen, or its shape would change as it moves.
		val guiScale = Minecraft.getInstance().window.guiScale
		fun sharp(at: Double) = ((at * guiScale).roundToInt().toDouble() / guiScale).toFloat()
		graphics.pose().pushMatrix()
		graphics.pose().translate(sharp(graphics.guiWidth() / 2.0 + place.x - 0.5), sharp(graphics.guiHeight() / 2.0 + place.y - 0.5))
		shaded(graphics, visible = place.visible) { color -> if (place.atEdge) arrow(graphics, place, color) else plane(graphics, color) }
		graphics.pose().popMatrix()
	}

	private fun find(movement: Vec3, width: Int, height: Int): Place? {
		if (movement.length() < SLOWEST) return null
		val renderer = Minecraft.getInstance().gameRenderer
		val camera = renderer.mainCamera()
		val direction = movement.normalize()
		val ahead = direction.dot(Vec3(camera.forwardVector())) > 0.01
		// Far away, so that it is about the direction and not about where the camera is.
		val onScreen = renderer.projectPointToScreen(camera.position().add(direction.scale(100.0)))
		// The projection mirrors what is behind the camera.
		val side = if (ahead) 1 else -1
		val x = onScreen.x * side * width / 2
		val y = -onScreen.y * side * height / 2

		val right = width / 2.0 - MARGIN
		val down = height / 2.0 - if (y > 0) ElytraHud.HOTBAR else MARGIN
		val reach = max(abs(x) / right, abs(y) / down)
		if (ahead && reach <= 1) return Place(x, y, atEdge = false, visible(reach))
		return Place(x / reach, y / reach, atEdge = true, visible(1.0))
	}

	/** Solid around the crosshair, then fainter all the way to the edge. [reach] is 0 in the middle and 1 at the edge. */
	private fun visible(reach: Double): Double = 1 - (1 - FAINTEST) * ((reach - SOLID) / (1 - SOLID)).coerceIn(0.0, 1.0)

	/** Around the pixel at 0, 0. No two parts overlap, that would show when it is see-through. */
	private fun plane(graphics: GuiGraphicsExtractor, color: Int) {
		for (side in intArrayOf(-3, 3)) {
			graphics.fill(-1, side, 2, side + 1, color)
			graphics.fill(side, -1, side + 1, 2, color)
			for (corner in intArrayOf(-2, 2)) graphics.fill(side / 3 * 2, corner, side / 3 * 2 + 1, corner + 1, color)
		}
		graphics.fill(-9, 0, -3, 1, color)
		graphics.fill(4, 0, 10, 1, color)
		graphics.fill(0, -7, 1, -3, color)
	}

	private fun arrow(graphics: GuiGraphicsExtractor, place: Place, color: Int) {
		graphics.pose().pushMatrix()
		graphics.pose().translate(0.5f, 0.5f)
		graphics.pose().rotate((atan2(place.y, place.x) + PI / 2).toFloat())
		graphics.pose().translate(-0.5f, -0.5f)
		triangle(graphics, 0, 0, 1, color, 6)
		graphics.pose().popMatrix()
	}

	/** In blocks per tick. Slower than this there is no direction to speak of. */
	private const val SLOWEST = 0.05

	/** How close to the edges of the screen it goes, in GUI pixels. */
	private const val MARGIN = 14

	/** Solid up to this part of the way to the edge, and how visible it still is at the edge. */
	private const val SOLID = 0.2
	private const val FAINTEST = 0.35
}
