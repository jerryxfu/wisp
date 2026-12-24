package net.jerryxf.wisp.client.menu

import net.jerryxf.wisp.client.settings.Feature
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.Option
import net.jerryxf.wisp.client.settings.ServerAccess
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.ContainerObjectSelectionList
import net.minecraft.client.gui.components.EditBox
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

	enum class Shade { PLAIN, LIGHT, DARK }

	protected val font = Minecraft.getInstance().font

	abstract val wantedHeight: Int

	/** Whether a line separates this row from the one above it. */
	open val hasLine: Boolean get() = false

	protected open val shade: Shade get() = Shade.PLAIN

	/** The control that stays bright in a [Shade.DARK] row. */
	protected open val bright: AbstractWidget? get() = null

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
			control.y = contentYMiddle - control.height / 2
			if (control !== bright) control.extractRenderState(graphics, mouseX, mouseY, a)
			right -= 6
		}
		extractText(graphics, contentX + 4 + indent, right)

		if (shade == Shade.DARK) graphics.fill(x, y, x + width, y + height, Colors.DIMMED)
		bright?.extractRenderState(graphics, mouseX, mouseY, a)
	}
}

/** What the rows need to know from the screen they are on. */
internal interface RowContext {
	val words: SearchWords
	fun isUnfolded(feature: Feature): Boolean
	fun fold(feature: Feature, unfold: Boolean)

	/** While something is unfolded, the rest is dimmed. */
	val anyUnfolded: Boolean
}

/** A feature: name, how many of its options are on, description, a button that unfolds the options, and its switch. */
internal class FeatureRow private constructor(
	private val feature: Feature, width: Int, private val context: RowContext, private val foldButton: FlatButton?,
) : Row(0, listOfNotNull(foldButton, SwitchButton(feature.enabled, feature::allowed))) {

	constructor(feature: Feature, width: Int, context: RowContext) : this(feature, width, context, foldButton(feature, context))

	// The controls take about 100 pixels and "Off here" 50 more.
	private val description = font.splitter.splitLines(feature.description, width - 170, Style.EMPTY).map { it.string }

	override val wantedHeight = 20 + description.size * 10
	override val hasLine get() = true
	override val bright get() = foldButton
	override val shade
		get() = when {
			context.isUnfolded(feature) -> Shade.LIGHT
			context.anyUnfolded -> Shade.DARK
			else -> Shade.PLAIN
		}

	fun updateFoldButton() {
		foldButton?.message = Component.literal(if (context.isUnfolded(feature)) "Collapse" else "Expand")
	}

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		val top = contentYMiddle - (10 + description.size * 10) / 2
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

	private companion object {
		fun foldButton(feature: Feature, context: RowContext): FlatButton? {
			if (feature.options.isEmpty()) return null
			return FlatButton("", 54) { context.fold(feature, !context.isUnfolded(feature)) }
		}
	}
}

/** One option of an unfolded feature. */
internal class OptionRow(private val option: Option, private val context: RowContext) : Row(12, listOf(control(option))) {
	override val wantedHeight = 21
	override val shade get() = Shade.LIGHT

	/** Applies text that was typed but not confirmed. Called when the menu closes. */
	fun apply() {
		(children().single() as? WordsBox)?.apply()
	}

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		context.words.draw(graphics, font, font.plainSubstrByWidth(option.name, right - left), left, contentYMiddle - 4, Colors.TEXT_MUTED)
	}

	private companion object {
		fun control(option: Option): AbstractWidget = when (option) {
			is Option.Switch -> SwitchButton(option)
			is Option.Slider -> OptionSlider(option)
			is Option.Choice -> ChoiceButton(option)
			is Option.Words -> WordsBox(option)
		}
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
