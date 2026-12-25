package net.jerryxf.wisp.client.render

import net.jerryxf.wisp.client.menu.Colors
import net.jerryxf.wisp.client.protect.CrashProtection
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.monster.Enemy
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.AABB
import java.util.EnumSet

/**
 * Extrasensory perception: shows where players, mobs and items are. Only draws where [MasterSwitch] allows it.
 *
 * As a [Style.SHAPE] it is the outline the game itself draws around something that glows. That is made while the game
 * collects the entities, by `EntityRendererMixin`. What the game does not draw, because it is too far
 * away, gets the corners of a box instead.
 */
object EntityEsp : FrameListener {
	const val MAX_RANGE = 512

	enum class Target(val color: Int) {
		PLAYERS(Colors.MAIN),
		HOSTILE(Colors.RED_VIVID),
		PASSIVE(Colors.GREEN_VIVID),
		ITEMS(Colors.YELLOW_VIVID),
	}

	enum class Style(val label: String) { SHAPE("Shape"), BOX("Box") }

	var enabled = false
	var style = Style.SHAPE
	var tracers = false
	var labels = false
	var throughWalls = true
	var range = 64
	val targets: EnumSet<Target> = EnumSet.of(Target.PLAYERS, Target.HOSTILE)

	/** Entities highlighted in the most recent frame. */
	@Volatile
	var lastDrawn = 0
		private set

	/** How many of those had their own shape. */
	var lastShapes = 0
		private set

	/** The ones the game drew an outline around in this frame. */
	private val outlined = HashSet<Entity>()

	private val running: Boolean get() = enabled && MasterSwitch.allowsRestricted

	/** The color for the outline of this entity, or 0 for none. */
	@JvmStatic
	fun outline(entity: Entity): Int {
		val target = shapeTarget(entity) ?: return 0
		if (!throughWalls && !Sight.canSee(entity)) return 0
		outlined += entity
		return Draw.faded(target.color, visible(distance(entity)))
	}

	/** Whether to draw it although the game knows that it is behind a wall. */
	@JvmStatic
	fun showsBehindWalls(entity: Entity): Boolean = throughWalls && shapeTarget(entity) != null

	private fun shapeTarget(entity: Entity): Target? {
		if (!running || style != Style.SHAPE || entity === Minecraft.getInstance().cameraEntity) return null
		return classify(entity)?.takeIf { it in targets && distance(entity) <= range }
	}

	private fun distance(entity: Entity): Double =
		Minecraft.getInstance().cameraEntity?.let { entity.position().distanceTo(it.position()) } ?: Double.MAX_VALUE

	/** Full up to a third of the range, and then less and less. */
	private fun visible(distance: Double): Double {
		val part = distance / range
		return if (part <= FULL) 1.0 else 1 - (1 - LEAST) * ((part - FULL) / (1 - FULL)).coerceAtMost(1.0)
	}

	override fun onFrame(frame: FrameContext) {
		lastDrawn = 0
		lastShapes = 0
		if (running) draw(frame)
		outlined.clear()
	}

	private fun draw(frame: FrameContext) {
		val self = frame.camera.entity()
		val cameraPos = frame.camera.position()
		// Not the ones that are hidden because there are too many: thousands of boxes are as slow.
		for (entity in CrashProtection.entitiesToDraw(frame.level)) {
			if (entity === self) continue
			val target = classify(entity) ?: continue
			if (target !in targets) continue

			// Entities only move once per tick (20 Hz). Interpolating between the previous and
			// current tick position keeps the box glued to the model at any frame rate.
			val pos = entity.getPosition(frame.partialTick)
			val distance = pos.distanceTo(cameraPos)
			if (distance > range) continue
			val box = entity.boundingBox.move(pos.subtract(entity.position()))
			val color = Draw.faded(target.color, visible(distance))

			lastDrawn++
			if (entity in outlined) lastShapes++
			// Right in front of the player it would only be in the way.
			else drawBox(box, if (distance < NEAR) Draw.faded(color, 0.4) else color, distance)
			if (tracers) Draw.tracer(frame, box.center, color)
			if (labels) {
				val label = "${entity.name.string} ${"%.1f".format(distance)}m"
				Draw.label(label, pos.add(0.0, box.ysize + 0.3, 0.0), color, Draw.labelScale(distance), throughWalls)
			}
		}
	}

	private fun drawBox(box: AABB, color: Int, distance: Double) {
		// Far away the corners cannot be told apart, and a whole box is a lot less to draw.
		if (distance < CORNERS) Draw.corners(box, color, throughWalls = throughWalls) else Draw.box(box, color, throughWalls = throughWalls)
	}

	private fun classify(entity: Entity): Target? = when (entity) {
		is Player -> Target.PLAYERS
		is Enemy -> Target.HOSTILE
		is ItemEntity -> Target.ITEMS
		is LivingEntity -> Target.PASSIVE
		else -> null
	}

	/** The outline shows through everything, so without that it has to be known what is in sight. Asked a few times per second. */
	private object Sight {
		private class Answer(val at: Int, val seen: Boolean)

		private val answers = HashMap<Int, Answer>()

		fun canSee(entity: Entity): Boolean {
			val player = Minecraft.getInstance().player ?: return false
			val now = player.tickCount
			val known = answers[entity.id]
			if (known != null && now - known.at in 0..4) return known.seen
			if (answers.size > 2000) answers.clear()
			return player.hasLineOfSight(entity).also { answers[entity.id] = Answer(now, it) }
		}
	}

	private const val FULL = 0.33
	private const val LEAST = 0.25
	private const val NEAR = 4.0
	private const val CORNERS = 32.0
}
