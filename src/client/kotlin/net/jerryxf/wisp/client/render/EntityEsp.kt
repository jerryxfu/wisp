package net.jerryxf.wisp.client.render

import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.monster.Enemy
import net.minecraft.world.entity.player.Player
import java.util.EnumSet

/** Bounding boxes, tracers and name labels for nearby entities. Only draws where [MasterSwitch] allows it. */
object EntityEsp : FrameListener {
	const val MAX_RANGE = 512

	enum class Target(val color: Int) {
		PLAYERS(Draw.rgb(0xFF5555)),
		HOSTILE(Draw.rgb(0xFFAA00)),
		PASSIVE(Draw.rgb(0x55FF55)),
		ITEMS(Draw.rgb(0x55FFFF)),
	}

	var enabled = false
	var tracers = false
	var labels = false
	var throughWalls = true
	var range = 64
	val targets: EnumSet<Target> = EnumSet.of(Target.PLAYERS, Target.HOSTILE)

	/** Entities highlighted in the most recent frame. */
	@Volatile
	var lastDrawn = 0
		private set

	override fun onFrame(frame: FrameContext) {
		if (!enabled || !MasterSwitch.allowsRestricted) {
			lastDrawn = 0
			return
		}

		val self = frame.camera.entity()
		val cameraPos = frame.camera.position()
		val maxDistanceSqr = range.toDouble() * range
		var drawn = 0

		for (entity in frame.level.entitiesForRendering()) {
			if (entity === self) continue
			val target = classify(entity) ?: continue
			if (target !in targets) continue

			// Entities only move once per tick (20 Hz). Interpolating between the previous and
			// current tick position keeps the box glued to the model at any frame rate.
			val pos = entity.getPosition(frame.partialTick)
			if (pos.distanceToSqr(cameraPos) > maxDistanceSqr) continue
			val box = entity.boundingBox.move(pos.subtract(entity.position()))

			drawn++
			Draw.box(box, target.color, fillAlpha = 0.12f, throughWalls = throughWalls)
			if (tracers) Draw.tracer(frame, box.center, target.color)
			if (labels) {
				val label = "${entity.name.string} ${"%.1f".format(pos.distanceTo(cameraPos))}m"
				Draw.label(label, pos.add(0.0, box.ysize + 0.3, 0.0), target.color, throughWalls = throughWalls)
			}
		}
		lastDrawn = drawn
	}

	private fun classify(entity: Entity): Target? = when (entity) {
		is Player -> Target.PLAYERS
		is Enemy -> Target.HOSTILE
		is ItemEntity -> Target.ITEMS
		is LivingEntity -> Target.PASSIVE
		else -> null
	}
}
