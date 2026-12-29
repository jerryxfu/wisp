package net.jerryxf.wisp.test

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.chat.ChatLock
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.menu.NotesPanel
import net.jerryxf.wisp.client.notes.Notes
import net.jerryxf.wisp.client.render.BlockMarks
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.SettingsFile
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.core.BlockPos
import net.minecraft.core.GlobalPos
import net.minecraft.world.level.Level
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

/** Notes: the command, the panel, what is pinned, and that they are kept per world. */
class NotesGameTest : FabricClientGameTest {
	private val received = CopyOnWriteArrayList<String>()

	override fun runTest(context: ClientGameTestContext) {
		if (!isSelected("notes")) return
		ServerMessageEvents.CHAT_MESSAGE.register { message, _, _ -> received += message.signedContent() }
		context.onClient {
			MasterSwitch.mode = MasterSwitch.Mode.AUTO
			it.options.guiScale().set(2)
		}
		context.input.resizeWindow(1280, 800)
		context.worldBuilder().create().use { world ->
			world.connection.waitForChunksRender()
			world.server.runCommand("time set noon")
			world.server.runCommand("gamemode survival @a")
			context.waitTicks(10)
			val feet = context.fromClient { it.player!!.blockPosition() }
			val at = "${feet.x} ${feet.y} ${feet.z}"

			// --- the command --------------------------------------------------------------------
			context.command("note buy more rockets")
			context.command("note here Base")
			context.command("note here")
			check(context.lines() == listOf("buy more rockets", "Base: $at (Overworld)", "$at (Overworld)")) { "noted: ${context.lines()}" }
			context.command("notes delete 3")
			context.command("notes pin 1")
			context.command("notes pin 2")
			// Too far for the game to draw, so its marker has to come nearer.
			context.onClient { Notes.add("Stronghold", GlobalPos(Level.OVERWORLD, BlockPos(feet.x + 300, feet.y + 60, feet.z + 1200))) }
			context.command("notes mark 3")
			check(context.fromClient { BlockMarks.count == 1 && Notes.isMarked(Notes.here[2]) }) { "it was not marked" }
			context.onClient { it.gui.hud.chat.clearMessages(false) }
			context.waitTicks(3)
			context.liveScreenshot("wisp-notes-pinned")
			context.onClient { Notes.add("Fortress", GlobalPos(Level.NETHER, BlockPos(95, 70, -120))) }
			context.command("notes mark 4")
			check(context.fromClient { BlockMarks.count } == 1) { "a place in the Nether was marked in the Overworld" }

			// --- the panel ----------------------------------------------------------------------
			context.setScreen { InventoryScreen(Minecraft.getInstance().player!!) }
			context.waitTicks(3)
			context.press("New note")
			// E would close the inventory.
			context.input.typeChars("eat")
			context.input.pressKey(InputConstants.KEY_E)
			context.waitTicks(2)
			check(context.fromClient { it.gui.screen() is InventoryScreen }) { "typing closed the inventory" }
			context.input.pressKey(InputConstants.KEY_RETURN)
			context.waitTicks(2)
			check(context.lines().last() == "eat" && context.lines().size == 5) { "Enter did not add it: ${context.lines()}" }
			context.press("New note")
			context.input.typeChars("Farm")
			context.press("Add with location")
			check(context.lines().last() == "Farm: $at (Overworld)" && context.lines().size == 6) { "not added with a place: ${context.lines()}" }
			context.press("Add")
			check(context.lines().size == 6) { "an empty note was added" }
			// The screenshot shows whether the texts can be read, which the list does not say.
			context.liveScreenshot("wisp-notes-panel")

			// The first one: other text, not pinned, sent, and deleted only at the second click.
			context.press("Note")
			context.input.typeChars("!")
			context.input.pressKey(InputConstants.KEY_RETURN)
			check("!" in context.lines().first()) { "not edited: ${context.lines().first()}" }
			context.press("Unpin")
			check(context.fromClient { !Notes.here.first().pinned }) { "still pinned" }
			context.onClient { ChatLock.enabled = true }
			context.press("Send")
			context.waitTicks(10)
			check(received.toList() == listOf(context.lines().first())) { "sent: $received" }
			context.onClient { ChatLock.enabled = false }
			val first = context.lines().first()
			context.press("×")
			check(context.lines().first() == first) { "deleted without asking" }
			context.liveScreenshot("wisp-notes-delete")
			context.press("Sure?")
			check(context.lines().size == 5 && context.lines().first() != first) { "not deleted: ${context.lines()}" }

			// In a small window it still fits.
			context.input.resizeWindow(854, 480)
			context.waitTicks(3)
			context.liveScreenshot("wisp-notes-small")
			context.input.resizeWindow(1280, 800)
			context.setScreen { null }

			// --- the file, which no reset touches ------------------------------------------------
			val before = context.lines()
			context.onClient {
				SettingsFile.resetAll()
				Notes.load()
			}
			check(context.lines() == before && context.fromClient { Notes.here.count { it.pinned } } == 1) { "loaded: ${context.lines()}" }
			check(GuardedElement.failures.isEmpty()) { "failed: ${GuardedElement.failures}" }
		}
		context.worldBuilder().create().use { world ->
			world.connection.waitForChunksRender()
			check(context.lines().isEmpty()) { "notes of another world: ${context.lines()}" }
		}
		context.onClient {
			Files.writeString(Notes.path, "{ \"world")
			Notes.load()
			check(Files.exists(Notes.path.resolveSibling("wisp-notes.json.broken")) && !Files.exists(Notes.path)) { "a damaged file was not set aside" }
		}
		Wisp.logger.info("Wisp notes gametest passed")
	}

	private fun ClientGameTestContext.lines(): List<String> = fromClient { Notes.here.map { it.line } }

	private fun ClientGameTestContext.command(text: String) {
		onClient { it.player!!.connection.sendCommand("wisp $text") }
		waitTicks(2)
	}

	/** Clicks something on the panel. */
	private fun ClientGameTestContext.press(label: String) {
		val place = fromClient { NotesPanel.find(label) } ?: error("no \"$label\" on the panel")
		val scale = fromClient { it.window.screenWidth.toDouble() / it.window.guiScaledWidth }
		input.setCursorPos((place.left() + place.width() / 2) * scale, (place.top() + place.height() / 2) * scale)
		waitTick()
		input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT)
		waitTicks(2)
	}
}
