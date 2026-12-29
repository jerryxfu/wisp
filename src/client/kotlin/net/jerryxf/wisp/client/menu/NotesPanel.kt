package net.jerryxf.wisp.client.menu

import net.jerryxf.wisp.client.chat.tellPlayer
import net.jerryxf.wisp.client.notes.Note
import net.jerryxf.wisp.client.notes.Notes
import net.jerryxf.wisp.client.notes.dimensionName
import net.jerryxf.wisp.client.settings.Features
import net.jerryxf.wisp.client.settings.Option
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.input.InputWithModifiers
import net.minecraft.network.chat.Component
import net.minecraft.util.Util

/** The notes of this world, with a box for a new one at the bottom. */
object NotesPanel : SidePanel<Note>(
	"notes_panel", "Notes", { Notes.enabled && Notes.panel },
	// The other panels have the other corners.
	{ screenWidth, screenHeight, width, height -> screenWidth - width - 4 to screenHeight - height - 4 },
) {
	private const val SENT_MS = 1000
	private const val GAP = 2

	/** What a note has on the panel. */
	private class Controls(val note: Note) {
		val text = LineBox(Option.Text("text", "Note", { note.text }, { Notes.edit(note, it) }, empty = "no name"), 10).also { it.height = BUTTON }
		val delete = DeleteButton { Notes.delete(note) }
		val mark = FlatButton("Mark", 10, BUTTON) { Notes.mark(note)?.let(::tellPlayer) }
		val send = FlatButton("Send", 10, BUTTON) {
			Notes.send(note)
			sentAt = Util.getMillis()
		}
		val pin = FlatButton("Pin", 10, BUTTON) { Notes.pin(note, !note.pinned) }
		var sentAt = -SENT_MS.toLong()
	}

	private val controls = HashMap<Note, Controls>()

	/** What is typed for a new note. */
	private var draft = ""
	private val newText by lazy { LineBox(Option.Text("draft", "New note", { draft }, { draft = it; true }, empty = "New note"), 10).also { it.height = BUTTON } }
	private val add by lazy { FlatButton("Add", 10, BUTTON) { if (Notes.add(draft) != null) draft = "" } }
	private val addHere by lazy { FlatButton("Add with location", 10, BUTTON) { if (Notes.addHere(draft) != null) draft = "" } }

	override val isShown get() = Notes.enabled && Notes.panel && Features.notes.allowed
	override val items get() = Notes.here
	override val width get() = roomBeside.coerceIn(MIN_WIDTH, 170)
	override val footHeight get() = 2 * BUTTON + GAP + 5

	/** Folded, how many there are is good to know. */
	override val title get() = if (!unfolded && items.isNotEmpty()) "Notes (${items.size})" to false else super.title

	override fun height(item: Note) = 2 * BUTTON + GAP + 7 + if (item.place == null) 0 else 11

	override fun onEnter(box: AbstractWidget) {
		if (box === newText && Notes.add(draft) != null) draft = ""
	}

	override fun place(graphics: GuiGraphicsExtractor, item: Note, left: Int, right: Int, top: Int): List<AbstractWidget> {
		controls.keys.retainAll(items.toSet())
		val row = controls.getOrPut(item) { Controls(item) }
		row.delete.fit()
		row.delete.setPosition(right - row.delete.width, top)
		row.text.width = row.delete.x - GAP - left
		row.text.setPosition(left, top)
		// From the start. It was made before there was a width, and then it only shows the end.
		if (!row.text.isFocused) row.text.moveCursorToStart(false)
		var y = top + BUTTON + GAP
		if (item.place != null) {
			val font = minecraft.font
			graphics.text(font, font.fit("${item.coordinates} ${dimensionName(item.place.dimension)}", right - left), left, y + 1, Colors.MAIN)
			y += 11
		}
		row.mark.message = Component.literal(if (Notes.isMarked(item)) "Unmark" else "Mark")
		row.send.message = Component.literal(if (Util.getMillis() - row.sentAt < SENT_MS) "Sent" else "Send")
		row.pin.message = Component.literal(if (item.pinned) "Unpin" else "Pin")
		val buttons = listOfNotNull(row.mark.takeIf { item.place != null }, row.send, row.pin)
		spread(buttons, left, right, y)
		return listOf(row.text, row.delete) + buttons
	}

	override fun placeFoot(left: Int, right: Int, top: Int): List<AbstractWidget> {
		newText.width = right - left
		newText.setPosition(left, top)
		add.width = 26
		add.setPosition(left, top + BUTTON + GAP)
		addHere.width = right - left - add.width - GAP
		addHere.setPosition(add.right + GAP, top + BUTTON + GAP)
		return listOf(newText, add, addHere)
	}

	/** Next to each other, all as wide. */
	private fun spread(buttons: List<FlatButton>, left: Int, right: Int, top: Int) {
		val step = (right - left + GAP) / buttons.size
		for ((index, button) in buttons.withIndex()) {
			val start = left + index * step
			button.width = if (index == buttons.size - 1) right - start else step - GAP
			button.setPosition(start, top)
		}
	}

	/** Asks first, because a note cannot come back. It gets wider to the left, so the mouse is still on it. */
	private class DeleteButton(private val delete: () -> Unit) : FlatButton("×", SMALL, BUTTON, action = {}) {
		private var askedAt = 0L

		private val isAsking get() = askedAt > 0 && Util.getMillis() - askedAt < ASK_MS

		fun fit() {
			width = if (isAsking) 34 else SMALL
			message = Component.literal(if (isAsking) "Sure?" else "×")
		}

		override fun onPress(input: InputWithModifiers) = if (isAsking) delete() else askedAt = Util.getMillis()

		override fun extractContents(graphics: GuiGraphicsExtractor) {
			super.extractContents(graphics)
			if (isAsking) graphics.outline(x, y, width, height, Colors.RED)
		}

		private companion object {
			const val SMALL = 15
			const val ASK_MS = 3000
		}
	}
}
