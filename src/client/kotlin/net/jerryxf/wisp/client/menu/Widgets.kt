package net.jerryxf.wisp.client.menu

import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.Option
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractButton
import net.minecraft.client.gui.components.AbstractSliderButton
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.narration.NarratedElementType
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.InputWithModifiers
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import net.minecraft.util.Util
import java.time.Duration
import kotlin.math.abs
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

/** The text, or as much of its end as fits. */
internal fun Font.fitEnd(text: String, room: Int): String = if (width(text) <= room) text else "…" + plainSubstrByWidth(text, room - width("…"), true)

/** The text, or as much of it as fits. */
internal fun Font.fit(text: String, room: Int): String = if (width(text) <= room) text else plainSubstrByWidth(text, room - width("…")) + "…"

/** The text in lines of at most [width] pixels. */
internal fun Font.lines(text: String, width: Int): List<String> = splitter.splitLines(text, width, Style.EMPTY).map { it.getString(Int.MAX_VALUE) }

/**
 * Text that opens something, underlined under the mouse. A button does something right here, and this
 * goes somewhere, so they should not look alike.
 */
internal class LinkButton(label: String, private val action: () -> Unit) :
	AbstractButton(0, 0, Minecraft.getInstance().font.width("$label >"), CONTROL_HEIGHT, Component.literal(label)) {

	override fun onPress(input: InputWithModifiers) = action()

	override fun extractContents(graphics: GuiGraphicsExtractor) {
		val font = Minecraft.getInstance().font
		val top = y + (height - 7) / 2
		graphics.text(font, "${message.string} >", x, top, Colors.MAIN)
		if (isLit) graphics.fill(x, top + 9, x + font.width(message) - 1, top + 10, Colors.MAIN)
	}

	override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
}

/**
 * The top of something that unfolds, all of it a button. It shows an arrow, to the right while folded
 * and down while open. The text next to that is up to its owner.
 */
internal class FoldButton(private val isOpen: () -> Boolean, private val action: () -> Unit) : AbstractButton(0, 0, 0, 0, Component.literal("Expand")) {
	/** Tells the narrator what a click does. */
	fun update() {
		message = Component.literal(if (isOpen()) "Collapse" else "Expand")
	}

	/** How far down the middle of the arrow is, when that is not halfway. */
	var arrowMiddle: Int? = null

	override fun onPress(input: InputWithModifiers) = action()

	override fun extractContents(graphics: GuiGraphicsExtractor) {
		if (isLit) graphics.fill(x, y, right, bottom, Colors.HOVER)
		val color = if (isLit) Colors.MAIN else Colors.TEXT_MUTED
		val left = x + ARROW_LEFT
		val middle = y + (arrowMiddle ?: (height / 2))
		for (step in -3..3) {
			val depth = 3 - abs(step)
			// The same arrow, once on its side.
			if (isOpen()) graphics.fill(left + 3 + step, middle - 2 + depth, left + 4 + step, middle + depth, color)
			else graphics.fill(left + 1 + depth, middle + step, left + 3 + depth, middle + step + 1, color)
		}
	}

	override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)

	companion object {
		private const val ARROW_LEFT = 5

		/** How far from its left side there is room for text. */
		const val TEXT_LEFT = 18
	}
}

/** A button in the menu's own flat style. */
internal open class FlatButton(label: String, width: Int, height: Int = CONTROL_HEIGHT, private val action: () -> Unit) :
	AbstractButton(0, 0, width, height, Component.literal(label)) {

	override fun onPress(input: InputWithModifiers) = action()

	override fun extractContents(graphics: GuiGraphicsExtractor) {
		graphics.fill(x + 1, y + 1, right - 1, bottom - 1, if (isLit) Colors.MAIN_DARK else Colors.CONTROL)
		graphics.outline(x, y, width, height, if (isLit) Colors.MAIN else Colors.CONTROL_BORDER)
		drawLabel(graphics, Colors.TEXT)
	}

	override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
}

/** Resets a lot at once, so it asks first: only a second click within a few seconds does it. */
internal class ResetButton(private val label: String, explanation: String, private val reset: () -> Unit) : FlatButton(label, WIDTH, action = {}) {
	private var askedAt = 0L

	private val isAsking get() = askedAt > 0 && Util.getMillis() - askedAt < ASK_MS

	init {
		setTooltip(Tooltip.create(Component.literal(explanation)))
		setTooltipDelay(Duration.ofMillis(600))
	}

	fun cancel() {
		askedAt = 0
	}

	override fun onPress(input: InputWithModifiers) {
		if (isAsking) {
			cancel()
			reset()
		} else askedAt = Util.getMillis()
	}

	override fun extractContents(graphics: GuiGraphicsExtractor) {
		message = Component.literal(if (isAsking) "Are you sure?" else label)
		super.extractContents(graphics)
		if (isAsking) graphics.outline(x, y, width, height, Colors.RED)
	}

	private companion object {
		const val WIDTH = 86
		const val ASK_MS = 4000
	}
}

/** Shows the current choice and goes to the next one when pressed. */
internal class ChoiceButton(private val option: Option.Choice) :
	FlatButton("", CONTROL_WIDTH, action = { option.set((option.get() + 1) % option.labels.size) }) {

	override fun extractContents(graphics: GuiGraphicsExtractor) {
		message = Component.literal(option.labels[option.get()])
		super.extractContents(graphics)
	}

	override fun createNarrationMessage(): MutableComponent =
		wrapDefaultNarrationMessage(Component.literal("${option.name}: ${option.labels[option.get()]}"))
}

/**
 * The on/off switch at the end of a row. It always shows the current value, also when a command
 * changes it. Switched on but not [allowed] to run, it is a darker blue.
 */
internal class SwitchButton(private val option: Option.Switch, private val allowed: () -> Boolean = { true }) :
	AbstractButton(0, 0, WIDTH, 14, Component.literal(option.name)) {

	companion object {
		const val WIDTH = 28
	}

	override fun onPress(input: InputWithModifiers) = option.set(!option.get())

	override fun extractContents(graphics: GuiGraphicsExtractor) {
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

	override fun extractContents(graphics: GuiGraphicsExtractor) {
		if (isOpen()) graphics.fill(x, y, right, bottom, Colors.SELECTED)
		else if (isLit) graphics.fill(x, y, right, bottom, Colors.HOVER)
		if (isLit && !isHovered()) graphics.outline(x, y, width, height, Colors.MAIN)
		val font = Minecraft.getInstance().font
		graphics.text(font, message, x + 6, y + (height - 7) / 2, if (isOpen()) Colors.TEXT else Colors.TEXT_MUTED)
		graphics.text(font, count(), x + 10 + font.width(message), y + (height - 7) / 2, Colors.TEXT_MUTED)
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

	override fun extractContents(graphics: GuiGraphicsExtractor) {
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

	override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor) {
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

	override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor) {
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
 * A line with a mark for every step and a handle on the chosen one. Above its middle is what the step is called, and under it what the ends mean.
 * Pressing it also calls [choose]. While something else [isChosen] it is gray.
 */
internal class StepSlider(private val option: Option.Steps, private val isChosen: () -> Boolean, private val choose: () -> Unit) :
	AbstractWidget(0, 0, WIDTH, HEIGHT, Component.literal(option.name)) {

	private val first get() = x + EDGE

	private fun stepAt(at: Double): Int = ((at - first) / LENGTH * (option.count - 1)).roundToInt().coerceIn(0, option.count - 1)

	private fun change(step: Int) {
		choose()
		if (step != option.get()) option.set(step)
	}

	override fun onClick(event: MouseButtonEvent, doubleClick: Boolean) = change(stepAt(event.x))
	override fun onDrag(event: MouseButtonEvent, dx: Double, dy: Double) = change(stepAt(event.x))

	override fun keyPressed(event: KeyEvent): Boolean {
		val by = if (event.isLeft) -1 else if (event.isRight) 1 else return super.keyPressed(event)
		change((option.get() + by).coerceIn(0, option.count - 1))
		return true
	}

	override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor) {
		val font = Minecraft.getInstance().font
		val chosen = isChosen()
		val lit = isHovered() || isFocused
		graphics.text(font, option.start, x, y + 24, Colors.TEXT_MUTED)
		graphics.text(font, option.end, first + LENGTH + EDGE + 2 - font.width(option.end), y + 24, Colors.TEXT_MUTED)
		val name = option.stepName()
		graphics.text(font, name, first + (LENGTH - font.width(name)) / 2 + 1, y, if (chosen) option.color(option.get().toFloat()) else Colors.GRAY)

		val middle = y + HEIGHT / 2
		val length = LENGTH
		fun color(at: Int) = if (chosen) option.color((at - first).toFloat() / length * (option.count - 1)) else Colors.GRAY
		for (at in first..first + length) graphics.fill(at, middle, at + 1, middle + 1, color(at))
		for (step in 0 until option.count) (first + length * step / (option.count - 1)).let { graphics.fill(it, middle - 2, it + 1, middle + 3, color(it)) }
		val handle = first + length * option.get() / (option.count - 1)
		graphics.fill(handle - 3, middle - 5, handle + 4, middle + 6, if (chosen) color(handle) else Colors.CONTROL)
		graphics.outline(handle - 3, middle - 5, 7, 11, if (lit) Colors.TEXT else Colors.CONTROL_BORDER)
		handleCursor(graphics)
	}

	override fun updateWidgetNarration(output: NarrationElementOutput) =
		output.add(NarratedElementType.TITLE, Component.literal("${option.name}: ${option.stepName()}, ${option.get() + 1} of ${option.count}"))

	companion object {
		const val HEIGHT = 32
		private const val LENGTH = 124

		/** Room for the handle at both ends. */
		private const val EDGE = 4

		/** With some room after it, to stand apart from the buttons for something else. */
		private const val WIDTH = LENGTH + 1 + 2 * EDGE + 9
	}
}

/**
 * A text box that can be typed in as soon as it is chosen. When the arrow keys got there, the game's own first wants Enter, and
 * here Enter applies what is typed.
 */
internal open class TextBox(width: Int, name: String, before: EditBox? = null) :
	EditBox(Minecraft.getInstance().font, 0, 0, width, CONTROL_HEIGHT, before, Component.literal(name)) {

	override fun setFocused(focused: Boolean) {
		super.setFocused(focused)
		setCanChangeValue(true)
	}
}

/**
 * Edits an [Option.Line]. The text is applied on Enter or when the field is left, never while typing:
 * a half-typed packet name matches far more packets than the finished one. It is orange until it is
 * applied, and red when it was refused.
 */
internal class LineBox(private val option: Option.Line, width: Int) : TextBox(width, option.name) {

	/** What the box held when it was last in step with the option. Only text typed since then is applied. */
	private var applied = option.text

	/** Whether what is typed was refused. */
	var isWrong = false
		private set

	init {
		// A longer list would be cut off, and then saved like that.
		setMaxLength(Int.MAX_VALUE)
		value = applied
		setHint(Component.literal(option.empty).withStyle(DEFAULT_HINT_STYLE))
		setResponder {
			isWrong = false
			setTextColor(if (it == applied) DEFAULT_TEXT_COLOR else Colors.ORANGE)
		}
	}

	fun apply() {
		if (value == applied) return
		isWrong = !option.accept(value)
		if (isWrong) setTextColor(Colors.RED) else refresh()
	}

	/** Shows the option's value and forgets what was typed. */
	fun refresh() {
		applied = option.text
		value = applied
	}

	override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor) {
		// Something else changed it. Not while typing, that would take the text away.
		if (value == applied && option.text != applied) refresh()
		super.extractWidgetRenderState(graphics)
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
