package net.jerryxf.wisp.client.menu

import net.jerryxf.wisp.client.net.PacketDelay
import net.jerryxf.wisp.client.net.PacketKind
import net.jerryxf.wisp.client.net.Treatment
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.Option
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractButton
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.InputWithModifiers
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent

/**
 * One of a row of choices, or a switch with a name on it. Chosen it is filled, in a darker blue when
 * it is not [allowed] to do anything here.
 */
internal class SegmentButton(
	private val label: () -> String, width: Int, height: Int, private val chosen: () -> Boolean,
	private val allowed: () -> Boolean = { true }, private val action: () -> Unit,
) : AbstractButton(0, 0, width, height, Component.literal(label())) {

	override fun onPress(input: InputWithModifiers) = action()

	override fun extractContents(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
		if (message.string != label()) message = Component.literal(label())
		val bright = chosen() && allowed()
		graphics.fill(x + 1, y + 1, right - 1, bottom - 1, if (bright) Colors.MAIN else if (chosen() || isLit) Colors.MAIN_DARK else Colors.CONTROL)
		graphics.outline(x, y, width, height, if (isLit) Colors.MAIN else Colors.CONTROL_BORDER)
		drawLabel(graphics, if (bright) Colors.TEXT_ON_MAIN else Colors.TEXT)
	}

	override fun createNarrationMessage(): MutableComponent =
		wrapDefaultNarrationMessage(Component.literal(if (chosen()) "${label()}, chosen" else label()))

	override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)

	companion object {
		/** Wide enough for the text, with [space] on both sides. The last letter ends with an empty column. */
		fun widthFor(text: String, space: Int): Int = Minecraft.getInstance().font.width(text) - 1 + 2 * space
	}
}

/**
 * What can be chosen for one kind of packet: a button per [Treatment], and a slider and a text box
 * for the time while it is delayed. [changed] runs after a choice, because the slider needs room.
 */
internal class PacketControls(kind: PacketKind, space: Int, height: Int, sliderWidth: Int, boxWidth: Int, changed: () -> Unit) {
	val buttons: List<SegmentButton> = Treatment.entries.map { treatment ->
		SegmentButton(
			{ treatment.label }, SegmentButton.widthFor(treatment.label, space), height, chosen = { kind.treatment == treatment },
			// Normal is what happens to it anyway.
			allowed = { treatment == Treatment.NORMAL || MasterSwitch.allowsRestricted },
		) {
			kind.choose(treatment)
			changed()
		}
	}

	private val slider = OptionSlider(Option.Slider("delay_ms", "Delay", kind::delayMs, 0..2000, step = 50, unit = "ms", limits = 0..PacketDelay.MAX_MS), sliderWidth)
	private val box = LineBox(
		Option.Text("delay_ms", "Delay in ms", get = { kind.delayMs.toString() }, set = { typed ->
			val ms = typed.trim().toIntOrNull()?.takeIf { it in 0..PacketDelay.MAX_MS }
			if (ms != null) kind.delayMs = ms
			ms != null
		}),
		boxWidth,
	)
	val time: List<AbstractWidget> = listOf(slider, box)

	/** Applies a time that was typed but not confirmed. */
	fun apply() = box.apply()

	companion object {
		/** Neighbours share the line between them. */
		fun place(widgets: List<AbstractWidget>, left: Int, top: Int, gap: Int = -1) {
			var x = left
			for (widget in widgets) {
				widget.setPosition(x, top)
				x += widget.width + gap
			}
		}

		fun width(widgets: List<AbstractWidget>, gap: Int = -1): Int = widgets.sumOf { it.width } + gap * (widgets.size - 1)
	}
}
