package net.jerryxf.wisp.test

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.render.WorldRender
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.speedrun.EyeZoom
import kotlin.math.abs

/** Eye zoom, in a normal world because a flat one has nothing to draw. */
class SpeedrunGameTest : FabricClientGameTest {
	override fun runTest(context: ClientGameTestContext) {
		if (!isSelected("speedrun")) return
		context.onClient {
			MasterSwitch.mode = MasterSwitch.Mode.AUTO
			it.options.guiScale().set(2)
			it.options.enableVsync().set(false)
			it.options.framerateLimit().set(260)
			it.options.renderDistance().set(12)
		}
		context.input.resizeWindow(1280, 800)
		context.worldBuilder().setUseConsistentSettings(false).create().use { world ->
			// Waiting for all chunks never ends here: some are hidden and are not drawn at all.
			context.waitTicks(100)
			world.server.runCommand("time set noon")
			world.server.runCommand("gamemode creative @a")
			world.server.runCommand("execute as @p at @s run tp @s ~ ~25 ~ 0 -20")
			context.onClient { it.player!!.abilities.flying = true }
			context.waitTicks(40)
			val normal = context.framesPerSecond()
			context.throwEye(world.server::runCommand)
			context.liveScreenshot("wisp-eye-normal")

			context.input.holdKey(InputConstants.KEY_Z)
			context.waitTicks(3)
			check(context.fromClient { EyeZoom.isActive }) { "the key does not zoom" }
			context.liveScreenshot("wisp-eye-zoom")
			val zoomed = context.framesPerSecond()

			// The mouse is slow, and one pixel is the angle it should be.
			// The game ignores the first movement there is.
			context.input.moveCursor(1.0, 0.0)
			context.waitTicks(2)
			val before = context.fromClient { it.player!!.yRot }
			context.input.moveCursor(100.0, 0.0)
			context.waitTicks(2)
			val turned = context.fromClient { it.player!!.yRot } - before
			Wisp.logger.info("Eye zoom: {} frames per second, {} without. 100 mouse steps turn {} degrees, a pixel is {}", zoomed, normal, turned, EyeZoom.degreesPerPixel)
			check(turned != 0f && abs(turned) < 1) { "the mouse turned $turned degrees" }

			// The window can change meanwhile, and everything is normal afterwards.
			context.input.resizeWindow(1000, 700)
			context.waitTicks(5)
			context.liveScreenshot("wisp-eye-zoom-resized")
			context.input.releaseKey(InputConstants.KEY_Z)
			context.waitTicks(5)
			context.onClient {
				val main = it.gameRenderer.mainRenderTarget()
				check(!EyeZoom.isActive && main.width == it.window.width && main.height == it.window.height) { "the picture is ${main.width} x ${main.height}" }
			}
			context.liveScreenshot("wisp-eye-after")
			check(GuardedElement.failures.isEmpty()) { "failed: ${GuardedElement.failures}" }
		}
		Wisp.logger.info("Wisp speedrun gametest passed")
	}

	/** In front of the player, a little to the side of the crosshair. It floats for four seconds. */
	private fun ClientGameTestContext.throwEye(run: (String) -> Unit) {
		run("execute as @p at @s anchored eyes positioned ^0.02 ^ ^14 run summon minecraft:eye_of_ender ~ ~-0.25 ~")
		waitTicks(5)
	}

	private fun ClientGameTestContext.framesPerSecond(): Int {
		val frames = WorldRender.frames
		val start = System.nanoTime()
		waitTicks(40)
		return ((WorldRender.frames - frames) / ((System.nanoTime() - start) / 1e9)).toInt()
	}
}
