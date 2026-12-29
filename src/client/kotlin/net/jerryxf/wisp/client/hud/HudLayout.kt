package net.jerryxf.wisp.client.hud

import com.google.gson.JsonObject
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.flight.ElytraHud
import net.jerryxf.wisp.client.health.ServerHealth
import net.jerryxf.wisp.client.menu.NotesPanel
import net.jerryxf.wisp.client.menu.PacketPanel
import net.jerryxf.wisp.client.menu.ProtectionPanel
import net.jerryxf.wisp.client.menu.SavedPanel
import net.jerryxf.wisp.client.notes.PinnedNotes
import net.jerryxf.wisp.client.speedrun.PieDisplay
import net.jerryxf.wisp.client.speedrun.TimerDisplay
import net.minecraft.client.Minecraft

/** Every [HudPart]. One that is added here can be moved, and its place is saved. */
object HudLayout {
	val parts = listOf(ElytraHud.numbersPart, ElytraHud.anglePart, ElytraHud.instructionPart, ElytraHud.wearPart, ServerHealth.linePart, Alerts.part, PinnedNotes.part, TimerDisplay.part, PieDisplay.part, PacketPanel.part, SavedPanel.part, ProtectionPanel.part, NotesPanel.part)

	/** While the parts are being moved they are drawn there, with made-up values. */
	val isOpen: Boolean get() = Minecraft.getInstance().gui.screen() is LayoutScreen

	/** Only the parts that were moved, so that a better default still reaches the others. */
	fun write() = JsonObject().apply {
		for (part in parts) part.write()?.let { add(part.id, it) }
	}

	fun read(json: JsonObject) {
		for (part in parts) {
			val place = json.get(part.id) as? JsonObject ?: continue
			try {
				part.read(place)
			} catch (e: Exception) {
				Wisp.logger.warn("Ignoring the saved place of {}", part.id, e)
			}
		}
	}
}
