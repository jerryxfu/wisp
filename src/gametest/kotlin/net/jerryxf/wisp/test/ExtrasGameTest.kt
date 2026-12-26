package net.jerryxf.wisp.test

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents
import net.fabricmc.loader.api.FabricLoader
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.chat.ChatLock
import net.jerryxf.wisp.client.menu.WispScreen
import net.jerryxf.wisp.client.render.BlockMarks
import net.jerryxf.wisp.client.render.EntityEsp
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.SettingsFile
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.world.entity.monster.Creeper
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

/** The chat lock, block markers and ESP. */
class ExtrasGameTest : FabricClientGameTest {
	/** What the server got as chat. */
	private val received = CopyOnWriteArrayList<String>()

	override fun runTest(context: ClientGameTestContext) {
		if (!isSelected("extras")) return
		ServerMessageEvents.CHAT_MESSAGE.register { message, _, _ -> received += message.signedContent() }
		context.onClient {
			MasterSwitch.mode = MasterSwitch.Mode.AUTO
			it.options.guiScale().set(2)
		}
		context.input.resizeWindow(1280, 800)
		context.worldBuilder().create().use { world ->
			world.connection.waitForChunksRender()
			world.server.runCommand("time set noon")
			context.waitTicks(20)
			chat(context)
			markers(context)

			// --- ESP: near, further away and behind a wall --------------------------------------------
			context.waitTicks(5)
			val summon = "execute as @p at @s rotated ~ 0 run summon minecraft:"
			for ((mob, place) in listOf("husk" to "^-2 ^ ^5", "cow" to "^2 ^ ^6", "husk" to "^-6 ^ ^28", "cow" to "^-12 ^ ^45", "husk" to "^4 ^ ^14", "chicken" to "^-2 ^ ^36", "sheep" to "^-20 ^ ^70")) {
				world.server.runCommand("$summon$mob $place {NoAI:1b}")
			}
			world.server.runCommand("execute as @p at @s rotated ~ 0 run fill ^2 ^ ^11 ^6 ^3 ^11 minecraft:stone")
			context.onClient {
				EntityEsp.targets.addAll(EntityEsp.Target.entries)
				EntityEsp.enabled = true
				EntityEsp.throughWalls = true
				EntityEsp.labels = true
				EntityEsp.tracers = false
				EntityEsp.range = 128
			}
			context.waitTicks(30)
			val drawn = context.fromClient { EntityEsp.lastDrawn }
			check(drawn >= 7) { "$drawn drawn" }
			context.liveScreenshot("wisp-esp-box")
			// The chicken and the furthest cow are more than 30 blocks away.
			context.onClient { EntityEsp.range = 30 }
			context.waitTicks(3)
			check(context.fromClient { EntityEsp.lastDrawn } <= drawn - 3) { "the range does not count" }
			context.onClient { EntityEsp.range = 128 }

			// --- the strength of a box changes evenly, without jumps ----------------------------------
			context.onClient {
				EntityEsp.range = 128
				EntityEsp.tracerRange = 64
				val boxes = (0..1280).map { EntityEsp.strength(it / 10.0) }
				val lines = (0..640).map { EntityEsp.tracerStrength(it / 10.0) }
				check((boxes.zipWithNext() + lines.zipWithNext()).all { (a, b) -> kotlin.math.abs(a - b) < 0.05 }) { "it jumps" }
				check(boxes[0] == 0.5 && boxes[100] == 1.0 && boxes[640] == 1.0 && boxes[960] in 0.59..0.61 && boxes[1280] in 0.199..0.201) { "boxes: ${listOf(0, 100, 640, 960, 1280).map(boxes::get)}" }
				check(lines[0] == 1.0 && lines[200] == 1.0 && lines[240] in 0.85..0.87 && lines[480] in 0.29..0.32 && lines[640] in 0.199..0.201) { "tracers: ${listOf(0, 200, 240, 480, 640).map(lines::get)}" }
			}

			// --- one of every category, close together ------------------------------------------------
			world.server.runCommand("kill @e[type=!player]")
			world.server.runCommand("execute as @p at @s rotated ~ 0 run fill ^2 ^ ^11 ^6 ^3 ^11 minecraft:air")
			val expected = listOf(
				"zombie" to "HOSTILE", "enderman" to "NEUTRAL", "wolf" to "NEUTRAL", "cow" to "PASSIVE", "cod" to "AQUATIC", "axolotl" to "AQUATIC",
				"villager" to "VILLAGERS", "oak_boat" to "VEHICLES", "chest_minecart" to "VEHICLES", "armor_stand" to "OTHER", "text_display" to "OTHER",
			)
			expected.forEachIndexed { index, (type, _) ->
				val data = if (type == "text_display") "{text:\"Hologram\"}" else "{NoAI:1b,Silent:1b,Invulnerable:1b}"
				world.server.runCommand("${summon}$type ^${8 - index * 1.6} ^${if (type == "text_display") 1 else 0} ^11 $data")
			}
			world.server.runCommand("${summon}item ^-1 ^ ^6 {Item:{id:\"minecraft:diamond\"},PickupDelay:32767}")
			context.waitTicks(30)
			val found = context.fromClient { client ->
				client.level!!.entitiesForRendering().associate { it.typeHolder().registeredName.substringAfter(':') to EntityEsp.classify(it).name }
			}
			check(expected.all { (type, category) -> found[type] == category } && found["item"] == "ITEMS" && found["player"] == "PLAYERS") { "wrong categories: $found" }
			check(context.fromClient { EntityEsp.lastDrawn } >= expected.size + 1) { "not all are drawn" }
			context.onClient { client ->
				fun open(type: String, distance: Double) = EntityEsp.openness(client.level!!.entitiesForRendering().first { it.typeHolder().registeredName.endsWith(":$type") }, distance)
				check(open("zombie", 43.0) == 0.0 && open("zombie", 39.0) == 0.5 && open("zombie", 35.0) == 1.0) { "a zombie notices from 35 blocks: ${open("zombie", 39.0)}" }
				check(listOf("cow", "enderman", "text_display").all { open(it, 24.0) == 0.0 && open(it, 20.0) == 0.5 && open(it, 16.0) == 1.0 }) { "the rest opens between 24 and 16" }
			}
			context.onClient { client -> EntityEsp.labels = false; client.gui.hud.chat.clearMessages(false) }
			context.waitTicks(3)
			context.liveScreenshot("wisp-esp-categories")
			// --- a crossed-out eye on what is invisible, except on decoration --------------------------
			world.server.runCommand("kill @e[type=!player]")
			world.server.runCommand("kill @e[type=!player]")
			// Until the smoke of those is gone.
			context.waitTicks(40)
			val unseen = "NoAI:1b,Silent:1b,active_effects:[{id:\"minecraft:invisibility\",duration:-1,show_particles:0b}]"
			for ((mob, place) in listOf("husk" to "^2 ^ ^5", "cow" to "^-1 ^ ^7", "spider" to "^-6 ^ ^12", "enderman" to "^6 ^ ^24", "villager" to "^-12 ^ ^45")) world.server.runCommand("$summon$mob $place {$unseen}")
			world.server.runCommand("${summon}pig ^-3 ^ ^6 {NoAI:1b}")
			world.server.runCommand("${summon}armor_stand ^4 ^ ^6 {Invisible:1b}")
			context.waitTicks(30)
			context.onClient { client ->
				val marked = client.level!!.entitiesForRendering().filter(EntityEsp::isUnseen).map { it.typeHolder().registeredName.substringAfter(':') }.toSet()
				check(marked == setOf("husk", "cow", "spider", "enderman", "villager")) { "marked as invisible: $marked" }
				client.gui.hud.chat.clearMessages(false)
			}
			context.liveScreenshot("wisp-esp-invisible")
			// Creepers at, before and out of the range where they notice, and then the same while sneaking.
			world.server.runCommand("kill @e[type=!player]")
			for ((index, distance) in listOf(14, 18, 20, 22, 26).withIndex()) world.server.runCommand("${summon}creeper ^${6 - index * 3} ^ ^$distance {NoAI:1b}")
			context.waitTicks(30)
			context.liveScreenshot("wisp-esp-opening")
			fun creeper() = context.fromClient { client -> EntityEsp.openness(client.level!!.entitiesForRendering().first { it is Creeper }, 16.0) }
			check(creeper() == 1.0) { "a creeper notices from 16 blocks" }
			context.input.holdKey(InputConstants.KEY_LSHIFT)
			context.waitTicks(20)
			check(creeper() in 0.55..0.65) { "sneaking should make it 12.8 blocks: ${creeper()}" }
			context.input.releaseKey(InputConstants.KEY_LSHIFT)
			context.setScreen { WispScreen(null) }
			context.waitTicks(2)
			context.click("Expand", index = 2)
			check(context.count("Collapse") == 1) { "ESP did not unfold" }
			context.input.setCursorPos(740.0, 500.0) // over the list
			context.input.scroll(-9.0)
			context.waitTicks(2)
			context.liveScreenshot("wisp-menu-esp")
			// A category's tracers without its boxes, and the other way around.
			context.click("Hostile mobs tracers")
			context.click("Hostile mobs")
			check(context.fromClient { EntityEsp.tracerTargets.toList() == listOf(EntityEsp.Target.HOSTILE) && EntityEsp.Target.HOSTILE !in EntityEsp.targets }) { "the first two columns are not apart" }
			context.click("Dropped items labels, name and distance")
			check(context.fromClient { EntityEsp.labelTargets.toList() == listOf(EntityEsp.Target.ITEMS) }) { "the labels are not apart: ${EntityEsp.labelTargets}" }
			// Large and in the smallest window there is.
			context.liveScreenshot("wisp-menu-esp-columns")
			context.input.resizeWindow(640, 480)
			context.waitTicks(3)
			context.input.setCursorPos(420.0, 400.0) // over the list
			context.input.scroll(-24.0)
			context.waitTicks(2)
			context.liveScreenshot("wisp-menu-esp-small")
			context.input.resizeWindow(1280, 800)
			context.waitTicks(3)
			context.onClient {
				SettingsFile.saveIfChanged()
				EntityEsp.tracers = false
				EntityEsp.labels = false
				SettingsFile.load()
			}
			check(context.fromClient { EntityEsp.tracerTargets.size == 1 && EntityEsp.labelTargets.size == 1 }) { "the tracers or labels were not saved" }
			context.setScreen { null }
			context.waitTicks(5)
			context.liveScreenshot("wisp-esp-tracers")
			context.onClient {
				// As a file from 1.0.0 has it.
				val path = SettingsFile.path
				Files.writeString(path, """{"features":{"entity_boxes":{"tracers":true,"labels":true,"players":true,"hostile":true,"passive":false,"items":true}}}""")
				SettingsFile.load()
			}
			check(context.fromClient { EntityEsp.tracerTargets.toSet() } == setOf(EntityEsp.Target.PLAYERS, EntityEsp.Target.HOSTILE, EntityEsp.Target.NEUTRAL, EntityEsp.Target.ITEMS)) { "old settings: ${EntityEsp.tracerTargets}" }
			check(context.fromClient { EntityEsp.labelTargets == EntityEsp.tracerTargets }) { "old labels: ${EntityEsp.labelTargets}" }
			// With only labels there is still something to draw.
			world.server.runCommand("${summon}item ^-1 ^ ^6 {Item:{id:\"minecraft:diamond\"},PickupDelay:32767}")
			context.onClient {
				EntityEsp.enabled = true
				EntityEsp.tracers = false
				EntityEsp.targets.clear()
			}
			context.waitTicks(30)
			check(context.fromClient { EntityEsp.lastDrawn } > 0) { "labels need a box" }
			context.liveScreenshot("wisp-esp-labels")
			context.onClient {
				EntityEsp.labels = false
				EntityEsp.targets.addAll(EntityEsp.Target.entries)
			}
			context.setScreen { null }
			context.onClient { EntityEsp.enabled = false }
		}
		Wisp.logger.info("Wisp extras gametest passed")
	}

	private fun ClientGameTestContext.say(text: String) {
		setScreen { ChatScreen(text, false) }
		waitTick()
		input.pressKey(InputConstants.KEY_RETURN)
		waitTicks(10)
	}

	private fun chat(context: ClientGameTestContext) {
		context.say("before")
		check(received.toList() == listOf("before")) { "chat should just work: $received" }
		context.onClient { it.player!!.connection.sendCommand("wisp chatlock true") }
		context.waitTicks(2)
		if (FabricLoader.getInstance().isModLoaded("baritone")) context.say("#help")
		context.say("only after a click")
		check(context.fromClient { ChatLock.enabled } && received.size == 1) { "it was sent: $received" }

		// The way a player does it: open the chat and click on the link, which is on the last line.
		context.setScreen { ChatScreen("", false) }
		context.waitTicks(2)
		context.liveScreenshot("wisp-chat-lock")
		val (x, y) = context.fromClient { client ->
			val scale = client.window.screenWidth.toDouble() / client.window.guiScaledWidth
			(4.0 + client.font.width("[Send it]") / 2) * scale to (client.window.guiScaledHeight - 40 - 5) * scale
		}
		context.input.setCursorPos(x, y)
		context.input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT)
		context.waitTicks(10)
		check(received.toList() == listOf("before", "only after a click")) { "the link did not send it once: $received" }
		context.input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT)
		context.waitTicks(10)
		check(received.size == 2) { "a second click sent something: $received" }
		context.setScreen { null }
		context.onClient { it.player!!.connection.sendCommand("wisp chatlock false") }
		context.waitTicks(2)
		context.say("after")
		check(received.last() == "after") { "it is still locked: $received" }
	}

	private fun markers(context: ClientGameTestContext) {
		context.onClient {
			BlockMarks.enabled = true
			BlockMarks.seconds = 60
			// Every marker has another color than the one before it.
			val feet = it.player!!.blockPosition()
			val colors = (0 until 24).map { step ->
				BlockMarks.toggle(feet.offset(step % 8 * 2 - 7, -1, 5 + step / 8 * 3))
				BlockMarks.lastColor
			}
			check(colors.zipWithNext().all { (a, b) -> a != b } && colors.toSet().size > 3) { "marker colors: $colors" }
		}
		context.waitTicks(3)
		context.liveScreenshot("wisp-marker-colors")
		context.onClient {
			check(BlockMarks.clear() == 24) { "not all were marked" }
			// The ground some way off, much further than an arm reaches.
			it.player!!.xRot = 8f
		}
		context.waitTicks(3)
		context.input.pressMouse(InputConstants.MOUSE_BUTTON_MIDDLE)
		context.waitTicks(3)
		check(context.fromClient { BlockMarks.count } == 0) { "without Shift it should only pick the block" }
		context.input.holdKey(InputConstants.KEY_LSHIFT)
		// Shift also makes the player sneak, and that moves the view.
		context.waitTicks(10)
		context.input.pressMouse(InputConstants.MOUSE_BUTTON_MIDDLE)
		context.waitTicks(3)
		check(context.fromClient { BlockMarks.count } == 1) { "a middle click did not mark the block" }
		context.liveScreenshot("wisp-marker")
		context.input.pressMouse(InputConstants.MOUSE_BUTTON_MIDDLE)
		context.waitTicks(3)
		check(context.fromClient { BlockMarks.count } == 0) { "a second click should take it away" }
		context.input.pressMouse(InputConstants.MOUSE_BUTTON_MIDDLE)
		context.input.releaseKey(InputConstants.KEY_LSHIFT)
		context.onClient { BlockMarks.seconds = 2 }
		context.waitTicks(10)
		check(context.fromClient { BlockMarks.count } == 1) { "it is gone too early" }
		context.waitTicks(60)
		check(context.fromClient { BlockMarks.count } == 0) { "it did not go away by itself" }
		context.onClient {
			BlockMarks.seconds = 60
			it.player!!.xRot = 0f
		}
	}
}
