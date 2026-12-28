package net.jerryxf.wisp.test

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.notes.Notes
import net.jerryxf.wisp.client.render.BlockMarks
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.speedrun.EyeAngle
import net.jerryxf.wisp.client.speedrun.EyeThrows
import net.jerryxf.wisp.client.speedrun.EyeZoom
import net.jerryxf.wisp.client.speedrun.StrongholdFinder
import net.minecraft.core.BlockPos
import net.minecraft.tags.StructureTags
import net.minecraft.world.entity.projectile.EyeOfEnder
import net.minecraft.world.phys.Vec3
import java.util.Random
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The stronghold calculator: the maths with worlds that are made up, and then the way a player does it, with a real stronghold. */
class StrongholdGameTest : FabricClientGameTest {
	private val received = CopyOnWriteArrayList<String>()

	override fun runTest(context: ClientGameTestContext) {
		if (!isSelected("stronghold")) return
		// The percentages have to be honest: of all places that get 70%, 70% should be right.
		simulate(eyes = 1, deviation = 0.008)
		simulate(eyes = 2, deviation = 0.008)
		simulate(eyes = 2, deviation = 0.1)
		check(StrongholdFinder.find(listOf(EyeAngle(0.0, 0.0, 0.0, 0.008), EyeAngle(100.0, 0.0, 170.0, 0.008))).isEmpty()) { "eyes that go apart have no stronghold" }

		ServerMessageEvents.CHAT_MESSAGE.register { message, _, _ -> received += message.signedContent() }
		context.onClient {
			MasterSwitch.mode = MasterSwitch.Mode.AUTO
			it.options.guiScale().set(2)
		}
		context.input.resizeWindow(1280, 800)
		context.worldBuilder().setUseConsistentSettings(false).create().use { world ->
			context.waitTicks(60)
			world.server.runCommand("gamemode spectator @a")
			world.server.runCommand("time set noon")
			world.server.runCommand("execute as @p at @s run tp @s ~0.3 200 ~0.7")
			context.waitTicks(20)
			val target = nearest(context, world)

			// F3 + C is for other things too.
			context.copyLocation()
			check(EyeThrows.count == 0) { "measured without an eye" }

			throwAndMeasure(context, world, target, zoomed = true)
			context.liveScreenshot("wisp-stronghold-measured")
			context.command("eye calculate")
			context.waitTicks(3)
			context.liveScreenshot("wisp-stronghold-one")

			// To the side, as seen from the stronghold.
			val (x, z) = context.fromClient { it.player!!.x to it.player!!.z }
			val away = hypot(target.x - x, target.z - z)
			world.server.runCommand("tp @p ${x + (target.z - z) / away * 200} 200 ${z - (target.x - x) / away * 200}")
			context.waitTicks(40)
			throwAndMeasure(context, world, target, zoomed = true)
			context.command("eye calculate")
			context.waitTicks(3)
			context.liveScreenshot("wisp-stronghold-two")
			val best = context.fromClient { EyeThrows.best }!!
			check(best.chunkX == target.x shr 4 && best.chunkZ == target.z shr 4 && best.chance > 0.9) { "found ${best.chunkX} ${best.chunkZ} with ${best.chance}, it is at ${target.x shr 4} ${target.z shr 4}" }

			// --- what the links do --------------------------------------------------------------
			val number = context.fromClient { EyeThrows.lastFirst }
			context.command("eye mark $number")
			context.command("eye save $number")
			context.command("eye send $number")
			context.waitTicks(10)
			check(context.fromClient { BlockMarks.count == 1 && Notes.here.last().place!!.pos.let { it.x == best.x && it.z == best.z } }) { "not marked or saved" }
			check(received.single().startsWith("Stronghold: ${best.x} ${best.z} (Nether ")) { "sent: $received" }

			// --- undo, a friend's text and something else on the clipboard ----------------------
			context.command("eye undo")
			check(EyeThrows.count == 1) { "not undone" }
			context.onClient {
				check(EyeThrows.paste("hello") != null && EyeThrows.count == 1) { "that is no location" }
				val far = target.x + 900.0 to target.z - 700.0
				val yaw = StrongholdFinder.bearing(far.first, far.second, target.x shr 4, target.z shr 4)
				check(EyeThrows.paste("/execute in minecraft:overworld run tp @s %.2f 70.00 %.2f %.2f -31.50".format(java.util.Locale.ROOT, far.first, far.second, yaw)) == null) { "a friend's text was refused" }
				EyeThrows.calculate()
				val spot = EyeThrows.best!!
				check(spot.chunkX == target.x shr 4 && spot.chunkZ == target.z shr 4) { "with a friend: ${spot.chunkX} ${spot.chunkZ}" }
			}
			context.command("eye clear")

			// --- without the zoom -----------------------------------------------------------------
			throwAndMeasure(context, world, target, zoomed = false)
			check(GuardedElement.failures.isEmpty()) { "failed: ${GuardedElement.failures}" }
		}
		check(EyeThrows.count == 0) { "eyes of another world are left" }
		Wisp.logger.info("Wisp stronghold gametest passed")
	}

	/** Where the game says the eye goes. */
	private fun nearest(context: ClientGameTestContext, world: TestSingleplayerContext): BlockPos {
		val found = AtomicReference<BlockPos>()
		world.server.runOnServer<RuntimeException> { server ->
			val player = server.playerList.players[0]
			found.set(player.level().findNearestMapStructure(StructureTags.EYE_OF_ENDER_LOCATED, player.blockPosition(), 100, false))
		}
		context.waitTick()
		return found.get()
	}

	/** As the item does it. The player then looks three pixels too far to the left, and the arrow key makes up for that. */
	private fun throwAndMeasure(context: ClientGameTestContext, world: TestSingleplayerContext, target: BlockPos, zoomed: Boolean) {
		val before = context.fromClient { EyeThrows.count }
		world.server.runOnServer<RuntimeException> { server ->
			val player = server.playerList.players[0]
			val eye = EyeOfEnder(player.level(), player.x, player.getY(0.5), player.z)
			eye.signalTo(Vec3.atLowerCornerOf(target))
			player.level().addFreshEntity(eye)
		}
		context.waitTicks(45)
		context.onClient { client ->
			val player = client.player!!
			val eye = client.level!!.entitiesForRendering().first { it is EyeOfEnder }
			val seen = Math.toDegrees(kotlin.math.atan2(-(eye.x - player.x), eye.z - player.z))
			val expected = StrongholdFinder.bearing(player.x, player.z, target.x shr 4, target.z shr 4)
			Wisp.logger.info("Stronghold: the eye is at {} degrees, the stronghold at {}", seen, expected)
			check(abs(seen - expected) < 0.01) { "the eye is seen at $seen, the stronghold is at $expected" }
			player.yRot = (seen - if (zoomed) 3 * EyeZoom.degreesPerPixel else 0.0).toFloat()
			player.xRot = -Math.toDegrees(kotlin.math.atan2(eye.y + 0.125 - player.eyeY, hypot(eye.x - player.x, eye.z - player.z))).toFloat()
		}
		context.waitTicks(2)
		if (zoomed) {
			context.input.holdKey(InputConstants.KEY_Z)
			context.waitTicks(3)
			context.input.pressKey(InputConstants.KEY_RIGHT)
			context.waitTicks(2)
		}
		context.copyLocation()
		check(context.fromClient { EyeThrows.count } == before + 1) { "it was not measured" }
		if (!zoomed) return
		// The line can also be moved after it.
		context.input.pressKey(InputConstants.KEY_RIGHT)
		context.input.pressKey(InputConstants.KEY_RIGHT)
		context.waitTicks(2)
		check(context.fromClient { EyeZoom.line } == 3) { "the line is at ${EyeZoom.line}" }
		context.liveScreenshot("wisp-stronghold-zoom")
		context.input.releaseKey(InputConstants.KEY_Z)
		context.waitTicks(3)
	}

	private fun ClientGameTestContext.copyLocation() {
		input.holdKey(InputConstants.KEY_F3)
		input.pressKey(InputConstants.KEY_C)
		input.releaseKey(InputConstants.KEY_F3)
		waitTicks(2)
	}

	private fun ClientGameTestContext.command(text: String) {
		onClient { it.player!!.connection.sendCommand("wisp $text") }
		waitTicks(2)
	}

	/** Makes worlds the way the game does, throws eyes in them, and compares how often the likeliest place is right with how likely it was said to be. */
	private fun simulate(eyes: Int, deviation: Double) {
		val random = Random(42)
		var right = 0
		var promised = 0.0
		var none = 0
		var slowest = 0L
		repeat(WORLDS) {
			val strongholds = strongholds(random)
			val angle = random.nextDouble() * 2 * PI
			val away = random.nextDouble() * 2500
			var x = cos(angle) * away
			var z = sin(angle) * away
			val goal = strongholds.minBy { (chunkX, chunkZ) -> hypot(chunkX * 16 - x, chunkZ * 16 - z) }
			val thrown = (0 until eyes).map {
				val yaw = StrongholdFinder.bearing(x, z, goal.first, goal.second)
				EyeAngle(x, z, yaw + random.nextGaussian() * deviation, deviation).also {
					// Then 200 blocks to the side.
					x += cos(Math.toRadians(yaw)) * 200
					z += sin(Math.toRadians(yaw)) * 200
				}
			}
			val start = System.nanoTime()
			val best = StrongholdFinder.find(thrown).firstOrNull()
			slowest = maxOf(slowest, System.nanoTime() - start)
			if (best == null) none++ else {
				promised += best.chance
				if (best.chunkX == goal.first && best.chunkZ == goal.second) right++
			}
		}
		val hit = right.toDouble() / WORLDS
		val said = promised / WORLDS
		Wisp.logger.info("Stronghold: {} eye(s), {} degrees off: right in {}, said {}, nothing found in {} of {}, slowest {} ms", eyes, deviation, "%.3f".format(hit), "%.3f".format(said), none, WORLDS, slowest / 1_000_000)
		check(none == 0) { "nothing found in $none worlds" }
		check(abs(hit - said) < 0.1) { "right in $hit, but it said $said" }
	}

	private fun strongholds(random: Random): List<Pair<Int, Int>> {
		val all = ArrayList<Pair<Int, Int>>()
		var spread = 3
		var circle = 0
		var position = 0
		var angle = random.nextDouble() * PI * 2
		for (index in 0 until 128) {
			val distance = 128 + 192 * circle + (random.nextDouble() - 0.5) * 80
			all += (cos(angle) * distance).roundToInt() + random.nextInt(15) - 7 to (sin(angle) * distance).roundToInt() + random.nextInt(15) - 7
			angle += PI * 2 / spread
			if (++position == spread) {
				circle++
				position = 0
				spread = min(spread + 2 * spread / (circle + 1), 128 - index)
				angle += random.nextDouble() * PI * 2
			}
		}
		return all
	}

	private companion object {
		const val WORLDS = 400
	}
}
