package net.jerryxf.wisp.client.hud

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.chat.tellPlayer
import net.minecraft.client.DeltaTracker
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Draws a feature over the game. An error in there would close the game, which costs far more than
 * the feature is worth. So it is switched off until the next start instead, and says so.
 */
class GuardedElement(private val name: String, private val draw: (GuiGraphicsExtractor, DeltaTracker) -> Unit) : HudElement {
	private var failed = false

	override fun extractRenderState(graphics: GuiGraphicsExtractor, delta: DeltaTracker) {
		if (failed) return
		try {
			draw(graphics, delta)
		} catch (e: Exception) {
			failed = true
			failures += name
			Wisp.logger.error("{} could not be drawn and is off until the next start", name, e)
			tellPlayer("Error in: $name. Disabled until you restart the game. Reason in the logs.")
		}
	}

	companion object {
		/** What was switched off, for the tests. */
		val failures = mutableListOf<String>()
	}
}
