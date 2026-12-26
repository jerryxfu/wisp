package net.jerryxf.wisp.client.hud

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.menu.Colors
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor

/** One [sign] with its colors. */
class Alert(val text: String, val fill: Int, val edge: Int)

/**
 * The signs that say something is wrong. There can be several at once, from different features, so they
 * are stacked: downwards, or upwards when the player put them in the lower half of the screen.
 */
object Alerts {
	private class Source(val isOn: () -> Boolean, val current: () -> List<Alert>)

	private val sources = ArrayList<Source>()

	/** From one sign to the next, where the first one is, and how tall a sign is. */
	const val STEP = 20
	const val TOP = 36
	private const val HEIGHT = 15

	/** Keeps the name it was saved under when it was only for the server. */
	val part = HudPart(
		"server_sign", "Alerts", isOn = { sources.any { it.isOn() } },
		size = { Minecraft.getInstance().font.width("EXCESSIVE ENTITIES 10,000") + 11 to HEIGHT },
		// Under the first boss bar.
		home = { screenWidth, _, width, _ -> screenWidth / 2 - width / 2 to TOP },
		sample = { graphics, part ->
			sign(graphics, Minecraft.getInstance().font, "SERVER HANGING 3.4 s", part.left() + part.width() / 2, part.top(), Colors.RED_DARK, Colors.RED)
		},
	)

	/** How many signs there are now. */
	val count: Int get() = sources.sumOf { it.current().size }

	/** Signs show in the order their sources were added. [isOn] is whether it could show any, for the layout. */
	fun add(isOn: () -> Boolean, current: () -> List<Alert>) {
		sources += Source(isOn, current)
	}

	fun register() {
		HudElementRegistry.addLast(Wisp.id("alerts"), GuardedElement("Alerts") { graphics, _ -> if (!HudLayout.isOpen) draw(graphics) })
	}

	private fun draw(graphics: GuiGraphicsExtractor) {
		val place = part.place(graphics.guiWidth(), graphics.guiHeight())
		val step = if (place.top() + HEIGHT / 2 > graphics.guiHeight() / 2) -STEP else STEP
		sources.flatMap { it.current() }.forEachIndexed { index, alert ->
			sign(graphics, Minecraft.getInstance().font, alert.text, place.left() + place.width() / 2, place.top() + index * step, alert.fill, alert.edge)
		}
	}
}
