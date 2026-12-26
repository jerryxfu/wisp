package net.jerryxf.wisp.client.menu

import net.jerryxf.wisp.client.net.LatestPacket
import net.jerryxf.wisp.client.net.OwnPackets
import net.jerryxf.wisp.client.net.PacketForm
import net.jerryxf.wisp.client.net.PacketKind
import net.jerryxf.wisp.client.net.PacketValue
import net.jerryxf.wisp.client.net.SavedPacket
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.Option
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import kotlin.math.min

/**
 * Over [WispScreen]: what is in the latest packet of a kind, or in a [saved] one. One that the player
 * can send, they can also change, send and save here.
 */
internal class PacketScreen(private val parent: Screen, private val kind: PacketKind, private var saved: SavedPacket? = null) : Screen(Component.literal(kind.name)) {
	private val latest: LatestPacket? = kind.latest
	private var problem: String? = null

	/** Null when there is nothing to show. */
	private val form: PacketForm? = run {
		var opened: PacketForm? = null
		val packet = saved
		if (packet != null) problem = OwnPackets.attempt { opened = packet.open() }
		else opened = latest?.let { PacketForm.of(it.packet) } ?: if (kind.sent && minecraftIsInWorld) PacketForm.empty(kind) else null
		opened
	}

	private val source: String = when {
		saved != null -> "Saved as ${saved!!.name}"
		latest != null -> "Values from the latest packet"
		form != null -> "Not seen yet. These are default values."
		kind.sent && minecraftIsInWorld -> "Wisp has to see this packet once first"
		minecraftIsInWorld -> "Not seen yet"
		else -> "Join a world first"
	}

	private var times = saved?.times ?: 1
	private var typedName = saved?.name.orEmpty()

	/** What the last button did. */
	private var message: Pair<String, Int>? = problem?.let { it to Colors.ORANGE }

	private lateinit var list: RowList
	private var rows = emptyList<Row>()
	private var timesBox: LineBox? = null
	private var left = 0
	private var right = 0
	private var top = 0
	private var bottom = 0

	private val minecraftIsInWorld: Boolean get() = Minecraft.getInstance().connection != null
	private val whyOff: String?
		get() = when {
			!canSend || MasterSwitch.allowsRestricted -> null
			MasterSwitch.mode == MasterSwitch.Mode.AUTO -> "Sending is off here: this server is not on your safelist"
			else -> "Sending is off: the master switch is on ${MasterSwitch.mode.label}"
		}
	private val canSend get() = kind.sent && form != null

	override fun init() {
		if (parent.width != width || parent.height != height) parent.resize(width, height)
		val boxWidth = min(width - 16, 380)
		left = (width - boxWidth) / 2
		right = left + boxWidth
		val listLeft = left + 6
		val listWidth = boxWidth - 12

		list = RowList(minecraft, listWidth, 0, listLeft, 0)
		rows = form?.values.orEmpty().map(::row)
			.ifEmpty { listOf(NoteRow(if (form == null) source else "This packet is empty.", list.rowWidth)) }
		// As high as it has to be, and scrolling when that does not fit.
		val foot = if (canSend) FOOT else 18
		val listHeight = min(rows.sumOf { it.wantedHeight } + 6, height - 16 - HEAD - foot)
		top = (height - HEAD - listHeight - foot) / 2
		bottom = top + HEAD + listHeight + foot
		list.updateSizeAndPosition(listWidth, listHeight, listLeft, top + HEAD)
		addRenderableWidget(list)
		list.show(rows)

		val close = FlatButton("Close", 44) { onClose() }
		val log = SegmentButton({ "Log" }, 30, CONTROL_HEIGHT, { kind.log }) { kind.log = !kind.log }
		val pin = SegmentButton({ "Pin" }, 30, CONTROL_HEIGHT, { kind.pinned }) { kind.pinned = !kind.pinned }
		log.setTooltip(Tooltip.create(Component.literal("Shows every one in chat.")))
		pin.setTooltip(Tooltip.create(Component.literal("Shows it on the panel next to your inventory.")))
		val head = listOf(pin, log, close)
		PacketControls.place(head, right - 6 - PacketControls.width(head, 4), top + 6, 4)
		head.forEach(::addRenderableWidget)

		if (canSend) addFoot()
	}

	private fun row(value: PacketValue): Row = when {
		!canSend || !value.canChange && !value.canBeAuto -> ReadRow(value, list.rowWidth)
		value.choices != null -> ChoiceRow(value, list.rowWidth)
		else -> ValueRow(value)
	}

	private fun addFoot() {
		val y = bottom - 41
		val name = EditBox(font, 110, CONTROL_HEIGHT, Component.literal("Name"))
		name.setMaxLength(40)
		name.value = typedName
		// What it is called when nothing is typed.
		name.setHint(Component.literal(font.fit(saved?.name ?: OwnPackets.freeName(kind), 100)).withStyle(EditBox.DEFAULT_HINT_STYLE))
		name.setResponder { typedName = it }
		val start = listOfNotNull(
			name, FlatButton("Save", 40) { save() },
			saved?.let { packet -> FlatButton("Delete", 46) { OwnPackets.delete(packet); onClose() } },
		)
		PacketControls.place(start, left + 6, y, 4)
		start.forEach(::addRenderableWidget)

		timesBox = LineBox(
			Option.Text("times", "Times", get = { times.toString() }, set = { typed ->
				val number = typed.trim().toIntOrNull()?.takeIf { it in OwnPackets.TIMES }
				if (number != null) times = number
				number != null
			}),
			34,
		)
		val end = listOf(timesBox!!, FlatButton("Send", 46) { send() })
		PacketControls.place(end, right - 6 - PacketControls.width(end, 4), y, 4)
		end.forEach(::addRenderableWidget)
	}

	/** Buttons use what is typed, also when Enter was not pressed. */
	private fun applyTyped(): Boolean {
		rows.forEach(Row::apply)
		timesBox?.apply()
		val wrong = rows.filterIsInstance<ValueRow>().firstOrNull { it.isWrong }
		if (wrong != null) message = "${wrong.value.name}: this value is not valid" to Colors.RED
		else if (timesBox?.isWrong == true) message = "Times has to be between 1 and ${OwnPackets.TIMES.last}" to Colors.RED
		else return true
		return false
	}

	private fun send() {
		if (!applyTyped()) return
		val problem = OwnPackets.send(form!!, times)
		message = if (problem != null) problem to Colors.ORANGE else (if (times == 1) "Sent" else "Sent $times times") to Colors.GREEN
	}

	private fun save() {
		if (!applyTyped()) return
		val problem = OwnPackets.attempt { saved = OwnPackets.save(typedName, kind, form!!, times, instead = saved) }
		message = if (problem != null) problem to Colors.ORANGE else "Saved. Find it under Saved or next to your inventory." to Colors.GREEN
		if (problem == null) {
			// It can have got its name just now, and it can be deleted from here on.
			typedName = saved!!.name
			rebuildWidgets()
		}
	}

	/** The menu stays visible behind it, but darker. */
	override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
		super.extractBackground(graphics, mouseX, mouseY, a)
		parent.extractRenderState(graphics, -1, -1, a)
		graphics.nextStratum()
		graphics.fill(0, 0, width, height, Colors.DIMMED)
		graphics.fill(left, top, right, bottom, BACKGROUND)
		graphics.outline(left - 1, top - 1, right - left + 2, bottom - top + 2, Colors.MAIN_DARK)
	}

	override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
		super.extractRenderState(graphics, mouseX, mouseY, a)
		val room = right - left - 12
		graphics.text(font, font.fit("${kind.arrow} ${kind.name}", room - 116), left + 6, top + 7, Colors.MAIN)
		graphics.text(font, font.fit(kind.words, room - 116), left + 6, top + 18, Colors.TEXT)
		graphics.text(font, font.fit(source, room), left + 6, top + 31, Colors.TEXT_MUTED)
		timesBox?.let { graphics.text(font, "Times", it.x - font.width("Times") - 4, it.y + 5, Colors.TEXT_MUTED) }
		(message ?: whyOff?.let { it to Colors.ORANGE })?.let { (text, color) -> graphics.text(font, font.fit(text, room), left + 6, bottom - 14, color) }
	}

	override fun onClose() = minecraft.gui.setScreen(parent)

	private companion object {
		const val HEAD = 45
		const val FOOT = 48
		const val BACKGROUND = 0xF8121212.toInt()
	}
}

/** One value to change. The number of a menu can be filled in when it is sent. */
internal class ValueRow private constructor(val value: PacketValue, private val control: AbstractWidget?, controls: List<AbstractWidget>) : Row(0, controls) {
	constructor(value: PacketValue) : this(value, control(value))
	private constructor(value: PacketValue, control: AbstractWidget?) : this(value, control, listOfNotNull(control) + auto(value))

	override val wantedHeight = 21
	override val hasLine get() = true
	override val gap get() = 4

	val isWrong: Boolean get() = !value.auto && (control as? LineBox)?.isWrong == true

	override fun apply() {
		if (!value.auto) (control as? LineBox)?.apply()
	}

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		if (value.canBeAuto) control?.visible = !value.auto
		graphics.text(font, font.fit(value.name, right - left), left, contentYMiddle - 4, if (value.isChanged) Colors.MAIN else Colors.TEXT)
		// What cannot be typed stays as it was in the packet this was made from.
		if (control == null && !value.auto) graphics.text(font, font.fit(value.text, right - left - 114), left + 114, contentYMiddle - 4, Colors.TEXT_MUTED)
	}

	private companion object {
		fun control(value: PacketValue): AbstractWidget? =
			if (!value.canChange) null else
			if (value.isSwitch) SwitchButton(Option.Switch(value.name, value.name, get = { value.value == true }, set = { value.change(it.toString()) }))
			else LineBox(Option.Text(value.name, value.name, get = { value.text }, set = value::change), if (value.type.isPrimitive) SHORT_CONTROL_WIDTH else CONTROL_WIDTH)

		fun auto(value: PacketValue): List<AbstractWidget> = if (!value.canBeAuto) emptyList() else listOf(
			SegmentButton({ "Open menu" }, SegmentButton.widthFor("Open menu", 5), CONTROL_HEIGHT, chosen = { value.auto }) { value.auto = !value.auto }
				.also { it.setTooltip(Tooltip.create(Component.literal("Uses the value from the menu that is open when you send it."))) },
		)
	}
}

/** One value with a few choices. All of them are there, on as many lines as that takes. */
internal class ChoiceRow private constructor(private val value: PacketValue, private val lines: List<List<SegmentButton>>) : Row(0, lines.flatten()) {
	constructor(value: PacketValue, width: Int) : this(value, lines(value, width - 130))

	override val wantedHeight = 4 + lines.size * (CONTROL_HEIGHT + 2)
	override val hasLine get() = true

	override fun extractContent(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, hovered: Boolean, a: Float) {
		graphics.text(font, font.fit(value.name, 116), contentX + 4, y + 8, if (value.isChanged) Colors.MAIN else Colors.TEXT)
		lines.forEachIndexed { index, line -> PacketControls.place(line, contentRight - 4 - PacketControls.width(line), y + 3 + index * (CONTROL_HEIGHT + 2)) }
		for (button in children()) button.extractRenderState(graphics, mouseX, mouseY, a)
	}

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {}

	private companion object {
		fun lines(value: PacketValue, room: Int): List<List<SegmentButton>> {
			val lines = ArrayList<ArrayList<SegmentButton>>()
			for (choice in value.choices!!) {
				val button = SegmentButton({ choice }, SegmentButton.widthFor(choice, 5), CONTROL_HEIGHT, chosen = { value.text == choice }) { value.change(choice) }
				val last = lines.lastOrNull()
				if (last != null && PacketControls.width(last + button) <= room) last += button else lines += arrayListOf(button)
			}
			return lines
		}
	}
}

/** One value to read. */
internal class ReadRow(private val value: PacketValue, width: Int) : Row(0, emptyList()) {
	private val lines = font.splitter.splitLines(value.text, width - 130, Style.EMPTY).map { it.string }.take(MAX_LINES)

	override val wantedHeight = 8 + lines.size.coerceAtLeast(1) * 10
	override val hasLine get() = true

	override fun extractText(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		graphics.text(font, font.fit(value.name, 110), left, y + 5, Colors.TEXT_MUTED)
		lines.forEachIndexed { index, line -> graphics.text(font, line, left + 114, y + 5 + index * 10, Colors.TEXT) }
	}

	private companion object {
		const val MAX_LINES = 8
	}
}
