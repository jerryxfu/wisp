package net.jerryxf.wisp.client.menu

import net.jerryxf.wisp.client.net.PacketGroup
import net.jerryxf.wisp.client.net.PacketKind
import net.jerryxf.wisp.client.net.PacketLog
import net.jerryxf.wisp.client.net.Treatment
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style

/** A group of packets: name, how many there are, and for how many something was chosen. */
internal class PacketGroupRow(private val group: PacketGroup, context: RowContext) :
	HeadRow(group, context, foldButton(group, context), emptyList()) {

	override val wantedHeight = 25

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		val y = contentYMiddle - 4
		context.words.draw(graphics, font, group.name, left, y, Colors.TEXT)
		val count = "(${group.kinds.size})"
		val countLeft = left + font.width(group.name) + 5
		graphics.text(font, count, countLeft, y, Colors.TEXT_MUTED)
		val changed = group.kinds.count { it.isChanged }
		if (changed > 0) graphics.text(font, "$changed changed", countLeft + font.width(count) + 5, y, Colors.MAIN)
	}
}

/**
 * One kind of packet. What it does is on top, what goes wrong without it below that, and at the
 * bottom its own name and how often it was seen, next to the buttons. While it is delayed there is
 * another line with the time.
 */
internal class PacketRow private constructor(
	private val kind: PacketKind, width: Int, private val context: RowContext,
	private val switches: List<AbstractWidget>, private val controls: PacketControls,
) : Row(0, switches + controls.buttons + controls.time) {

	constructor(kind: PacketKind, width: Int, context: RowContext, changed: () -> Unit) : this(
		kind, width, context,
		listOf(
			SegmentButton({ "Pin" }, SegmentButton.widthFor("Pin", 5), CONTROL_HEIGHT, { kind.pinned }) { kind.pinned = !kind.pinned }
				.also { it.setTooltip(Tooltip.create(Component.literal("Shows it on the panel in your inventory"))) },
			SegmentButton({ "Log" }, SegmentButton.widthFor("Log", 5), CONTROL_HEIGHT, { kind.log }) { kind.log = !kind.log }
				.also { it.setTooltip(Tooltip.create(Component.literal("Shows it in chat, every time"))) },
		),
		PacketControls(kind, space = 5, CONTROL_HEIGHT, sliderWidth = 110, boxWidth = 46, changed),
	)

	private val words = lines(kind.words.ifEmpty { "Not described yet" }, width)
	private val warning = kind.warning?.let { lines("Without it: ${it.replaceFirstChar(Char::lowercase)}", width) }.orEmpty()
	private val controlsWidth = PacketControls.width(switches, GAP) + GAP + PacketControls.width(controls.buttons)
	private val room = width - INDENT - 14 - controlsWidth
	private val nameAbove = font.width(kind.name) > room

	override val wantedHeight: Int
		get() = 9 + (words.size + warning.size) * 10 + (if (nameAbove) 10 else 0) + CONTROL_HEIGHT + if (delayed) CONTROL_HEIGHT + 3 else 0

	override val hasLine get() = true
	override val shade get() = Shade.LIGHT
	private val delayed get() = kind.treatment == Treatment.DELAY

	private fun lines(text: String, width: Int): List<String> = font.splitter.splitLines(text, width - INDENT - 12, Style.EMPTY).map { it.string }

	override fun apply() = controls.apply()

	override fun extractContent(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, hovered: Boolean, a: Float) {
		graphics.fill(x, y, x + width, y + height, Colors.UNFOLDED)
		val left = contentX + 4 + INDENT
		val right = contentRight - 4
		var top = y + 5
		for (line in words) {
			context.words.draw(graphics, font, line, left, top, if (kind.isChanged) Colors.MAIN else Colors.TEXT)
			top += 10
		}
		for (line in warning) {
			graphics.text(font, line, left, top, Colors.ORANGE)
			top += 10
		}
		if (nameAbove) top += 10

		val nameTop = if (nameAbove) top - 10 else top + 5
		context.words.draw(graphics, font, kind.name, left, nameTop, Colors.TEXT_MUTED)
		val count = PacketLog.count(kind).let { if (it == 1L) "once" else "$it times" }
		val countLeft = left + font.width(kind.name) + 6
		if (countLeft + font.width(count) <= (if (nameAbove) right else right - controlsWidth - GAP)) graphics.text(font, count, countLeft, nameTop, Colors.GRAY)

		PacketControls.place(switches, right - controlsWidth, top, GAP)
		PacketControls.place(controls.buttons, right - PacketControls.width(controls.buttons), top)
		PacketControls.place(controls.time, right - PacketControls.width(controls.time, GAP), top + CONTROL_HEIGHT + 3, GAP)
		for (widget in controls.time) widget.visible = delayed
		for (widget in children()) widget.extractRenderState(graphics, mouseX, mouseY, a)
	}

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {}

	private companion object {
		const val INDENT = 12
		const val GAP = 4
	}
}
