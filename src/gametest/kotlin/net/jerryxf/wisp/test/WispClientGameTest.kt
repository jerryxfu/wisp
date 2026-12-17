package net.jerryxf.wisp.test

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.net.PacketAction
import net.jerryxf.wisp.client.net.PacketDelay
import net.jerryxf.wisp.client.net.PacketDescriber
import net.jerryxf.wisp.client.net.PacketFilter
import net.jerryxf.wisp.client.net.PacketLog
import net.jerryxf.wisp.client.render.BlockMarks
import net.jerryxf.wisp.client.render.EntityEsp
import net.jerryxf.wisp.client.render.WorldRender
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import java.nio.file.Files
import java.nio.file.Path

/**
 * End-to-end check against a real client in a throwaway singleplayer world.
 *
 * Run with `./gradlew runClientGameTest`. This code runs on its own thread; anything that touches
 * game state has to go through `runOnClient` / `computeOnClient`.
 */
class WispClientGameTest : FabricClientGameTest {
	override fun runTest(context: ClientGameTestContext) {
		context.worldBuilder().create().use { world ->
			val connection = world.connection
			connection.waitForChunksRender()

			// --- packet tap: joining a world alone produces traffic in both directions ---------
			val seen = PacketLog.stats().map { it.first }
			check(seen.any { it.startsWith("clientbound/") }) { "no clientbound packets recorded: $seen" }
			check(seen.any { it.startsWith("serverbound/") }) { "no serverbound packets recorded: $seen" }
			check("clientbound/minecraft:login" in seen) { "play login packet missing: $seen" }
			val sample = PacketLog.tail(1).single()
			Wisp.logger.info("describe sample: {} {}", sample.summary(), PacketDescriber.describe(sample.packet))

			// --- world rendering ---------------------------------------------------------------
			world.server.runCommand("difficulty easy")
			world.server.runCommand("time set noon")
			world.server.runCommand("execute as @p at @s run summon minecraft:husk ^-2 ^ ^6 {NoAI:1b}")
			world.server.runCommand("execute as @p at @s run summon minecraft:cow ^2 ^ ^6 {NoAI:1b}")
			world.server.runCommand("execute as @p at @s run summon minecraft:item ^ ^1 ^4 {Item:{id:\"minecraft:diamond\"},PickupDelay:32767,NoGravity:1b}")
			context.waitTicks(20)

			context.onClient { client ->
				EntityEsp.enabled = true
				EntityEsp.tracers = true
				EntityEsp.labels = true
				EntityEsp.targets.addAll(EntityEsp.Target.entries)
				val feet = client.player!!.blockPosition()
				BlockMarks.toggle(feet.offset(0, -1, 3))
				BlockMarks.toggle(feet.offset(1, 0, 5))
			}
			val framesBefore = WorldRender.frames
			context.waitTicks(10)
			check(WorldRender.frames > framesBefore) { "frame hook is not firing" }
			check(EntityEsp.lastDrawn >= 3) { "expected husk, cow and item to be highlighted, got ${EntityEsp.lastDrawn}" }
			context.liveScreenshot("wisp-esp")

			// --- delay: packets are held, released in order, and the connection survives -------
			context.onClient {
				PacketLog.reset()
				PacketDelay.outboundMs = 250
				PacketDelay.inboundMs = 250
			}
			context.waitTicks(40)
			val delayed = PacketLog.tail(PacketLog.CAPACITY)
			check(delayed.any { it.action == PacketAction.DELAYED && it.id.startsWith("serverbound/") }) { "nothing outbound was delayed" }
			check(delayed.any { it.action == PacketAction.DELAYED && it.id.startsWith("clientbound/") }) { "nothing inbound was delayed" }
			check(context.fromClient { it.connection?.connection?.isConnected == true }) { "disconnected while delaying" }

			context.onClient {
				PacketDelay.outboundMs = 0
				PacketDelay.inboundMs = 0
			}
			context.waitTicks(20)
			check(PacketDelay.heldOutbound == 0 && PacketDelay.heldInbound == 0) { "queue did not drain" }
			check(context.fromClient { it.connection?.connection?.isConnected == true }) { "disconnected after delaying" }

			// The world still advances for the client once the delay is gone.
			val before = context.fromClient { it.level!!.gameTime }
			context.waitTicks(20)
			val after = context.fromClient { it.level!!.gameTime }
			check(after > before) { "client world time is stuck at $before" }

			// --- drop: a dropped packet type is logged as dropped and never reaches the client --
			context.onClient {
				PacketLog.reset()
				PacketFilter.drop += "clientbound/minecraft:set_time"
			}
			world.server.runCommand("time set 1000")
			context.waitTicks(30)
			val timeEntries = PacketLog.tail(PacketLog.CAPACITY).filter { it.id == "clientbound/minecraft:set_time" }
			check(timeEntries.isNotEmpty() && timeEntries.all { it.action == PacketAction.DROPPED }) { "set_time was not dropped: ${timeEntries.map { it.summary() }}" }

			context.onClient {
				PacketFilter.clear()
				EntityEsp.enabled = false
				BlockMarks.clear()
			}
			Wisp.logger.info("Wisp client gametest passed")
		}
	}
}

// The Java signatures are generic over the exception type, which Kotlin cannot infer from a lambda.
private fun ClientGameTestContext.onClient(action: (Minecraft) -> Unit) =
	runOnClient<RuntimeException> { action(it) }

private fun <T> ClientGameTestContext.fromClient(function: (Minecraft) -> T): T =
	computeOnClient<T, RuntimeException> { function(it) }

/**
 * Saves the last frame the game drew on its own.
 *
 * `takeScreenshot` from the gametest API renders an extra frame by calling the renderer directly,
 * outside the scope in which vanilla collects per-frame gizmos, so nothing drawn with gizmos
 * (Wisp's shapes, vanilla's F3 debug renderers) shows up in it.
 */
private fun ClientGameTestContext.liveScreenshot(name: String): Path {
	val file = fromClient { client ->
		val file = client.gameDirectory.toPath().resolve("screenshots").resolve("$name.png")
		Files.createDirectories(file.parent)
		Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget()) { image -> image.use { it.writeToFile(file) } }
		file
	}
	// The pixels are read back from the GPU asynchronously.
	waitFor({ Files.exists(file) }, 100)
	return file
}
