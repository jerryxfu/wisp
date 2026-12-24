package net.jerryxf.wisp.client.hud

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement
import net.jerryxf.wisp.Wisp
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component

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
			Minecraft.getInstance().player?.sendSystemMessage(Component.literal("Wisp: $name had an error and is off until the next start. The log says why."))
		}
	}

	companion object {
		/** What was switched off, for the tests. */
		val failures = mutableListOf<String>()
	}
}
