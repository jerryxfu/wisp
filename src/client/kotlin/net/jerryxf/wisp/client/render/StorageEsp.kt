package net.jerryxf.wisp.client.render

import net.jerryxf.wisp.client.menu.Colors
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.world.level.block.ChestBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.entity.BlockEntityTypes
import net.minecraft.world.level.block.state.properties.ChestType
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.EnumSet
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Boxes that show where chests and other blocks that hold something are, in the chunks the server has sent. Every chunk has a list of its
 * block entities, so no blocks are searched. What is inside is only known to the server until the player opens it.
 */
object StorageEsp : Esp<StorageEsp.Target>(EnumSet.of(Target.CHESTS, Target.SHULKERS, Target.ENDER_CHESTS)) {
	/** Only the nearest are drawn. Thousands of boxes would be slow. */
	const val MOST = 500

	/** In menu order. */
	enum class Target(override val label: String, override val color: Int, vararg val types: BlockEntityType<*>) : EspTarget {
		/** Copper chests are ordinary chests here. */
		CHESTS("Chests and barrels", Colors.ORANGE_VIVID, BlockEntityTypes.CHEST, BlockEntityTypes.TRAPPED_CHEST, BlockEntityTypes.BARREL),
		SHULKERS("Shulker boxes", Colors.PINK_VIVID, BlockEntityTypes.SHULKER_BOX),
		ENDER_CHESTS("Ender chests", Colors.PURPLE_VIVID, BlockEntityTypes.ENDER_CHEST),
		MACHINES(
			"Hoppers and machines", Colors.BLUE_VIVID,
			BlockEntityTypes.HOPPER, BlockEntityTypes.DROPPER, BlockEntityTypes.DISPENSER, BlockEntityTypes.CRAFTER,
			BlockEntityTypes.FURNACE, BlockEntityTypes.SMOKER, BlockEntityTypes.BLAST_FURNACE, BlockEntityTypes.BREWING_STAND,
			// Only there while the piston moves. At rest it is an ordinary block.
			BlockEntityTypes.PISTON,
		),
		SHELVES("Pots and shelves", Colors.YELLOW_VIVID, BlockEntityTypes.DECORATED_POT, BlockEntityTypes.SHELF, BlockEntityTypes.CHISELED_BOOKSHELF),
		SPAWNERS("Spawners and vaults", Colors.RED_VIVID, BlockEntityTypes.MOB_SPAWNER, BlockEntityTypes.TRIAL_SPAWNER, BlockEntityTypes.VAULT),

		/** Whatever fits nowhere else, so that nothing is ever missing: signs, banners, beacons and so on. */
		OTHER("Other", Colors.GRAY_LIGHT);

		override val key = name.lowercase()
	}

	private val byType: Map<BlockEntityType<*>, Target> = Target.entries.flatMap { target -> target.types.map { it to target } }.toMap()

	/** One block, or both halves of a double chest. */
	private class Found(val target: Target, val name: String, val box: AABB, val block: BlockEntity, val otherHalf: BlockEntity?) {
		val center: Vec3 = box.center
		val isGone get() = block.isRemoved || otherHalf?.isRemoved == true
	}

	/** From near to far. */
	private var found = emptyList<Found>()
	private var foundIn: ClientLevel? = null
	private var foundAt = 0L

	fun onLeaveWorld() {
		found = emptyList()
		foundIn = null
	}

	fun classify(block: BlockEntity): Target = byType[block.type] ?: Target.OTHER

	override fun draw(frame: FrameContext): Int {
		val cameraPos = frame.camera.position()
		val now = System.nanoTime()
		// Also right away when one is broken, or half of a double chest.
		val wait = if (isChosen(Target.MACHINES)) PISTON_NANOS else SEARCH_NANOS
		if (foundIn !== frame.level || now - foundAt > wait || found.any { it.isGone }) {
			found = search(frame.level, cameraPos)
			foundIn = frame.level
			foundAt = now
		}
		var drawn = 0
		for (one in found) {
			val target = one.target
			val distance = one.center.distanceTo(cameraPos)
			val hasBox = target in targets && distance <= range
			val hasTracer = target in tracerTargets && distance <= tracerRange
			val hasLabel = target in labelTargets && distance <= range
			if (!hasBox && !hasTracer && !hasLabel) continue

			drawn++
			if (hasBox) Draw.opening(one.box, Draw.faded(target.color, strength(distance)), openness(distance), throughWalls = throughWalls)
			if (hasTracer) Draw.tracer(frame, one.center, Draw.faded(target.color, tracerStrength(distance)))
			if (hasLabel) {
				val top = Vec3(one.center.x, one.box.maxY, one.center.z)
				Draw.label("${one.name} ${"%.1f".format(distance)} m", top, Draw.faded(Colors.GRAY_LIGHT, strength(distance)), labelScale(distance), throughWalls)
			}
		}
		return drawn
	}

	private fun isChosen(target: Target) = target in targets || target in tracerTargets || target in labelTargets

	/** The nearest of what is switched on. */
	private fun search(level: ClientLevel, from: Vec3): List<Found> {
		val chunks = level.chunkSource
		val middleX = SectionPos.blockToSectionCoord(from.x)
		val middleZ = SectionPos.blockToSectionCoord(from.z)
		// The game keeps a square of chunks, and never more than this.
		val loaded = sqrt(chunks.maxChunksCount.toDouble()).toInt() / 2 + 1
		val radius = (max(range, tracerRange) / 16 + 1).coerceAtMost(loaded)

		val all = ArrayList<Pair<Found, Double>>()
		for (x in middleX - radius..middleX + radius) for (z in middleZ - radius..middleZ + radius) {
			val chunk = chunks.getChunk(x, z, ChunkStatus.FULL, false) ?: continue
			for (block in chunk.blockEntities.values) {
				val target = classify(block)
				val hasBox = target in targets || target in labelTargets
				val hasTracer = target in tracerTargets
				if ((!hasBox && !hasTracer) || block.isRemoved) continue
				val one = find(level, block, target) ?: continue
				val distance = one.center.distanceTo(from)
				if ((hasBox && distance <= range) || (hasTracer && distance <= tracerRange)) all += one to distance
			}
		}
		return all.sortedBy { it.second }.take(MOST).map { it.first }
	}

	/** Null for the right half of a double chest, because the left half is there for both. */
	private fun find(level: ClientLevel, block: BlockEntity, target: Target): Found? {
		val state = block.blockState
		val other = otherHalf(level, block)
		if (other != null && state.getValue(ChestBlock.TYPE) == ChestType.RIGHT) return null
		val own = shape(level, block)
		return Found(target, state.block.name.string, (if (other == null) own else own.minmax(shape(level, other))).inflate(GAP), block, other)
	}

	/** Null for a single chest, for anything else, and when the other half is in a chunk that is not there. */
	private fun otherHalf(level: ClientLevel, block: BlockEntity): BlockEntity? {
		val state = block.blockState
		if (state.block !is ChestBlock || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return null
		val pos: BlockPos = ChestBlock.getConnectedBlockPos(block.blockPos, state)
		val other = level.getBlockEntity(pos) ?: return null
		val otherState = other.blockState
		val belongs = otherState.block is ChestBlock && otherState.getValue(ChestBlock.TYPE) == state.getValue(ChestBlock.TYPE).opposite &&
			ChestBlock.getConnectedBlockPos(pos, otherState) == block.blockPos
		return if (belongs && !other.isRemoved) other else null
	}

	/** As large as the block looks, in the world. */
	private fun shape(level: ClientLevel, block: BlockEntity): AABB {
		val shape = block.blockState.getShape(level, block.blockPos)
		return if (shape.isEmpty) AABB(block.blockPos) else shape.bounds().move(block.blockPos)
	}

	private const val SEARCH_NANOS = 250_000_000L

	/** One tick, because a piston only moves for a few. */
	private const val PISTON_NANOS = 50_000_000L

	/** Keeps a box out of the faces of its block. */
	private const val GAP = 0.002
}
