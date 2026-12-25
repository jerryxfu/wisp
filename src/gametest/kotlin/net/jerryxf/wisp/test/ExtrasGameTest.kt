package net.jerryxf.wisp.test

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents
import net.fabricmc.loader.api.FabricLoader
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.chat.ChatLock
import net.jerryxf.wisp.client.render.BlockMarks
import net.jerryxf.wisp.client.render.EntityEsp
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.gui.screens.ChatScreen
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
			for ((mob, place) in listOf("husk" to "^-2 ^ ^5", "cow" to "^2 ^ ^6", "husk" to "^-6 ^ ^28", "cow" to "^-12 ^ ^45", "husk" to "^4 ^ ^14")) {
				world.server.runCommand("$summon$mob $place {NoAI:1b}")
			}
			world.server.runCommand("execute as @p at @s rotated ~ 0 run fill ^2 ^ ^11 ^6 ^3 ^11 minecraft:stone")
			context.onClient {
				EntityEsp.targets.addAll(EntityEsp.Target.entries)
				EntityEsp.enabled = true
				EntityEsp.style = EntityEsp.Style.SHAPE
				EntityEsp.throughWalls = true
				EntityEsp.range = 64
			}
			context.waitTicks(30)
			val (drawn, shapes) = context.fromClient { EntityEsp.lastDrawn to EntityEsp.lastShapes }
			check(drawn >= 5 && shapes >= 5) { "$drawn drawn, $shapes with a shape" }
			context.onClient { client -> client.gui.hud.chat.clearMessages(false) }
			context.liveScreenshot("wisp-esp-shape")
			context.onClient { EntityEsp.throughWalls = false }
			context.waitTicks(10)
			val inSight = context.fromClient { EntityEsp.lastShapes }
			check(inSight == shapes - 1) { "only the one behind the wall should have no shape: $inSight instead of ${shapes - 1}" }
			context.liveScreenshot("wisp-esp-shape-in-sight")
			context.onClient {
				EntityEsp.throughWalls = true
				EntityEsp.style = EntityEsp.Style.BOX
				EntityEsp.labels = true
			}
			context.waitTicks(10)
			check(context.fromClient { EntityEsp.lastShapes == 0 && EntityEsp.lastDrawn == drawn }) { "as boxes there should be no shapes" }
			context.liveScreenshot("wisp-esp-box")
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
		context.onClient { it.player!!.connection.sendCommand("wisp chat off") }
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
		context.onClient { it.player!!.connection.sendCommand("wisp chat on") }
		context.waitTicks(2)
		context.say("after")
		check(received.last() == "after") { "it is still locked: $received" }
	}

	private fun markers(context: ClientGameTestContext) {
		context.onClient {
			BlockMarks.enabled = true
			BlockMarks.seconds = 60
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
