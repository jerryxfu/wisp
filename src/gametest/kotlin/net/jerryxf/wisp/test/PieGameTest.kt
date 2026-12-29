package net.jerryxf.wisp.test

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.speedrun.PieDisplay

/** The pie chart: spawners in one direction, nothing in the others. */
class PieGameTest : FabricClientGameTest {
	override fun runTest(context: ClientGameTestContext) {
		if (!isSelected("pie")) return
		context.onClient {
			MasterSwitch.mode = MasterSwitch.Mode.AUTO
			it.options.guiScale().set(2)
		}
		context.input.resizeWindow(1280, 800)
		context.worldBuilder().create().use { world ->
			world.connection.waitForChunksRender()
			val run = world.server::runCommand
			run("time set noon")
			run("gamemode creative @a")
			run("tp @a 8 -60 8 0 0")
			context.waitTicks(10)
			// A portal room's worth, in another chunk to the south.
			run("fill 6 -60 40 10 -58 40 minecraft:spawner")
			run("summon minecraft:cow 8 -60 30 {NoAI:1b}")
			context.waitTicks(40)
			check(context.fromClient { PieDisplay.blockEntities } == null) { "it measures without being shown" }

			context.input.holdKey(InputConstants.KEY_Z)
			val there = context.look(0f)
			context.liveScreenshot("wisp-pie-there")
			val seen = context.fromClient { it.levelExtractor.renderedEntityCount }
			val beside = context.look(90f)
			context.liveScreenshot("wisp-pie-beside")
			val again = context.look(0f)
			val opposite = context.look(180f)
			// What a portal room has.
			run("fill 6 -60 40 10 -58 40 minecraft:air")
			run("setblock 8 -60 40 minecraft:spawner")
			val single = (1..3).map { context.look(0f) to context.look(if (it % 2 == 0) 90f else 180f) }
			Wisp.logger.info("Pie: {}% towards the spawners, {}% beside, {}% again, {}% behind, {} entities. A single spawner, there, behind or beside: {}", there, beside, again, opposite, seen, single)
			check(minOf(there, again) > 2 * maxOf(beside, opposite)) { "it does not show where they are" }
			check(single.all { (at, away) -> at > 1.5 * away }) { "a single spawner cannot be seen: $single" }
			check(seen >= 1 && context.fromClient { it.levelExtractor.renderedEntityCount } == 0) { "entities in view: $seen, then ${context.fromClient { it.levelExtractor.renderedEntityCount }}" }
			context.input.releaseKey(InputConstants.KEY_Z)
			context.waitTicks(3)
			check(context.fromClient { PieDisplay.blockEntities } == null) { "it still measures after the zoom" }

			context.onClient { PieDisplay.always = true }
			context.look(0f)
			context.liveScreenshot("wisp-pie-always")
			check(context.fromClient { PieDisplay.blockEntities } != null) { "not without the zoom" }
			context.onClient { PieDisplay.always = false }
			check(GuardedElement.failures.isEmpty()) { "failed: ${GuardedElement.failures}" }
		}
		Wisp.logger.info("Wisp pie gametest passed")
	}

	/** Turns, waits until the numbers have followed, and returns the average for a while. */
	private fun ClientGameTestContext.look(yaw: Float): Double {
		onClient { it.player!!.yRot = yaw }
		waitTicks(30)
		return (1..20).map {
			waitTick()
			fromClient { PieDisplay.blockEntities } ?: error("nothing is measured")
		}.average()
	}
}
