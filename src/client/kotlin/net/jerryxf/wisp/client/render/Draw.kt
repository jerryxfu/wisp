package net.jerryxf.wisp.client.render

import net.minecraft.core.BlockPos
import net.minecraft.gizmos.GizmoProperties
import net.minecraft.gizmos.GizmoStyle
import net.minecraft.gizmos.Gizmos
import net.minecraft.gizmos.TextGizmo
import net.minecraft.util.ARGB
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * World-space primitives, built on vanilla's gizmo system (the one the F3 debug renderers use).
 *
 * Coordinates are absolute world coordinates; vanilla subtracts the camera position for us.
 * Colors are ARGB ints. Only call these from a [FrameListener] (or during a client tick):
 * outside of those, no gizmo collector is active and vanilla throws.
 */
object Draw {
	/** Opaque ARGB from a 0xRRGGBB literal. */
	fun rgb(rgb: Int): Int = ARGB.opaque(rgb)

	/** The color, more see-through. [visible] is from 0 to 1. */
	fun faded(color: Int, visible: Double): Int = ARGB.color((ARGB.alpha(color) * visible).roundToInt(), color)

	/** To stay readable far away, where it would otherwise get as small as everything else. */
	fun labelScale(distance: Double): Float = (0.5 * max(1.0, distance / 14)).toFloat()

	/** A box that is [open] from 0 to 1. At 1 only its corners are left, so that what is inside stays easy to see. */
	fun opening(box: AABB, color: Int, open: Double, lineWidth: Float = 2f, throughWalls: Boolean = false) {
		if (open <= 0) return box(box, color, lineWidth = lineWidth, throughWalls = throughWalls)
		val shortest = min(min(box.xsize, box.ysize), box.zsize) * 0.3
		// From both ends, so half of an edge is all of it.
		fun length(edge: Double) = edge / 2 + (min(shortest, edge / 2) - edge / 2) * open
		val along = Vec3(length(box.xsize), length(box.ysize), length(box.zsize))
		for (x in 0..1) for (y in 0..1) for (z in 0..1) {
			val corner = Vec3(if (x == 0) box.minX else box.maxX, if (y == 0) box.minY else box.maxY, if (z == 0) box.minZ else box.maxZ)
			line(corner, corner.add(along.x * (1 - 2 * x), 0.0, 0.0), color, lineWidth, throughWalls)
			line(corner, corner.add(0.0, along.y * (1 - 2 * y), 0.0), color, lineWidth, throughWalls)
			line(corner, corner.add(0.0, 0.0, along.z * (1 - 2 * z)), color, lineWidth, throughWalls)
		}
	}

	/** Outlined box. [fillAlpha] above 0 also fills the faces with the same color at that opacity. */
	fun box(box: AABB, color: Int, fillAlpha: Float = 0f, lineWidth: Float = 2f, throughWalls: Boolean = false) {
		val fill = if (fillAlpha > 0f) faded(color, fillAlpha.toDouble()) else 0
		Gizmos.cuboid(box, GizmoStyle.strokeAndFill(color, lineWidth, fill)).onTop(throughWalls)
	}

	/** Box around a single block, grown slightly so it does not z-fight with the block's own faces. */
	fun block(pos: BlockPos, color: Int, fillAlpha: Float = 0f, lineWidth: Float = 2f, throughWalls: Boolean = false) {
		box(AABB(pos).inflate(0.002), color, fillAlpha, lineWidth, throughWalls)
	}

	fun line(from: Vec3, to: Vec3, color: Int, lineWidth: Float = 2f, throughWalls: Boolean = false) {
		Gizmos.line(from, to, color, lineWidth).onTop(throughWalls)
	}

	/** Line from the middle of the screen to [target]. Always drawn on top, like a compass needle. */
	fun tracer(frame: FrameContext, target: Vec3, color: Int, lineWidth: Float = 1.5f) {
		val camera = frame.camera
		// Start just in front of the near plane so the line appears to leave the crosshair.
		val start = camera.position().add(Vec3(camera.forwardVector()).scale(0.5))
		Gizmos.line(start, target, color, lineWidth).setAlwaysOnTop()
	}

	/**
	 * Text that always faces the camera, just above [at]. The game hangs it below the point it gets, so a label that
	 * grows with [scale] would otherwise come down over what it belongs to.
	 */
	fun label(text: String, at: Vec3, color: Int, scale: Float = 0.5f, throughWalls: Boolean = false) {
		val top = at.add(0.0, (LETTER_HEIGHT + LABEL_GAP) * scale / 16.0, 0.0)
		Gizmos.billboardText(text, top, TextGizmo.Style.forColorAndCentered(color).withScale(scale)).onTop(throughWalls)
	}

	/** A crossed-out eye with its middle at [at]. [scale] is as for a [label], and it is a bit larger than the letters. */
	fun hiddenEye(frame: FrameContext, at: Vec3, visible: Double, scale: Float, throughWalls: Boolean = false) {
		val pixel = 1.5 * scale / 16
		val eye = HiddenEye(at, Vec3(frame.camera.leftVector()).scale(-pixel), Vec3(frame.camera.upVector()).scale(pixel), visible)
		Gizmos.addGizmo(eye).onTop(throughWalls)
	}

	private fun GizmoProperties.onTop(enabled: Boolean): GizmoProperties = if (enabled) setAlwaysOnTop() else this

	/** In pixels of the font. There are 16 to a block at scale 1. */
	private const val LETTER_HEIGHT = 8
	private const val LABEL_GAP = 5
}
