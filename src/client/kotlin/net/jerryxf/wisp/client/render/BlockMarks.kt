package net.jerryxf.wisp.client.render

import net.jerryxf.wisp.client.menu.Colors
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level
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

	private class Mark(val dimension: ResourceKey<Level>?, val since: Long)

	private val marks = LinkedHashMap<BlockPos, Mark>()

	var enabled = true
	var throughWalls = true
	var shiftClick = true
	var distance = true

	/** How long one stays. Also counts for the ones that are there. */
	var seconds = 60

	val count: Int get() = marks.size

	/** Adds the position, or removes it if it was already marked. Returns true when it is now marked. */
	fun toggle(pos: BlockPos): Boolean {
		val key = pos.immutable()
		if (marks.remove(key) != null) return false
		marks[key] = Mark(Minecraft.getInstance().level?.dimension(), System.nanoTime())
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
		if (!enabled || !shiftClick || !MasterSwitch.allowsSafe || !Minecraft.getInstance().hasShiftDown()) return false
		aimed()?.let(::toggle)
		return true
	}

	override fun onFrame(frame: FrameContext) {
		val now = System.nanoTime()
		fun left(mark: Mark) = seconds - (now - mark.since) / 1e9
		marks.values.removeIf { left(it) <= 0 }
		if (!enabled || !MasterSwitch.allowsSafe) return
		for ((pos, mark) in marks) {
			if (mark.dimension != frame.level.dimension()) continue
			val color = Draw.faded(Colors.PURPLE_VIVID, (left(mark) / FADE).coerceIn(0.0, 1.0))
			Draw.block(pos, color, fillAlpha = 0.25f, throughWalls = throughWalls)
			val away = Vec3.atCenterOf(pos).distanceTo(frame.camera.position())
			if (distance && away > 6) Draw.label("${away.roundToInt()} m", Vec3.atCenterOf(pos).add(0.0, 1.0, 0.0), Draw.faded(Colors.TEXT, (left(mark) / FADE).coerceIn(0.0, 1.0)), Draw.labelScale(away), throughWalls)
		}
	}
}
