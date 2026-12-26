package net.jerryxf.wisp.client.menu

import net.jerryxf.wisp.client.baritone.BaritoneSetting
import net.jerryxf.wisp.client.baritone.SettingGroup
import net.jerryxf.wisp.client.health.ServerHealth
import net.jerryxf.wisp.client.health.ServerInfo
import net.jerryxf.wisp.client.protect.CrashProtection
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

	/** Without anything to unfold there is no arrow. */
	protected open val canUnfold: Boolean get() = true

	fun updateFoldButton() {
		fold.visible = canUnfold
		fold.update()
	}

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

/** A feature: name, how many of its options are on, description, and its switch. It unfolds its options. With a page of its own it can also [open] that. */
internal class FeatureRow(private val feature: Feature, width: Int, context: RowContext, open: (() -> Unit)?) :
	HeadRow(feature, context, listOfNotNull(open?.let { LinkButton("Open", it) }, SwitchButton(feature.enabled, feature::allowed))) {

	// The arrow and the switch take about 60 pixels, "Off here" 50 more, and the link 40.
	private val description = font.splitter.splitLines(feature.description, width - (if (open == null) 115 else 155), Style.EMPTY).map { it.string }

	override val canUnfold get() = feature.options.isNotEmpty()
	override val gap get() = 10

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

/** One option of an unfolded feature. In a small window, switches in several columns go below its name. */
internal class OptionRow(private val option: Option, width: Int, private val context: RowContext) : Row(12, controls(option)) {
	private val controlsBelow = option is Option.Switch && option.more.isNotEmpty() && width < ROOM_FOR_COLUMNS

	override val wantedHeight = if ((option as? Option.Choice)?.steps != null) StepSlider.HEIGHT + 7 else if (controlsBelow) 34 else 21
	override val controlsMiddle get() = if (controlsBelow) y + height - 10 else contentYMiddle
	override val shade get() = Shade.LIGHT
	override val gap get() = if (option is Option.Choice) 1 else if (children().size > 1) ColumnsRow.GAP else super.gap

	override fun apply() {
		(children().singleOrNull() as? LineBox)?.apply()
	}

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		var nameLeft = left
		val nameRight = if (controlsBelow) contentRight else right
		val top = if (controlsBelow) y + 5 else contentYMiddle - 4
		(option as? Option.Switch)?.color?.let { color ->
			graphics.fill(left, top - 1, left + SWATCH, top - 1 + SWATCH, color)
			graphics.outline(left, top - 1, SWATCH, SWATCH, Colors.CONTROL_BORDER)
			nameLeft += SWATCH + 5
		}
		context.words.draw(graphics, font, font.plainSubstrByWidth(option.name, nameRight - nameLeft), nameLeft, top, Colors.TEXT_MUTED)
	}

	private companion object {
		const val SWATCH = 9

		/** Three columns and the longest name of a category. */
		const val ROOM_FOR_COLUMNS = 270
	}
}

/** What the columns of switches below it are for. */
internal class ColumnsRow(private val names: List<String>, private val context: RowContext) : Row(12, emptyList()) {
	override val wantedHeight = 17
	override val shade get() = Shade.LIGHT

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		// Each ends where its switch ends.
		var end = contentRight - 4
		for (name in names.asReversed()) {
			context.words.draw(graphics, font, name, end - font.width(name) + 1, y + 6, Colors.TEXT)
			end -= SwitchButton.WIDTH + GAP
		}
	}

	companion object {
		/** Between two switches, so that the names above them fit. */
		const val GAP = 22
	}
}

/** A feature has few choices, so they are all next to each other. */
private fun controls(option: Option): List<AbstractWidget> =
	if (option is Option.Switch) (listOf(option) + option.more).map { SwitchButton(it) }
	else if (option !is Option.Choice) listOf(control(option))
	else {
		val slider = option.steps?.let { StepSlider(it, isChosen = { option.get() == 0 }) { option.set(0) } }
		val buttons = option.labels.mapIndexed { index, label ->
			SegmentButton({ label }, SegmentButton.widthFor(label, 6), CONTROL_HEIGHT, chosen = { option.get() == index }) { option.set(index) }
		}
		if (slider == null) buttons else listOf(slider) + buttons.drop(1)
	}

private fun control(option: Option): AbstractWidget = when (option) {
	is Option.Steps -> StepSlider(option, isChosen = { true }) {}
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
		reset.setTooltip(Tooltip.create(Component.literal("Resets to ${setting.default.ifEmpty { "none" }}.")))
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

/** Something with a name and what there is to know about it now, in three columns. The values have their own color. */
internal class CardRow(private val name: () -> String, private val values: () -> List<Pair<String, Pair<String, Int>>>) : Row(0, emptyList()) {
	override val wantedHeight = 24 + (values().size + COLUMNS - 1) / COLUMNS * LINE

	override fun extractContent(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, hovered: Boolean, a: Float) {
		graphics.fill(x, y, x + width, y + height - 3, Colors.PANEL)
		super.extractContent(graphics, mouseX, mouseY, hovered, a)
	}

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		graphics.text(font, font.fit(name(), right - left), left, y + 6, Colors.MAIN)
		val column = (right - left) / COLUMNS
		values().forEachIndexed { index, (label, value) ->
			val valueLeft = left + index % COLUMNS * column
			val top = y + 20 + index / COLUMNS * LINE
			graphics.text(font, label, valueLeft, top, Colors.TEXT_MUTED)
			graphics.text(font, font.fit(value.first, column - 6), valueLeft, top + 10, value.second)
		}
	}

	private companion object {
		const val COLUMNS = 3
		const val LINE = 25
	}
}

private fun known(value: String?): Pair<String, Int> = if (value == null) "-" to Colors.GRAY_LIGHT else value to Colors.TEXT

/** The server the player is on, and what it tells about itself. Outside a world every value is a dash. */
internal fun serverCard() = CardRow(
	{
		when (ServerAccess.place) {
			ServerAccess.Place.NOWHERE -> "Not in a world"
			ServerAccess.Place.SINGLEPLAYER -> "Singleplayer"
			else -> ServerAccess.address ?: "Server without an address"
		}
	},
	{
		listOf(
			"TPS" to ServerHealth.speedText,
			"Ping" to ServerHealth.pingText,
			"Players" to known(ServerInfo.players),
			"Software" to known(ServerInfo.software),
			"Version" to known(ServerInfo.version),
			"Online mode" to known(ServerInfo.onlineMode?.let { if (it) "On" else "Off" }),
			"Secure chat" to known(ServerInfo.secureChat?.let { if (it) "Required" else "Not required" }),
			"View distance" to known(ServerInfo.viewDistance?.let { "$it chunks" }),
			// In the last column, because in a small window it is as wide as the others.
			"Simulation distance" to known(ServerInfo.simulationDistance?.let { "$it chunks" }),
		)
	},
)

internal fun clientCard() = CardRow({ "Your game" }, ::clientValues)

/** How the game itself is doing: names, and values with their color. */
internal fun clientValues(): List<Pair<String, Pair<String, Int>>> {
	val minecraft = Minecraft.getInstance()
	val inWorld = minecraft.level != null
	val hidden = CrashProtection.hiddenEntities
	return listOf(
		"FPS" to known("${minecraft.fps}"),
		"Memory" to known(CrashProtection.memoryText()),
		"Render distance" to known("${minecraft.options.effectiveRenderDistance} chunks"),
		"Entities" to known(if (inWorld) CrashProtection.count(CrashProtection.totalEntities) else null),
		"Hidden" to if (hidden > 0) CrashProtection.count(hidden) + (if (CrashProtection.freezing) " suspended" else "") to Colors.ORANGE else known(if (inWorld) "0" else null),
		"Particles" to known(if (inWorld) CrashProtection.count(CrashProtection.totalParticles) else null),
	)
}

/** A feature on its own page: its switch, a button to [pin] it to the inventory, and not something that unfolds. */
internal class SwitchRow(private val feature: Feature, pin: Option.Switch, private val words: SearchWords) :
	Row(0, listOf(pinButton(pin), SwitchButton(feature.enabled, feature::allowed))) {

	override val wantedHeight = 30

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		words.draw(graphics, font, feature.name, left, y + 6, Colors.TEXT)
		graphics.text(font, font.fit(feature.description, right - left), left, y + 17, Colors.TEXT_MUTED)
	}
}

private fun pinButton(pin: Option.Switch) = SegmentButton({ "Pin" }, 30, CONTROL_HEIGHT, pin.get) { pin.set(!pin.get()) }
	.also { it.setTooltip(Tooltip.create(Component.literal("Shows a panel next to your inventory."))) }

/** What the player cannot change, next to options they can: a name, its value, and why it is there. */
internal class FixedRow(private val name: String, private val value: () -> String, why: String, width: Int, private val words: SearchWords) : Row(12, emptyList()) {
	private val lines = font.splitter.splitLines(why, width - 28, Style.EMPTY).map { it.string }

	override val wantedHeight = 21 + lines.size * 10
	override val shade get() = Shade.LIGHT

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		words.draw(graphics, font, name, left, y + 7, Colors.TEXT_MUTED)
		val value = value()
		graphics.text(font, value, contentRight - 4 - font.width(value), y + 7, Colors.GRAY)
		lines.forEachIndexed { index, line -> graphics.text(font, line, left, y + 18 + index * 10, Colors.GRAY) }
	}
}

/** The name above a group of features. */
internal class GroupTitleRow(private val title: String) : Row(0, emptyList()) {
	override val wantedHeight = 19

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) = graphics.text(font, title, x + 5, y + 8, Colors.MAIN)
}

/** Unfolds the plugins and mods that were found. Folded it already names the first ones. */
internal class PluginsRow(context: RowContext, private val found: List<ServerInfo.Found>) : HeadRow(PluginsRow, context) {
	override val wantedHeight = 30

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		graphics.text(font, NAME, left, y + 6, Colors.TEXT)
		graphics.text(font, "(${found.size})", left + font.width(NAME) + 5, y + 6, Colors.TEXT_MUTED)
		graphics.text(font, font.fit(found.joinToString(", ") { it.name }, right - left), left, y + 17, Colors.TEXT_MUTED)
	}

	/** Stands for what it unfolds, also after the list was made again. */
	companion object {
		private const val NAME = "Plugins and mods found"
	}
}

/** One plugin or mod, and what shows that it is there. */
internal class PluginRow(private val found: ServerInfo.Found, private val words: SearchWords) : Row(12, emptyList()) {
	override val wantedHeight = 19
	override val shade get() = Shade.LIGHT

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		words.draw(graphics, font, found.name, left, contentYMiddle - 4, Colors.TEXT)
		val from = left + font.width(found.name) + 8
		if (from < right) graphics.text(font, font.fit("from ${found.from}", right - from), from, contentYMiddle - 4, Colors.TEXT_MUTED)
	}
}

/** The name of a part of the page, with a line on what it is. It starts with some room and a thick line, to stand apart from what is above. */
internal class TitleRow(private val title: String, private val detail: String) : Row(0, emptyList()) {
	override val wantedHeight = SPACE + 32

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		graphics.fill(x, y + SPACE, x + width, y + SPACE + 2, Colors.MAIN_DARK)
		graphics.text(font, title, left, y + SPACE + 9, Colors.MAIN)
		graphics.text(font, font.fit(detail, right - left), left, y + SPACE + 20, Colors.TEXT_MUTED)
	}

	private companion object {
		const val SPACE = 14
	}
}

/** A server on the safelist. */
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

/** Plain text, for an empty list or below the options [inFeature]. */
internal class NoteRow(text: String, width: Int, private val inFeature: Boolean = false) : Row(if (inFeature) 12 else 0, emptyList()) {
	private val lines = font.split(Component.literal(text), width - if (inFeature) 28 else 16)

	override val wantedHeight = 12 + lines.size * 10
	override val shade get() = if (inFeature) Shade.LIGHT else Shade.PLAIN

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		lines.forEachIndexed { index, line -> graphics.text(font, line, left, contentY + 4 + index * 10, Colors.TEXT_MUTED) }
	}
}
