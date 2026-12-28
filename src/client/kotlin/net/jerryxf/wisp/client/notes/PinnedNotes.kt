package net.jerryxf.wisp.client.notes

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.hud.HudLayout
import net.jerryxf.wisp.client.hud.HudPart
import net.jerryxf.wisp.client.hud.lineUp
import net.jerryxf.wisp.client.menu.Colors
import net.jerryxf.wisp.client.menu.fit
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.navigation.ScreenRectangle

/** The pinned notes on the screen while playing, one line each. */
object PinnedNotes {
	private const val LINE = 10
	private const val MOST = 10
	private const val TEXT_WIDTH = 160
	private const val GAP = 6

	private val sampleLines = listOf("Base" to "120 64 -300", "Buy more rockets" to "")

	/** The text, and the coordinates behind it. */
	private fun lines(): List<Pair<String, String>> {
		val dimension = Minecraft.getInstance().level?.dimension()
		return Notes.here.filter { it.pinned }.take(MOST).map { note ->
			val elsewhere = note.place?.dimension?.takeIf { it != dimension }?.let { " ${dimensionName(it)}" }.orEmpty()
			Minecraft.getInstance().font.fit(note.text, TEXT_WIDTH) to note.coordinates?.plus(elsewhere).orEmpty()
		}
	}

	val part = HudPart(
		"pinned_notes", "Pinned notes", isOn = { Notes.enabled && Notes.onScreen },
		size = { lines().ifEmpty { sampleLines }.let { lines -> lines.maxOf(::width) to lines.size * LINE - 2 } },
		// Below what other mods have in the corner, and above the chat.
		home = { _, screenHeight, _, _ -> 4 to screenHeight / 4 },
		sample = { graphics, place -> draw(graphics, place, lines().ifEmpty { sampleLines }) },
	)

	fun register() = HudElementRegistry.addLast(Wisp.id("pinned_notes"), GuardedElement("Pinned notes") { graphics, _ ->
		if (!Notes.enabled || !Notes.onScreen || !MasterSwitch.allowsSafe || HudLayout.isOpen || Minecraft.getInstance().debugOverlay.showDebugScreen()) return@GuardedElement
		val lines = lines()
		if (lines.isNotEmpty()) draw(graphics, part.place(graphics.guiWidth(), graphics.guiHeight()), lines)
	})

	private fun width(line: Pair<String, String>): Int {
		val font = Minecraft.getInstance().font
		val (text, coordinates) = line
		return font.width(text) + font.width(coordinates) + if (text.isEmpty() || coordinates.isEmpty()) 0 else GAP
	}

	private fun draw(graphics: GuiGraphicsExtractor, place: ScreenRectangle, lines: List<Pair<String, String>>) {
		val font = Minecraft.getInstance().font
		for ((index, line) in lines.withIndex()) {
			val (text, coordinates) = line
			val left = place.lineUp(width(line), graphics.guiWidth())
			val top = place.top() + index * LINE
			graphics.text(font, text, left, top, Colors.TEXT)
			graphics.text(font, coordinates, left + width(line) - font.width(coordinates), top, Colors.MAIN)
		}
	}
}
