package net.jerryxf.wisp.client.menu

import net.jerryxf.wisp.client.protect.CrashProtection
import net.jerryxf.wisp.client.settings.Features
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/** How the game is doing, as on the Client page, with the limit for entities. */
object ProtectionPanel : SidePanel<Pair<String, Pair<String, Int>>>(
	"protection_panel", "Crash protection", { ProtectionPanel.enabled },
	// The packets are at the top.
	{ _, screenHeight, _, height -> 4 to screenHeight - height - 4 },
) {
	/** Whether the player pinned it. */
	var enabled = false

	private val slider by lazy { OptionSlider(Features.maxEntities, 10).also { it.height = BUTTON } }

	private val hidden get() = CrashProtection.hiddenEntities

	override val isShown get() = enabled
	override val items get() = clientValues().filter { (name, _) -> name != "Render distance" && name != "Memory" }
	override val width get() = roomBeside.coerceIn(MIN_WIDTH, 146)
	override val footHeight get() = 20
	override val edge get() = if (hidden > 0) Colors.ORANGE else Colors.MAIN

	/** Without protection the numbers are still right, but the slider does nothing. Folded, what is hidden is all that matters. */
	override val title get() = if (!CrashProtection.enabled || !Features.crashProtection.allowed) "Protection is off" to true else if (!unfolded && hidden > 0) "${CrashProtection.count(hidden)} hidden" to true else super.title

	override fun height(item: Pair<String, Pair<String, Int>>) = 15

	override fun place(graphics: GuiGraphicsExtractor, item: Pair<String, Pair<String, Int>>, left: Int, right: Int, top: Int): List<AbstractWidget> {
		val (name, value) = item
		val font = minecraft.font
		graphics.text(font, name, left, top, Colors.TEXT_MUTED)
		val text = font.fit(value.first, right - left - font.width(name) - 4)
		graphics.text(font, text, right - font.width(text), top, value.second)
		return emptyList()
	}

	override fun placeFoot(left: Int, right: Int, top: Int): List<AbstractWidget> {
		slider.width = right - left
		slider.setPosition(left, top)
		return listOf(slider)
	}
}
