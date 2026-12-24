package net.jerryxf.wisp.test

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.flight.ElytraHud
import net.jerryxf.wisp.client.health.ServerHealth
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.hud.HudLayout
import net.jerryxf.wisp.client.hud.HudPart
import net.jerryxf.wisp.client.hud.LayoutScreen
import net.jerryxf.wisp.client.menu.WispScreen
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.SettingsFile
import net.minecraft.client.gui.navigation.ScreenRectangle
import kotlin.math.abs

/** Moves the parts of the display with the mouse, the way a player does. */
class LayoutGameTest : FabricClientGameTest {
	override fun runTest(context: ClientGameTestContext) {
		if (!isSelected("layout")) return
		context.onClient {
			MasterSwitch.mode = MasterSwitch.Mode.AUTO
			ElytraHud.enabled = true
			ServerHealth.enabled = true
			HudLayout.parts.forEach(HudPart::reset)
		}
		context.worldBuilder().create().use { world ->
			world.connection.waitForChunksRender()
			world.server.runCommand("time set noon")
			context.waitTicks(60)
			context.onClient { it.options.guiScale().set(2) }
			context.input.resizeWindow(1600, 1000)
			context.setScreen { WispScreen(null) }
			context.liveScreenshot("wisp-menu-layout-button")
			context.click("Edit layout")
			context.waitForScreen(LayoutScreen::class.java)
			context.liveScreenshot("wisp-layout")

			// --- the numbers make room for the offhand slot -----------------------------------------
			val home = context.place(ElytraHud.numbersPart)
			world.server.runCommand("item replace entity @p weapon.offhand with minecraft:firework_rocket 16")
			context.waitTicks(5)
			context.liveScreenshot("wisp-layout-offhand")
			check(context.place(ElytraHud.numbersPart).let { it.top() == home.top() - 23 && it.left() == home.left() }) { "the numbers cover the offhand slot" }

			// --- to the bottom right, where it sticks to the edges and lines up with them -----------
			val line = ServerHealth.linePart
			context.drag(line, 798 - context.place(line).width(), 490)
			check(context.place(line).let { 800 - it.right() == 4 && 500 - it.bottom() == 4 }) { "it should stick 4 pixels from the corner: ${context.place(line)}" }

			// --- the numbers as far left of the crosshair as the angle is right of it ----------------
			val numbers = ElytraHud.numbersPart
			val angle = ElytraHud.anglePart
			context.drag(numbers, 100, 100)
			check(context.place(numbers).let { abs(it.left() - 100) <= 3 && abs(it.top() - 100) <= 3 }) { "it did not follow the mouse: ${context.place(numbers)}" }
			context.drag(numbers, 800 - context.place(angle).left() - context.place(numbers).width() + 2, 219)
			check(context.place(numbers).right() == 800 - context.place(angle).left()) { "it should stick as far from the middle as the other: ${context.place(numbers)}, ${context.place(angle)}" }

			// --- the instruction with the arrow keys ------------------------------------------------
			val plate = ElytraHud.instructionPart
			context.drag(plate, context.place(plate).left(), 390)
			val before = context.place(plate)
			context.input.pressKey(InputConstants.KEY_DOWN)
			context.input.pressKey(InputConstants.KEY_RIGHT)
			context.waitTick()
			check(context.place(plate).let { it.top() == before.top() + 1 && it.left() == before.left() + 1 }) { "the arrow keys should move it by 1: $before, ${context.place(plate)}" }
			context.liveScreenshot("wisp-layout-moved")

			// --- the same share of the screen in another window and at another GUI scale -------------
			// Close to the crosshair, where it is the distance to that which counts.
			context.drag(numbers, 290, 219)
			val large = context.place(numbers)
			context.onClient { it.options.guiScale().set(4) }
			context.input.resizeWindow(1600, 1000)
			context.waitTicks(2)
			val scaled = context.place(numbers)
			check(abs(scaled.right() * 2 - large.right()) <= 2 && abs((scaled.top() + scaled.height() / 2) * 2 - (large.top() + large.height() / 2)) <= 2) { "at twice the GUI scale: $large, $scaled" }
			context.liveScreenshot("wisp-layout-scale-4")
			context.onClient { it.options.guiScale().set(2) }
			context.input.resizeWindow(1600, 1000)
			context.waitTicks(2)
			check(context.place(numbers) == large) { "it did not come back to the same place: $large, ${context.place(numbers)}" }

			// --- saved, read back, and one put back with the right mouse button ---------------------
			context.click("Done")
			context.waitForScreen(WispScreen::class.java)
			context.setScreen { null }
			context.waitTicks(5)
			context.liveScreenshot("wisp-layout-in-game")
			context.onClient {
				HudLayout.parts.forEach(HudPart::reset)
				SettingsFile.load()
			}
			check(context.place(numbers) == large && HudLayout.parts.count { it.isMoved } == 3) { "the layout did not load back" }
			context.onClient { it.player!!.connection.sendCommand("wisp layout") }
			context.waitForScreen(LayoutScreen::class.java)
			context.point(line)
			context.input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT)
			context.waitTick()
			check(!line.isMoved && context.place(line).left() == 159) { "a right-click should put it back" }
			context.click("Reset all")
			check(HudLayout.parts.none { it.isMoved }) { "something is still moved" }

			// --- only what is switched on ----------------------------------------------------------
			context.onClient { ElytraHud.enabled = false }
			context.setScreen { LayoutScreen(null) }
			context.liveScreenshot("wisp-layout-no-elytra")
			context.setScreen { null }
			context.onClient {
				ElytraHud.enabled = true
				it.options.guiScale().set(0)
			}
			context.input.resizeWindow(854, 480)
			context.setScreen { LayoutScreen(null) }
			context.liveScreenshot("wisp-layout-small")
			context.setScreen { null }
			check(GuardedElement.failures.isEmpty()) { "could not be drawn: ${GuardedElement.failures}" }
		}
		Wisp.logger.info("Wisp layout gametest passed")
	}

	private fun ClientGameTestContext.place(part: HudPart): ScreenRectangle =
		fromClient { part.place(it.window.guiScaledWidth, it.window.guiScaledHeight) }

	/** Puts the mouse on the middle of the part. */
	private fun ClientGameTestContext.point(part: HudPart) = place(part).let { pointAt(it.left() + it.width() / 2, it.top() + it.height() / 2) }

	private fun ClientGameTestContext.pointAt(x: Int, y: Int) {
		val scale = fromClient { it.window.screenWidth.toDouble() / it.window.guiScaledWidth }
		input.setCursorPos(x * scale, y * scale)
		waitTick()
	}

	/** Drags the part so that its corner comes to this place, or near it when it sticks to something. */
	private fun ClientGameTestContext.drag(part: HudPart, left: Int, top: Int) {
		val start = place(part)
		point(part)
		input.holdMouse(InputConstants.MOUSE_BUTTON_LEFT)
		waitTick()
		pointAt((start.left() + left) / 2 + start.width() / 2, (start.top() + top) / 2 + start.height() / 2)
		pointAt(left + start.width() / 2, top + start.height() / 2)
		input.releaseMouse(InputConstants.MOUSE_BUTTON_LEFT)
		waitTick()
	}
}
