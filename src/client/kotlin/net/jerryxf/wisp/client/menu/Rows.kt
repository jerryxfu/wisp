package net.jerryxf.wisp.client.menu

import net.jerryxf.wisp.client.baritone.BaritoneSetting
import net.jerryxf.wisp.client.baritone.SettingGroup
import net.jerryxf.wisp.client.settings.Feature
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.Option
import net.jerryxf.wisp.client.settings.ServerAccess
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.ContainerObjectSelectionList
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style

/** The scrolling part of [WispScreen]. Rows can differ in height. */
internal class RowList(minecraft: Minecraft, width: Int, height: Int, x: Int, y: Int) :
	ContainerObjectSelectionList<Row>(minecraft, width, height, y, 24) {

	init {
		this.x = x
		centerListVertically = false
	}

	override fun getRowWidth(): Int = width - 16
	override fun scrollBarX(): Int = right - 6

	fun show(rows: List<Row>) {
		val scroll = scrollAmount()
		clearEntries()
		for (row in rows) addEntry(row, row.wantedHeight)
		setScrollAmount(scroll)
		if (focused !in rows) focused = null
	}

	override fun extractItem(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float, entry: Row) {
		if (entry.hasLine && entry !== children().first()) graphics.horizontalLine(entry.x, entry.x + entry.width - 1, entry.y, Colors.LINE)
		super.extractItem(graphics, mouseX, mouseY, a, entry)
	}

	// A click on "Remove" takes its own row away, and vanilla then tries to focus that row.
	override fun setFocused(focused: GuiEventListener?) = super.setFocused(focused?.takeIf { it in children() })
}

/** Texts on the left, controls on the right. */
internal abstract class Row(private val indent: Int, private val controls: List<AbstractWidget>) :
	ContainerObjectSelectionList.Entry<Row>() {

	enum class Shade { PLAIN, LIGHT }

	protected val font = Minecraft.getInstance().font

	abstract val wantedHeight: Int

	/** Whether a line separates this row from the one above it. */
	open val hasLine: Boolean get() = false

	protected open val shade: Shade get() = Shade.PLAIN

	/** Between two controls. */
	protected open val gap: Int get() = 6

	/** The height the middle of the controls is at. */
	protected open val controlsMiddle: Int get() = contentYMiddle

	/** Applies text that was typed but not confirmed. Called when the menu closes. */
	open fun apply() {}

	/** [right] is where the controls begin. */
	protected abstract fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int)

	override fun children(): List<AbstractWidget> = controls
	override fun narratables(): List<AbstractWidget> = controls

	override fun extractContent(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, hovered: Boolean, a: Float) {
		if (shade == Shade.LIGHT) graphics.fill(x, y, x + width, y + height, Colors.UNFOLDED)

		var right = contentRight - 4
		for (control in controls.asReversed()) {
			right -= control.width
			control.x = right
			control.y = controlsMiddle - control.height / 2
			control.extractRenderState(graphics, mouseX, mouseY, a)
			right -= gap
		}
		extractText(graphics, contentX + 4 + indent, right)
	}
}

/**
 * What the rows need to know from the screen they are on. An `owner` is what unfolds: a [Feature] or
 * a [SettingGroup].
 */
internal interface RowContext {
	val words: SearchWords
	fun isUnfolded(owner: Any): Boolean
	fun fold(owner: Any, unfold: Boolean)

	/** While something is unfolded, the rest is dimmed. */
	val anyUnfolded: Boolean
}

/**
 * A row that unfolds the ones that belong to it, with a click anywhere except on its [others]. While
 * something else is unfolded it is dimmed, but its arrow is not.
 */
internal abstract class HeadRow private constructor(
	private val owner: Any, protected val context: RowContext, private val others: List<AbstractWidget>, private val fold: FoldButton,
) : Row(0, listOf(fold) + others) {

	constructor(owner: Any, context: RowContext, others: List<AbstractWidget> = emptyList()) :
		this(owner, context, others, FoldButton({ context.isUnfolded(owner) }) { context.fold(owner, !context.isUnfolded(owner)) })

	override val hasLine get() = true

	/** Where the name is, for the arrow to be next to it. Null for halfway. */
	protected open val nameMiddle: Int? get() = null

	fun updateFoldButton() = fold.update()

	override fun extractContent(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, hovered: Boolean, a: Float) {
		val isUnfolded = context.isUnfolded(owner)
		if (isUnfolded) graphics.fill(x, y, x + width, y + height, Colors.UNFOLDED)
		var right = contentRight - 4
		for (control in others.asReversed()) {
			right -= control.width
			control.setPosition(right, controlsMiddle - control.height / 2)
			control.extractRenderState(graphics, mouseX, mouseY, a)
			right -= gap
		}
		extractText(graphics, x + FoldButton.TEXT_LEFT, right)
		if (!isUnfolded && context.anyUnfolded) graphics.fill(x, y, x + width, y + height, Colors.DIMMED)
		fold.setRectangle((if (others.isEmpty()) x + width else right) - x, height, x, y)
		fold.arrowMiddle = nameMiddle
		fold.extractRenderState(graphics, mouseX, mouseY, a)
	}
}

/** A feature: name, how many of its options are on, description, and its switch. It unfolds its options. */
internal class FeatureRow(private val feature: Feature, width: Int, context: RowContext) :
	HeadRow(feature, context, listOf(SwitchButton(feature.enabled, feature::allowed))) {

	// The arrow and the switch take about 60 pixels and "Off here" 50 more.
	private val description = font.splitter.splitLines(feature.description, width - 115, Style.EMPTY).map { it.string }

	override val wantedHeight = 20 + description.size * 10
	override val nameMiddle get() = nameTop - y + 3
	private val nameTop get() = contentYMiddle - (10 + description.size * 10) / 2

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		val top = nameTop
		context.words.draw(graphics, font, feature.name, left, top, Colors.TEXT)
		val options = feature.options.mapNotNull { it.isOn }
		if (options.isNotEmpty()) {
			graphics.text(font, "(${options.count { it }}/${options.size})", left + font.width(feature.name) + 5, top, Colors.TEXT_MUTED)
		}
		description.forEachIndexed { index, line -> context.words.draw(graphics, font, line, left, top + 11 + index * 10, Colors.TEXT_MUTED) }

		// Not in a world there is no "here" yet.
		if (!feature.allowed && (MasterSwitch.mode != MasterSwitch.Mode.AUTO || ServerAccess.place != ServerAccess.Place.NOWHERE)) {
			val tag = if (MasterSwitch.mode == MasterSwitch.Mode.AUTO) "Off here" else "Off"
			graphics.text(font, tag, right - font.width(tag), contentYMiddle - 4, Colors.ORANGE)
		}
	}
}

/** A group of Baritone's settings: name, how many there are, and how many are not at their default. */
internal class GroupRow(private val group: SettingGroup, context: RowContext) :
	HeadRow(group, context) {

	override val wantedHeight = 25

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		val y = contentYMiddle - 4
		context.words.draw(graphics, font, group.name, left, y, Colors.TEXT)
		val count = "(${group.settings.size})"
		val countLeft = left + font.width(group.name) + 5
		graphics.text(font, count, countLeft, y, Colors.TEXT_MUTED)
		if (group.changed > 0) graphics.text(font, "${group.changed} changed", countLeft + font.width(count) + 5, y, Colors.MAIN)
	}
}

/** One option of an unfolded feature. */
internal class OptionRow(private val option: Option, private val context: RowContext) : Row(12, controls(option)) {
	override val wantedHeight = 21
	override val shade get() = Shade.LIGHT
	override val gap get() = if (option is Option.Choice) 1 else super.gap

	override fun apply() {
		(children().singleOrNull() as? LineBox)?.apply()
	}

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		context.words.draw(graphics, font, font.plainSubstrByWidth(option.name, right - left), left, contentYMiddle - 4, Colors.TEXT_MUTED)
	}
}

/** A feature has few choices, so they are all next to each other. */
private fun controls(option: Option): List<AbstractWidget> =
	if (option !is Option.Choice) listOf(control(option))
	else option.labels.mapIndexed { index, label ->
		SegmentButton({ label }, SegmentButton.widthFor(label, 6), CONTROL_HEIGHT, chosen = { option.get() == index }) { option.set(index) }
	}

private fun control(option: Option): AbstractWidget = when (option) {
	is Option.Switch -> SwitchButton(option)
	is Option.Slider -> OptionSlider(option)
	is Option.Choice -> ChoiceButton(option)
	is Option.Words -> LineBox(option, CONTROL_WIDTH)
	is Option.Text -> LineBox(option, if (option.isLong) CONTROL_WIDTH else SHORT_CONTROL_WIDTH)
}

/**
 * One of Baritone's settings. While it is not at its default, its name is in the main color and a
 * button puts it back. When the window is too small for the name, the controls go below it.
 */
internal class SettingRow private constructor(
	private val setting: BaritoneSetting, width: Int, private val context: RowContext,
	private val control: AbstractWidget, private val reset: FlatButton, private val swatch: Swatch?,
) : Row(INDENT, listOfNotNull(reset, swatch, control)) {

	constructor(setting: BaritoneSetting, width: Int, context: RowContext) : this(setting, width, context, control(setting.option))

	private constructor(setting: BaritoneSetting, width: Int, context: RowContext, control: AbstractWidget) : this(
		setting, width, context, control,
		FlatButton("Reset", 40) {
			setting.reset()
			// Leaving the text box would otherwise apply what was typed in it.
			(control as? LineBox)?.refresh()
		},
		setting.color?.let(::Swatch),
	)

	private val name = setting.option.name
	private val ownName = setting.option.key.takeIf { it != name }

	// Also counts the button while it is hidden, so that the text does not move when it appears.
	private val room = width - INDENT - 12 - children().sumOf { it.width + 6 }
	private val oneLine = ownName == null || font.width(name) + GAP + font.width(ownName) <= room
	private val controlsBelow = maxOf(font.width(name), font.width(ownName.orEmpty())) > room
	private val textHeight = if (oneLine) 10 else 20

	override val wantedHeight = if (controlsBelow) 11 + textHeight + CONTROL_HEIGHT else 11 + textHeight
	override val shade get() = Shade.LIGHT
	override val controlsMiddle get() = if (controlsBelow) y + height - 4 - CONTROL_HEIGHT / 2 else contentYMiddle

	init {
		reset.visible = setting.isChanged()
		reset.setTooltip(Tooltip.create(Component.literal("Back to ${setting.default.ifEmpty { "none" }}")))
	}

	override fun apply() {
		(control as? LineBox)?.apply()
	}

	override fun extractContent(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, hovered: Boolean, a: Float) {
		reset.visible = setting.isChanged()
		super.extractContent(graphics, mouseX, mouseY, hovered, a)
	}

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		val top = if (controlsBelow) y + 5 else contentYMiddle - textHeight / 2 + 1
		context.words.draw(graphics, font, name, left, top, if (setting.isChanged()) Colors.MAIN else Colors.TEXT)
		if (ownName != null) {
			if (oneLine) context.words.draw(graphics, font, ownName, left + font.width(name) + GAP, top, Colors.TEXT_MUTED)
			else context.words.draw(graphics, font, ownName, left, top + 10, Colors.TEXT_MUTED)
		}
	}

	private companion object {
		const val INDENT = 12
		const val GAP = 6
	}
}

/** A server on the list. */
internal class ServerRow(private val server: String, private val words: SearchWords, remove: () -> Unit) :
	Row(0, listOf(FlatButton("Remove", 60, action = remove))) {
	override val wantedHeight = 22
	override val hasLine get() = true

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		words.draw(graphics, font, font.plainSubstrByWidth(server, right - left), left, contentYMiddle - 4, Colors.TEXT)
		if (server == ServerAccess.address) {
			graphics.text(font, "You are here", left + font.width(server) + 8, contentYMiddle - 4, Colors.GREEN)
		}
	}
}

/** Adds a server by typing its address. */
internal class AddServerRow private constructor(private val box: AddressBox, add: () -> Unit) :
	Row(0, listOf(box, FlatButton("Add", 60, action = add))) {

	constructor(width: Int, added: (String) -> Unit) : this(AddressBox(width - 80, added))
	private constructor(box: AddressBox) : this(box, box::submit)

	override val wantedHeight = 24

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {}

	class AddressBox(width: Int, private val added: (String) -> Unit) :
		EditBox(Minecraft.getInstance().font, width, CONTROL_HEIGHT, Component.literal("Server address")) {

		init {
			setMaxLength(255)
			setHint(Component.literal("Server address").withStyle(DEFAULT_HINT_STYLE))
			setResponder { setTextColor(DEFAULT_TEXT_COLOR) }
		}

		fun submit() {
			val server = ServerAccess.parse(value)
			if (server == null) {
				setTextColor(Colors.ORANGE)
				return
			}
			value = ""
			added(server)
		}

		override fun keyPressed(event: KeyEvent): Boolean {
			if (isFocused && event.isConfirmation) {
				submit()
				return true
			}
			return super.keyPressed(event)
		}
	}
}

/** Plain text, for an empty list. */
internal class NoteRow(text: String, width: Int) : Row(0, emptyList()) {
	private val lines = font.split(Component.literal(text), width - 16)

	override val wantedHeight = 12 + lines.size * 10

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		lines.forEachIndexed { index, line -> graphics.text(font, line, left, contentY + 4 + index * 10, Colors.TEXT_MUTED) }
	}
}
