package net.jerryxf.wisp.client.render

import net.jerryxf.wisp.client.menu.Colors
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.GlobalPos
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.roundToInt

/**
 * Highlights blocks for a while. They go away by themselves and are never saved, so they cannot pile up
 * like waypoints. Only touched from the client thread.
 */
object BlockMarks : FrameListener {
	val SECONDS_RANGE = 10..300

	/** How far away a block can be to mark it. */
	private const val REACH = 256.0

	/** The last seconds, in which it fades. */
	private const val FADE = 3.0

	/** What a marker can look like, to tell several apart. */
	private val COLORS = listOf(
		Colors.RED_VIVID, Colors.ORANGE_VIVID, Colors.YELLOW_VIVID, Colors.GREEN_VIVID,
		Colors.TEAL_VIVID, Colors.BLUE_VIVID, Colors.PURPLE_VIVID, Colors.PINK_VIVID,
	)

	private class Mark(val since: Long, val color: Int)

	/** The same place in another dimension is another block. */
	private val marks = LinkedHashMap<GlobalPos, Mark>()

	/** Of the latest one. The next gets another. */
	var lastColor = 0
		private set

	var enabled = true
	var throughWalls = true
	var distance = true

	/** How long one stays. Also counts for the ones that are there. */
	var seconds = 60

	val count: Int get() = marks.size

	/** Adds the position, or removes it if it was already marked. Returns true when it is now marked. */
	fun toggle(pos: BlockPos): Boolean {
		val key = GlobalPos(Minecraft.getInstance().level?.dimension() ?: return false, pos.immutable())
		if (marks.remove(key) != null) return false
		lastColor = (COLORS - lastColor).random()
		marks[key] = Mark(System.nanoTime(), lastColor)
		return true
	}

	fun clear(): Int = marks.size.also { marks.clear() }

	/** The block the player looks at, also when it is too far away to touch. */
	fun aimed(): BlockPos? {
		val minecraft = Minecraft.getInstance()
		if (minecraft.hitResult is EntityHitResult) return null
		val hit = minecraft.player?.pick(REACH, 1f, false) as? BlockHitResult ?: return null
		return if (hit.type == HitResult.Type.MISS) null else hit.blockPos
	}

	/** The key that picks a block, which is the middle mouse button. True with Shift: then it marks the block, and the game should not pick it. */
	@JvmStatic
	fun onPickKey(): Boolean {
		if (!enabled || !MasterSwitch.allowsSafe || !Minecraft.getInstance().hasShiftDown()) return false
		aimed()?.let(::toggle)
		return true
	}

	override fun onFrame(frame: FrameContext) {
		val now = System.nanoTime()
		fun left(since: Long) = seconds - (now - since) / 1e9
		marks.values.removeIf { left(it.since) <= 0 }
		if (!enabled || !MasterSwitch.allowsSafe) return
		for ((place, mark) in marks) {
			if (place.dimension != frame.level.dimension()) continue
			val pos = place.pos
			val strength = (left(mark.since) / FADE).coerceIn(0.0, 1.0)
			val color = Draw.faded(mark.color, strength)
			Draw.block(pos, color, fillAlpha = 0.25f, throughWalls = throughWalls)
			val away = Vec3.atCenterOf(pos).distanceTo(frame.camera.position())
			if (distance && away > 6) Draw.label("${away.roundToInt()} m", Vec3.atCenterOf(pos).add(0.0, 0.5, 0.0), Draw.faded(Colors.TEXT, strength), Draw.labelScale(away), throughWalls)
		}
	}
}
