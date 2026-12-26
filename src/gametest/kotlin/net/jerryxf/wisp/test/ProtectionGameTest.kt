package net.jerryxf.wisp.test

import com.mojang.authlib.GameProfile
import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.health.ServerHealth
import net.jerryxf.wisp.client.hud.Alerts
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.menu.ProtectionPanel
import net.jerryxf.wisp.client.menu.WispScreen
import net.jerryxf.wisp.client.protect.CrashProtection
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.SettingsFile
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.client.player.RemotePlayer
import net.minecraft.world.entity.decoration.ArmorStand
import java.util.UUID

/** Far too many entities and particles at once. */
class ProtectionGameTest : FabricClientGameTest {
	override fun runTest(context: ClientGameTestContext) {
		if (!isSelected("protection")) return
		context.onClient {
			MasterSwitch.mode = MasterSwitch.Mode.AUTO
			ServerHealth.enabled = true
			CrashProtection.enabled = true
			CrashProtection.maxEntities = 1000
			it.options.guiScale().set(2)
		}
		context.input.resizeWindow(1280, 800)
		context.worldBuilder().create().use { world ->
			world.connection.waitForChunksRender()
			world.server.runCommand("time set noon")
			context.waitTicks(20)
			check(context.fromClient { CrashProtection.hiddenEntities == 0 && Alerts.count == 0 }) { "nothing is wrong yet" }

			// --- entities -----------------------------------------------------------------------
			world.server.runOnServer<RuntimeException> { server ->
				val level = server.overworld()
				val player = server.playerList.players[0]
				for (index in 0 until 3000) {
					val stand = ArmorStand(level, player.x - 15 + index % 30, player.y, player.z + 3 + index / 30 % 25)
					stand.isNoGravity = true
					level.addFreshEntity(stand)
				}
			}
			context.waitFor({ CrashProtection.totalEntities > 3000 }, 200)
			// Further away than all of those, but a player.
			val far = context.fromClient { client ->
				RemotePlayer(client.level!!, GameProfile(UUID.randomUUID(), "Far")).also {
					it.id = -1234
					it.setPos(client.player!!.position().add(0.0, 0.0, 45.0))
					client.level!!.addEntity(it)
				}
			}
			context.waitTicks(40)
			context.onClient { client ->
				val drawn = CrashProtection.entitiesToDraw(client.level!!).toList()
				check(drawn.size == 1000 && CrashProtection.hiddenEntities == CrashProtection.totalEntities - 1000) { "${drawn.size} drawn, ${CrashProtection.hiddenEntities} hidden" }
				check(far in drawn && client.player!! in drawn) { "players should always be drawn" }
				val eye = client.player!!.position()
				val furthest = drawn.filter { it is ArmorStand }.maxOf { it.distanceToSqr(eye) }
				val hidden = client.level!!.entitiesForRendering().filter { it !in drawn.toSet() }
				check(hidden.all { it.distanceToSqr(eye) >= furthest - 0.01 }) { "something near was hidden for something further away" }
				check(client.levelExtractor.entityStatistics()!!.substringAfter("E: ").substringBefore('/').toInt() <= 1000) { "the game drew ${client.levelExtractor.entityStatistics()}" }
			}
			check(context.fromClient { Alerts.count } == 1) { "there should be one alert" }

			// The second level: what is hidden does not tick, and what is drawn does.
			fun ages() = context.fromClient { client ->
				val drawn = CrashProtection.entitiesToDraw(client.level!!).toSet()
				val stands = client.level!!.entitiesForRendering().filter { it is ArmorStand }
				stands.first { it in drawn }.let { it to it.tickCount } to stands.first { it !in drawn }.let { it to it.tickCount }
			}
			val (near, away) = ages()
			context.waitTicks(20)
			context.onClient {
				check(CrashProtection.freezing) { "${CrashProtection.totalEntities} entities should be enough to freeze the hidden ones" }
				check(near.first.tickCount > near.second + 10 && away.first.tickCount == away.second) { "near ${near.second} to ${near.first.tickCount}, away ${away.second} to ${away.first.tickCount}" }
			}
			context.waitTicks(200)
			check(context.fromClient { Alerts.count } == 1) { "the alert should stay for as long as there are too many" }

			// --- particles: one packet asks for a billion, near and too far away to be shown ------
			val start = System.nanoTime()
			world.server.runCommand("execute as @p at @s run particle minecraft:flame ~ ~2 ~6 2 1 2 0 1000000000 force")
			context.waitTicks(5)
			val particles = context.fromClient { CrashProtection.totalParticles }
			check(particles in 8000..17000) { "$particles particles" }
			context.liveScreenshot("wisp-protection-alerts")
			world.server.runCommand("execute as @p at @s run particle minecraft:flame ~ ~200 ~ 0 0 0 0 1000000000 force")
			context.waitTicks(5)
			val seconds = (System.nanoTime() - start) / 1e9
			Wisp.logger.info("Two billion particles took {} s", seconds)
			check(seconds < 15) { "the game was busy for $seconds s" }
			check(context.fromClient { Alerts.count } == 2) { "both alerts should show" }

			// --- the page ------------------------------------------------------------------------
			context.setScreen { WispScreen(null) }
			context.liveScreenshot("wisp-menu-features")
			context.input.setCursorPos(740.0, 500.0) // over the list
			context.input.scroll(-20.0)
			context.waitTicks(2)
			context.click("Open", index = 2)
			check(context.count("1000 entities") == 1) { "Open did not go to the Client page" }
			context.liveScreenshot("wisp-menu-client")
			context.click("Pin")
			context.liveScreenshot("wisp-menu-client-pin", keepCursor = true) // with its tooltip
			context.setScreen { null }
			context.input.pressKey { it.keyInventory }
			context.waitForScreen(InventoryScreen::class.java)
			context.waitTicks(3)
			context.liveScreenshot("wisp-protection-panel")
			// The slider, dragged to the left the way a player does.
			val (from, to, y) = context.fromClient { client ->
				val scale = client.window.screenWidth.toDouble() / client.window.guiScaledWidth
				val slider = ProtectionPanel.find("1000 entities") ?: error("no slider on the panel")
				Triple((slider.left() + slider.width() / 4) * scale, (slider.left() + 3) * scale, (slider.top() + slider.height() / 2) * scale)
			}
			context.input.setCursorPos(from, y)
			context.input.holdMouse(InputConstants.MOUSE_BUTTON_LEFT)
			context.waitTick()
			context.input.setCursorPos(to, y)
			context.waitTick()
			context.input.releaseMouse(InputConstants.MOUSE_BUTTON_LEFT)
			context.waitTicks(3)
			check(context.fromClient { CrashProtection.maxEntities } == 100) { "the slider on the panel did not move: ${CrashProtection.maxEntities}" }
			context.onClient { CrashProtection.maxEntities = 1000 }
			context.setScreen { null }

			// Low memory only counts when it lasts.
			val memory = CrashProtection.memoryUsed
			val alerts = context.fromClient { Alerts.count }
			context.onClient { CrashProtection.memoryUsed = { 0.95 } }
			context.waitTicks(30)
			check(context.fromClient { Alerts.count } <= alerts) { "full for a moment is normal" }
			context.waitTicks(50)
			context.liveScreenshot("wisp-protection-memory")
			val low = context.fromClient { Alerts.count }
			context.onClient { CrashProtection.memoryUsed = memory }
			context.waitTicks(50)
			check(context.fromClient { Alerts.count } == low - 1) { "the memory alert should go away again, $low before" }

			context.setScreen { WispScreen(null) }
			context.click("Client")
			context.click("Crash protection")
			context.setScreen { null }
			context.waitTicks(5)
			check(context.fromClient { !CrashProtection.enabled && CrashProtection.hiddenEntities == 0 && Alerts.count == 0 }) { "it still runs while it is off" }
			val without = context.frames()
			context.onClient { CrashProtection.enabled = true }
			context.waitTicks(5)
			Wisp.logger.info("Frames in 2 seconds: {} without, {} with protection", without, context.frames())

			context.onClient {
				CrashProtection.maxEntities = 700
				SettingsFile.saveIfChanged()
				CrashProtection.maxEntities = 1000
				SettingsFile.load()
			}
			check(CrashProtection.maxEntities == 700) { "the limit was not saved" }
			context.onClient { CrashProtection.maxEntities = 1000 }

			// Once they are gone, so is the alert.
			world.server.runCommand("kill @e[type=armor_stand]")
			context.waitTicks(100)
			check(context.fromClient { Alerts.count == 0 && CrashProtection.hiddenEntities == 0 }) { "the alert stays although it is over" }

			// The lowest window, where the pages have to fit above the buttons.
			context.onClient { it.options.guiScale().set(0) }
			context.input.resizeWindow(854, 480)
			context.setScreen { WispScreen(null) }
			context.click("Client")
			context.liveScreenshot("wisp-menu-client-small")
			context.setScreen { null }
			check(GuardedElement.failures.isEmpty()) { "could not be drawn: ${GuardedElement.failures}" }
		}
		check(context.fromClient { Alerts.count } == 0) { "alerts stay after leaving" }
		Wisp.logger.info("Wisp protection gametest passed")
	}

	private fun ClientGameTestContext.frames(): Long {
		val before = net.jerryxf.wisp.client.render.WorldRender.frames
		waitTicks(40)
		return net.jerryxf.wisp.client.render.WorldRender.frames - before
	}
}
