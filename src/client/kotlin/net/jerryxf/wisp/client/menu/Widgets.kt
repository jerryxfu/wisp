package net.jerryxf.wisp.client.menu

import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.Option
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractButton
import net.minecraft.client.gui.components.AbstractSliderButton
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.InputWithModifiers
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import java.time.Duration
import kotlin.math.roundToInt

internal const val CONTROL_WIDTH = 140

/** For a number or a color. */
internal const val SHORT_CONTROL_WIDTH = 80

/** Odd, because letters are 7 pixels tall: 5 above and 5 below. */
internal const val CONTROL_HEIGHT = 17

/**
 * Whether to draw a widget as the one being used. A click also focuses it, and that would leave it
 * lit after the mouse is gone, so focus only counts when moving through the menu with the keyboard.
 */
internal val AbstractWidget.isLit: Boolean
	get() = isHovered() || isFocused && Minecraft.getInstance().lastInputType.isKeyboard

/**
 * Text in the middle of a button, without the usual shadow. The width of a text includes an empty
 * column after its last letter, which has to be left out or the text sits too far to the left.
 */
internal fun AbstractWidget.drawLabel(graphics: GuiGraphicsExtractor, color: Int) {
	val font = Minecraft.getInstance().font
	graphics.text(font, message, x + (width - font.width(message) + 1) / 2, y + (height - 7) / 2, color, false)
}

/** A button in the menu's own flat style. */
internal open class FlatButton(label: String, width: Int, height: Int = CONTROL_HEIGHT, private val action: () -> Unit) :
	AbstractButton(0, 0, width, height, Component.literal(label)) {

	override fun onPress(input: InputWithModifiers) = action()

	override fun extractContents(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
		graphics.fill(x + 1, y + 1, right - 1, bottom - 1, if (isLit) Colors.MAIN_DARK else Colors.CONTROL)
		graphics.outline(x, y, width, height, if (isLit) Colors.MAIN else Colors.CONTROL_BORDER)
		drawLabel(graphics, Colors.TEXT)
	}

	override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
}

/** Shows the current choice and goes to the next one when pressed. */
internal class ChoiceButton(private val option: Option.Choice) :
	FlatButton("", CONTROL_WIDTH, action = { option.set((option.get() + 1) % option.labels.size) }) {

	override fun extractContents(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
		message = Component.literal(option.labels[option.get()])
		super.extractContents(graphics, mouseX, mouseY, a)
	}

	override fun createNarrationMessage(): MutableComponent =
		wrapDefaultNarrationMessage(Component.literal("${option.name}: ${option.labels[option.get()]}"))
}

/**
 * The on/off switch at the end of a row. It always shows the current value, also when a command
 * changes it. Switched on but not [allowed] to run, it is a darker blue.
 */
internal class SwitchButton(private val option: Option.Switch, private val allowed: () -> Boolean = { true }) :
	AbstractButton(0, 0, 28, 14, Component.literal(option.name)) {

	override fun onPress(input: InputWithModifiers) = option.set(!option.get())

	override fun extractContents(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
		val on = option.get()
		val track = if (!on) Colors.GRAY_DARK else if (allowed()) Colors.MAIN else Colors.MAIN_DARK
		graphics.outline(x, y, width, height, if (isLit) Colors.TEXT else Colors.CONTROL_BORDER)
		graphics.fill(x + 1, y + 1, right - 1, bottom - 1, track)
		val knob = if (on) right - 12 else x + 2
		graphics.fill(knob, y + 2, knob + 10, bottom - 2, if (track == Colors.MAIN) Colors.TEXT_ON_MAIN else Colors.GRAY_LIGHT)
	}

	override fun createNarrationMessage(): MutableComponent =
		wrapDefaultNarrationMessage(Component.literal("${option.name}: ${if (option.get()) "on" else "off"}"))

	override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
}

/** One entry of the page list on the left, with a [count] behind its name. */
internal class PageButton(label: String, private val count: () -> String, private val isOpen: () -> Boolean, private val open: () -> Unit) :
	AbstractButton(0, 0, 0, 18, Component.literal(label)) {

	override fun onPress(input: InputWithModifiers) = open()

	override fun extractContents(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
		if (isOpen()) graphics.fill(x, y, right, bottom, Colors.SELECTED)
		else if (isLit) graphics.fill(x, y, right, bottom, Colors.HOVER)
		if (isLit && !isHovered()) graphics.outline(x, y, width, height, Colors.MAIN)
		val font = Minecraft.getInstance().font
		graphics.text(font, message, x + 6, y + 5, if (isOpen()) Colors.TEXT else Colors.TEXT_MUTED)
		graphics.text(font, count(), x + 10 + font.width(message), y + 5, Colors.TEXT_MUTED)
	}

	override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
}

/** One of the choices of [MasterSwitch]. The frame around the row of them is drawn by the screen. */
internal class ModeButton(private val mode: MasterSwitch.Mode, width: Int) :
	AbstractButton(0, 0, width, CONTROL_HEIGHT, Component.literal(mode.label)) {

	init {
		setTooltip(Tooltip.create(Component.literal(mode.description)))
		// It covers the button below, so not while just passing by.
		setTooltipDelay(Duration.ofMillis(600))
	}

	override fun onPress(input: InputWithModifiers) {
		MasterSwitch.mode = mode
	}

	override fun extractContents(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
		val chosen = MasterSwitch.mode == mode
		graphics.fill(x, y, right, bottom, if (chosen) Colors.MAIN else if (isLit) Colors.MAIN_DARK else Colors.CONTROL)
		drawLabel(graphics, if (chosen) Colors.TEXT_ON_MAIN else Colors.TEXT)
	}

	override fun createNarrationMessage(): MutableComponent =
		wrapDefaultNarrationMessage(Component.literal(if (MasterSwitch.mode == mode) "${mode.label}, chosen" else mode.label))

	override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
}

/** Shows a color, in front of the text box it is typed in. */
internal class Swatch(private val color: () -> Int) : AbstractWidget(0, 0, CONTROL_HEIGHT, CONTROL_HEIGHT, Component.empty()) {
	init {
		active = false
	}

	override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
		graphics.fill(x, y, right, bottom, color())
		graphics.outline(x, y, width, height, Colors.CONTROL_BORDER)
	}

	override fun updateWidgetNarration(output: NarrationElementOutput) {}
}

internal class OptionSlider(private val option: Option.Slider, width: Int = CONTROL_WIDTH) :
	AbstractSliderButton(0, 0, width, CONTROL_HEIGHT, Component.empty(), fraction(option)) {

	/** The option's value when the handle was last put in its place. */
	private var shown = option.get()

	init {
		updateMessage()
	}

	override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
		// Something else changed it.
		if (option.get() != shown) {
			shown = option.get()
			value = fraction(option)
			updateMessage()
		}

		graphics.fill(x + 1, y + 1, right - 1, bottom - 1, Colors.CONTROL)
		// The part up to the handle is filled. The handle is where vanilla puts it, so dragging still fits.
		val handle = x + (value * (width - HANDLE_WIDTH)).toInt()
		graphics.fill(x + 1, y + 1, handle + 2, bottom - 1, Colors.MAIN_DARK)
		graphics.fill(handle + 2, y + 2, handle + HANDLE_WIDTH - 2, bottom - 2, Colors.MAIN)
		graphics.outline(x, y, width, height, if (isLit) Colors.MAIN else Colors.CONTROL_BORDER)
		drawLabel(graphics, Colors.TEXT)
		handleCursor(graphics)
	}

	override fun updateMessage() {
		message = Component.literal("${option.get()} ${option.unit}")
	}

	override fun applyValue() {
		val range = option.range
		val exact = range.first + value * (range.last - range.first)
		option.set(((exact / option.step).roundToInt() * option.step).coerceIn(range))
		shown = option.get()
	}

	private companion object {
		// A command can set more than the slider spans; it then simply sits at the end.
		fun fraction(option: Option.Slider): Double =
			((option.get() - option.range.first).toDouble() / (option.range.last - option.range.first)).coerceIn(0.0, 1.0)
	}
}

/**
 * Edits an [Option.Line]. The text is applied on Enter or when the field is left, never while typing:
 * a half-typed packet name matches far more packets than the finished one. It is orange until it is
 * applied, and red when it was refused.
 */
internal class LineBox(private val option: Option.Line, width: Int) :
	EditBox(Minecraft.getInstance().font, width, CONTROL_HEIGHT, Component.literal(option.name)) {

	/** What the box held when it was last in step with the option. Only text typed since then is applied. */
	private var applied = option.text

	init {
		// A longer list would be cut off, and then saved like that.
		setMaxLength(Int.MAX_VALUE)
		value = applied
		setHint(Component.literal("none").withStyle(DEFAULT_HINT_STYLE))
		setResponder { setTextColor(if (it == applied) DEFAULT_TEXT_COLOR else Colors.ORANGE) }
	}

	fun apply() {
		if (value == applied) return
		if (option.accept(value)) refresh() else setTextColor(Colors.RED)
	}

	/** Shows the option's value and forgets what was typed. */
	fun refresh() {
		applied = option.text
		value = applied
	}

	override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
		// Something else changed it. Not while typing, that would take the text away.
		if (value == applied && option.text != applied) refresh()
		super.extractWidgetRenderState(graphics, mouseX, mouseY, a)
	}

	override fun keyPressed(event: KeyEvent): Boolean {
		if (isFocused && event.isConfirmation) {
			apply()
			return true
		}
		return super.keyPressed(event)
	}

	override fun setFocused(focused: Boolean) {
		if (isFocused && !focused) apply()
		super.setFocused(focused)
	}
}
