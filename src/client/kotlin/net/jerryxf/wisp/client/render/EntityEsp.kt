package net.jerryxf.wisp.client.render

import net.jerryxf.wisp.client.menu.Colors
import net.jerryxf.wisp.client.protect.CrashProtection
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.NeutralMob
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.ai.attributes.DefaultAttributes
import net.minecraft.world.entity.animal.AgeableWaterCreature
import net.minecraft.world.entity.animal.axolotl.Axolotl
import net.minecraft.world.entity.animal.fish.WaterAnimal
import net.minecraft.world.entity.animal.nautilus.AbstractNautilus
import net.minecraft.world.entity.animal.turtle.Turtle
import net.minecraft.world.entity.boss.enderdragon.EnderDragon
import net.minecraft.world.entity.boss.wither.WitherBoss
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.monster.Enemy
import net.minecraft.world.entity.monster.Phantom
import net.minecraft.world.entity.monster.creaking.Creaking
import net.minecraft.world.entity.monster.warden.Warden
import net.minecraft.world.entity.npc.villager.AbstractVillager
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.vehicle.VehicleEntity
import net.minecraft.world.phys.AABB
import java.util.EnumSet
import kotlin.math.sqrt

/**
 * Extrasensory perception: boxes that show where players, mobs, items and the rest are. Only draws where [MasterSwitch] allows it.
 *
 * Also around what the game itself does not draw anymore: small mobs such as chickens are gone from 32 blocks on
 * when the render distance is 8 chunks or less.
 */
object EntityEsp : FrameListener {
	const val MAX_RANGE = 512

	/** In menu order. The key is its name in the settings file and in the command. */
	enum class Target(val label: String, val color: Int) {
		PLAYERS("Players", Colors.MAIN),
		HOSTILE("Hostile mobs", Colors.RED_VIVID),
		NEUTRAL("Neutral mobs", Colors.ORANGE_VIVID),
		PASSIVE("Passive mobs", Colors.GREEN_VIVID),
		AQUATIC("Aquatic mobs", Colors.BLUE_VIVID),
		VILLAGERS("Villagers", Colors.PINK_VIVID),
		ITEMS("Dropped items", Colors.YELLOW_VIVID),
		VEHICLES("Boats and minecarts", Colors.TEAL_VIVID),

		/** Whatever fits nowhere else, so that nothing is ever missing. */
		OTHER("Other", Colors.GRAY_LIGHT);

		val key = name.lowercase()
	}

	var enabled = false
	var throughWalls = true
	var range = 128
	var tracerRange = 64
	val targets: EnumSet<Target> = EnumSet.of(Target.PLAYERS, Target.HOSTILE, Target.NEUTRAL)

	/** What gets a line from the crosshair, with or without a box. */
	val tracerTargets: EnumSet<Target> = EnumSet.noneOf(Target::class.java)

	/** For all of them at once. Switched on, what has a box gets one. */
	var tracers: Boolean
		get() = tracerTargets.isNotEmpty()
		set(on) {
			if (!on) tracerTargets.clear() else if (tracerTargets.isEmpty()) tracerTargets.addAll(targets)
		}

	/** What has its name and distance above it, with or without a box. */
	val labelTargets: EnumSet<Target> = EnumSet.noneOf(Target::class.java)

	/** For all of them at once, like [tracers]. */
	var labels: Boolean
		get() = labelTargets.isNotEmpty()
		set(on) {
			if (!on) labelTargets.clear() else if (labelTargets.isEmpty()) labelTargets.addAll(targets)
		}

	/** Entities highlighted in the most recent frame. */
	@Volatile
	var lastDrawn = 0
		private set

	/**
	 * How strong a box is, with its name, from 0 to 1. Up close it would be in the way, so it grows over the first blocks.
	 * From half the range on it gets weaker, but it stays visible until the range ends.
	 */
	fun strength(distance: Double): Double {
		val near = NEAR_LEAST + (1 - NEAR_LEAST) * (distance / NEAR).coerceIn(0.0, 1.0)
		val half = range / 2.0
		return near * (1 - (1 - LEAST) * ((distance - half) / half).coerceIn(0.0, 1.0))
	}

	/**
	 * The same for a tracer. It is not in the way up close. Further away it soon gets weaker and then more slowly, because twice as far there
	 * are about four times as many mobs, and all their lines come together at the crosshair.
	 */
	fun tracerStrength(distance: Double): Double {
		if (distance <= TRACER_NEAR) return 1.0
		val left = 1 - ((distance - TRACER_NEAR) / (tracerRange - TRACER_NEAR)).coerceIn(0.0, 1.0)
		return TRACER_LEAST + (1 - TRACER_LEAST) * left * left
	}

	override fun onFrame(frame: FrameContext) {
		lastDrawn = 0
		if (enabled && MasterSwitch.allowsRestricted) draw(frame)
	}

	private fun draw(frame: FrameContext) {
		val self = frame.camera.entity()
		val cameraPos = frame.camera.position()
		// Mobs measure from feet to feet.
		val feet = Minecraft.getInstance().player?.getPosition(frame.partialTick) ?: cameraPos
		updateSneaking()
		// Not the ones that are hidden because there are too many: thousands of boxes are as slow.
		for (entity in CrashProtection.entitiesToDraw(frame.level)) {
			// What the player rides would be a box around the player.
			if (entity === self || entity === self?.vehicle) continue
			val target = classify(entity)
			if (target !in targets && target !in tracerTargets && target !in labelTargets) continue

			// Entities only move once per tick (20 Hz). Interpolating between the previous and
			// current tick position keeps the box glued to the model at any frame rate.
			val pos = entity.getPosition(frame.partialTick)
			val distance = pos.distanceTo(cameraPos)
			val hasBox = target in targets && distance <= range
			val hasTracer = target in tracerTargets && distance <= tracerRange
			val hasLabel = target in labelTargets && distance <= range
			if (!hasBox && !hasTracer && !hasLabel) continue
			val box = entity.boundingBox.move(pos.subtract(entity.position())).orSmall()
			val color = Draw.faded(target.color, strength(distance))

			lastDrawn++
			if (hasBox) Draw.opening(box, color, openness(entity, pos.distanceTo(feet)), throughWalls = throughWalls)
			if (hasTracer) Draw.tracer(frame, box.center, Draw.faded(target.color, tracerStrength(distance)))
			if (isUnseen(entity)) Draw.hiddenEye(frame, box.center, strength(distance), labelScale(distance), throughWalls)
			if (hasLabel) {
				val label = "${entity.name.string} ${"%.1f".format(distance)} m"
				// The game's own name tag, which players always have, goes between the box and the label.
				val top = box.ysize + if (entity.shouldShowName()) NAME_TAG else 0.0
				Draw.label(label, pos.add(0.0, top, 0.0), Draw.faded(Colors.GRAY_LIGHT, strength(distance)), labelScale(distance), throughWalls)
			}
		}
	}

	/**
	 * How far a box has opened into only its corners, from 0 to 1. For a hostile mob that says something: it is all
	 * open from where the mob can notice the player. For the rest it is only to see better what is inside.
	 */
	fun openness(entity: Entity, distance: Double): Double {
		val notices = if (classify(entity) == Target.HOSTILE) noticeRange(entity) else null
		val open = if (notices == null) (CLOSED - distance) / (CLOSED - OPEN) else (notices * sneaking + OPENING - distance) / OPENING
		return open.coerceIn(0.0, 1.0)
	}

	/**
	 * From how far this mob notices a player it can see, or null when that is not a matter of distance. The server does not
	 * send it, so this is what the game gives that kind of mob. A plugin can have changed it.
	 */
	private fun noticeRange(entity: Entity): Double? = when (entity) {
		is Warden, is Creaking, is EnderDragon, is WitherBoss -> null
		is Phantom -> 64.0
		is Mob -> {
			@Suppress("UNCHECKED_CAST")
			val type = entity.type as EntityType<out LivingEntity>
			if (DefaultAttributes.hasSupplier(type)) DefaultAttributes.getSupplier(type).getBaseValue(Attributes.FOLLOW_RANGE) else null
		}
		else -> null
	}

	/** What part of its range a mob still has: less while the player sneaks. It moves there evenly, or every box would jump. */
	private var sneaking = 1.0
	private var sneakingAt = 0L

	private fun updateSneaking() {
		val now = System.nanoTime()
		val step = (now - sneakingAt) / 1e9 * (1 - SNEAKING) / SNEAK_SECONDS
		sneakingAt = now
		val goal = if (Minecraft.getInstance().player?.isDiscrete == true) SNEAKING else 1.0
		sneaking = if (goal < sneaking) (sneaking - step).coerceAtLeast(goal) else (sneaking + step).coerceAtMost(goal)
	}

	/** The first that fits. An enderman is both neutral and an enemy for the game, and a turtle is an ordinary animal. */
	fun classify(entity: Entity): Target = when (entity) {
		is Player -> Target.PLAYERS
		is NeutralMob -> Target.NEUTRAL
		is Enemy -> Target.HOSTILE
		is AbstractVillager -> Target.VILLAGERS
		is WaterAnimal, is AgeableWaterCreature, is AbstractNautilus, is Axolotl, is Turtle -> Target.AQUATIC
		is Mob -> Target.PASSIVE
		is ItemEntity -> Target.ITEMS
		is VehicleEntity -> Target.VEHICLES
		// Also what lives for the game but is decoration, such as armor stands and mannequins.
		else -> Target.OTHER
	}

	/**
	 * Further away there are more and more of them, so they get smaller on the screen, down to half. Less in a low window, where the lines
	 * of the letters would get thinner than a pixel, and nobody could read them.
	 */
	private fun labelScale(distance: Double): Float {
		val least = (READABLE_HEIGHT / Minecraft.getInstance().window.height).coerceIn(0.5, 1.0)
		return Draw.labelScale(distance) * sqrt(SHRINKING / distance.coerceAtLeast(SHRINKING)).coerceAtLeast(least).toFloat()
	}

	/** Whether it is invisible, which is worth knowing of a player or a mob. Invisible armor stands and item frames are only decoration. */
	fun isUnseen(entity: Entity): Boolean = entity.isInvisible && classify(entity) != Target.OTHER

	/** Some things have no size, such as most holograms. */
	private fun AABB.orSmall(): AABB = if (size < 0.1) AABB.ofSize(center, 0.4, 0.4, 0.4) else this

	private const val LEAST = 0.2
	private const val NEAR = 10.0
	private const val NEAR_LEAST = 0.5
	private const val TRACER_NEAR = 20.0
	private const val TRACER_LEAST = 0.2

	/** From here on labels get smaller. Before that they do as everything does. */
	private const val SHRINKING = 14.0

	/** In a window this high, in pixels, labels are as small as they can be read without getting smaller. */
	private const val READABLE_HEIGHT = 780.0

	/** How far the game's name tag reaches above the entity. */
	private const val NAME_TAG = 0.5

	/** From where to where a box opens when it is not about being noticed. */
	private const val CLOSED = 24.0
	private const val OPEN = 16.0

	/** Over how many blocks before a hostile mob's range its box opens. */
	private const val OPENING = 8.0

	/** The game's own number. */
	private const val SNEAKING = 0.8
	private const val SNEAK_SECONDS = 0.25
}
