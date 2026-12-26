package net.jerryxf.wisp.client.protect

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.jerryxf.wisp.client.hud.Alert
import net.jerryxf.wisp.client.hud.Alerts
import net.jerryxf.wisp.client.menu.Colors
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import java.lang.management.ManagementFactory
import java.lang.management.MemoryType
import java.util.Locale

/** What `ParticleEngineMixin` adds to the game's particle engine. */
interface ParticleCounter {
	/** How many particles there are, with the ones that will be there from the next tick. */
	fun countAll(): Int
}

/**
 * Keeps the game going when there is far too much to draw, whether by accident or because someone wants it to crash.
 *
 * There are two levels for entities. Above [maxEntities] the furthest are not drawn. Above [FREEZE_FACTOR] times that they
 * are also frozen: the game does not animate them, and they make no sounds or particles. They are never thrown
 * away, because the server does not send an entity again, and it would be missing after the flood.
 *
 * Nothing the server can see changes. Everything here runs on the client thread.
 */
object CrashProtection {
	val ENTITY_RANGE = 100..5000

	/** Per tick. Twice what the game shows at most, so a flood looks the same as without this. */
	const val MAX_NEW_PARTICLES = 32_768

	/** Hidden entities freeze when there are this many times more than may be drawn. */
	const val FREEZE_FACTOR = 2

	var enabled = true
	var alerts = true
	var maxEntities = 1000

	private val running: Boolean get() = enabled && MasterSwitch.allowsSafe

	private var ticks = 0

	fun register() {
		ClientTickEvents.START_CLIENT_TICK.register { asked = 0 }
		ClientTickEvents.END_CLIENT_TICK.register(::tick)
		Alerts.add(isOn = { enabled && alerts }) {
			val minecraft = Minecraft.getInstance()
			if (!running || !alerts || minecraft.level == null) return@add emptyList()
			val memory = if (memoryWarning.isShown) listOf(Alert("LOW MEMORY ${memoryText()}", Colors.RED_DARK, Colors.RED)) else emptyList()
			memory + listOfNotNull(
				"EXCESSIVE ENTITIES ${count(totalEntities)}".takeIf { entityWarning.isShown },
				"EXCESSIVE PARTICLES".takeIf { particleWarning.isShown },
			).map { Alert(it, Colors.ORANGE_DARK, Colors.ORANGE) }
		}
	}

	private fun tick(minecraft: Minecraft) {
		ticks++
		if (minecraft.level == null) {
			forget()
			return
		}
		entityWarning.tick(running && totalEntities > maxEntities)
		// One packet is over in a tick, but what it left behind fills the screen for longer.
		particleWarning.tick(running && (refused || particleWarning.isShown && totalParticles > MANY_PARTICLES))
		refused = false
		fullTicks = if (memoryUsed() >= FULL_MEMORY) fullTicks + 1 else 0
		memoryWarning.tick(running && fullTicks >= FULL_TICKS)
	}

	private fun forget() {
		chosen = emptySet()
		chosenIn = null
		hiddenEntities = 0
		refused = false
		entityWarning.reset()
		particleWarning.reset()
		fullTicks = 0
		memoryWarning.reset()
	}

	fun count(number: Int): String = String.format(Locale.ROOT, "%,d", number)

	// ---- memory ----------------------------------------------------------------------------

	private val memoryWarning = Warning()

	/** How long the memory has been almost full. */
	private var fullTicks = 0

	private val pools = ManagementFactory.getMemoryPoolMXBeans().filter { it.type == MemoryType.HEAP }

	/** Which part of the memory was still in use after Java last cleaned it. Tests replace it. */
	var memoryUsed: () -> Double = { pools.sumOf { it.collectionUsage?.used ?: 0L }.toDouble() / Runtime.getRuntime().maxMemory() }

	private val usedMemory: Long get() = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }

	fun memoryText(): String = String.format(Locale.ROOT, "%.1f / %.1f GB", usedMemory / GIGABYTE, Runtime.getRuntime().maxMemory() / GIGABYTE)

	private const val GIGABYTE = 1073741824.0

	/**
	 * Memory always fills up until Java cleans it, and some ways of cleaning, such as ZGC, wait until it is almost full. So
	 * being full says nothing. Only when it is still this full after cleaning, there is really too little.
	 */
	private const val FULL_MEMORY = 0.9
	private const val FULL_TICKS = 60

	// ---- entities --------------------------------------------------------------------------

	private val entityWarning = Warning()

	val totalEntities: Int get() = Minecraft.getInstance().level?.entityCount ?: 0

	/** How many were left out of the latest frame. */
	var hiddenEntities = 0
		private set

	/** Whether the hidden ones are also frozen. */
	val freezing: Boolean get() = running && hiddenEntities > 0 && totalEntities > maxEntities * FREEZE_FACTOR

	/** What may be drawn, and when and where that was worked out. Once per tick is enough. */
	private var chosen: Set<Entity> = emptySet()
	private var chosenAt = 0
	private var chosenIn: ClientLevel? = null

	/** Everything, or the nearest ones when there are too many. Asked once per frame. */
	@JvmStatic
	fun entitiesToDraw(level: ClientLevel): Iterable<Entity> {
		val all = level.entitiesForRendering()
		if (!running || level.entityCount <= maxEntities) {
			hiddenEntities = 0
			// Not to keep entities in memory that are long gone.
			chosen = emptySet()
			chosenIn = null
			return all
		}
		if (chosenIn !== level || chosenAt != ticks) {
			chosen = choose(all)
			chosenIn = level
			chosenAt = ticks
		}
		hiddenEntities = level.entityCount - chosen.size
		return chosen.filterNot { it.isRemoved }
	}

	/** Whether the game should skip this entity, and what rides it, in this tick. */
	@JvmStatic
	fun isFrozen(entity: Entity): Boolean =
		// While nothing is drawn, such as in a minimised window, the choice is too old to go by.
		freezing && chosenIn === entity.level() && ticks - chosenAt <= 2 && entity !in chosen

	private class Candidate(val entity: Entity, val rank: Double)

	/** What the player rides comes first, then other players, and then whatever is nearest. */
	private fun choose(all: Iterable<Entity>): Set<Entity> {
		val minecraft = Minecraft.getInstance()
		val player = minecraft.player
		val eye = (minecraft.cameraEntity ?: player ?: return all.take(maxEntities).toSet()).position()
		return all.map { entity ->
			val distance = entity.position().distanceToSqr(eye)
			val rank = when {
				entity === player || player != null && entity.hasIndirectPassenger(player) -> -FIRST * 2
				entity is Player || entity.isVehicle && entity.indirectPassengers.any { it is Player } -> distance - FIRST
				else -> distance
			}
			Candidate(entity, rank)
		}.sortedBy { it.rank }.take(maxEntities).mapTo(LinkedHashSet()) { it.entity }
	}

	/** Further than anything can be away, squared. */
	private const val FIRST = 1e18

	// ---- particles -------------------------------------------------------------------------

	private val particleWarning = Warning()

	/** How many particles the server's packets asked for in this tick. */
	private var asked = 0

	/** Whether any was left out since the last tick. */
	private var refused = false

	val totalParticles: Int get() = (Minecraft.getInstance().particleEngine as ParticleCounter).countAll()

	/**
	 * For every single particle of a packet. False makes the game skip the rest of that packet, so one that asks for
	 * billions cannot keep it busy. That also has to count the ones the game would not have shown, such as those far away.
	 */
	@JvmStatic
	fun allowFromPacket(): Boolean = !running || ++asked <= MAX_NEW_PARTICLES || refuse()

	/**
	 * For every particle, also the game's own. [waiting] is how many wait to be added in the next tick. The game keeps
	 * 16384 of a kind at most, but only looks at that when it adds them, so the ones that wait could fill the memory.
	 */
	@JvmStatic
	fun allowParticle(waiting: Int): Boolean = !running || waiting < MAX_NEW_PARTICLES || refuse()

	private const val MANY_PARTICLES = 8192

	private fun refuse(): Boolean {
		refused = true
		return false
	}

	/** Shows for as long as something goes on, and a moment longer, or it would flicker when that comes and goes. */
	private class Warning {
		private var left = 0

		val isShown: Boolean get() = left > 0

		fun tick(now: Boolean) {
			if (now) left = LINGER_TICKS else if (left > 0) left--
		}

		fun reset() {
			left = 0
		}

		private companion object {
			const val LINGER_TICKS = 40
		}
	}
}
