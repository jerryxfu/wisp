package net.jerryxf.wisp.client.menu

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.hud.HudPart
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * A panel next to the inventory and every other menu with slots, with a list on it. It can be folded,
 * and dragged by its top.
 *
 * It is not a widget of those screens: they take a click outside their slots, also one on a widget,
 * as throwing away the item on the cursor. So it takes the mouse and the keyboard before they do.
 */
abstract class SidePanel<T>(
	id: String, private val name: String, isOn: () -> Boolean,
	home: (screenWidth: Int, screenHeight: Int, width: Int, height: Int) -> Pair<Int, Int>,
) {
	var unfolded = true

	protected val minecraft: Minecraft get() = Minecraft.getInstance()

	/** Whether it is there now. */
	protected abstract val isShown: Boolean
	protected abstract val width: Int
	protected abstract val items: List<T>
	protected abstract fun height(item: T): Int

	/** Draws the texts of one item, and returns its widgets, in their places. */
	protected abstract fun place(graphics: GuiGraphicsExtractor, item: T, left: Int, right: Int, top: Int): List<AbstractWidget>

	/** The same for what is always at the bottom, with its height. */
	protected open val footHeight: Int get() = 0
	protected open fun placeFoot(left: Int, right: Int, top: Int): List<AbstractWidget> = emptyList()

	/** What is on top. With true it needs attention. */
	protected open val title: Pair<String, Boolean> get() = name to false
	protected open val edge: Int get() = Colors.MAIN

	/** A key that is not typed in a text box. Whether it was used. */
	protected open fun onKey(event: KeyEvent): Boolean = false

	/** All of the top. A click folds the panel, and dragging moves it. */
	private val fold by lazy { FoldButton({ unfolded }) { unfolded = !unfolded } }

	/** The first item that is shown, when they do not all fit. */
	private var first = 0

	/** What is on the panel now, to find what is under the mouse. */
	private var widgets = emptyList<AbstractWidget>()

	/** The one that was pressed, and the text box that gets what is typed. */
	private var pressed: AbstractWidget? = null
	private var focused: LineBox? = null

	/** The mouse button that went down on the panel. What that one does is not for the screen. */
	private var grabbed: Int? = null

	/** Where the top is held, and whether it was dragged since. */
	private var grip: Pair<Double, Double>? = null
	private var dragged = false

	val part = HudPart(
		id, "$name panel", isOn,
		size = { screenHeight -> width to height(screenHeight) },
		home = home,
		sample = { graphics, place -> draw(graphics, place, -1, -1, 0f) },
	)

	private val guard = GuardedElement("$name panel") { graphics, _ ->
		draw(graphics, part.place(graphics.guiWidth(), graphics.guiHeight()), mouseX, mouseY, partialTick)
	}
	private var mouseX = 0
	private var mouseY = 0
	private var partialTick = 0f

	open fun register() = ScreenEvents.AFTER_INIT.register { _, screen, _, _ -> if (screen is AbstractContainerScreen<*>) attach(screen) }

	private fun attach(screen: Screen) {
		letGo()
		ScreenEvents.afterForeground(screen).register { _, graphics, x, y, a ->
			if (isShown) {
				mouseX = x
				mouseY = y
				partialTick = a
				guard.extractRenderState(graphics, DeltaTracker.ZERO)
			}
		}
		ScreenEvents.remove(screen).register { letGo() }
		// These return whether the screen gets it too.
		ScreenMouseEvents.allowMouseClick(screen).register { _, event -> !(isShown && click(screen, event)) }
		ScreenMouseEvents.allowMouseRelease(screen).register { _, event -> !release(event) }
		ScreenMouseEvents.allowMouseDrag(screen).register { _, event, dx, dy -> !drag(screen, event, dx, dy) }
		ScreenMouseEvents.allowMouseScroll(screen).register { _, x, y, _, amount -> !(isShown && scroll(screen, x, y, amount)) }
		ScreenKeyboardEvents.allowKeyPress(screen).register { _, event -> !(isShown && key(screen, event)) }
		ScreenKeyboardEvents.allowCharType(screen).register { _, event ->
			val box = focused
			box?.charTyped(event)
			box == null
		}
	}

	/** Where the widget with this text is, for the tests. [index] picks one when several share the text. */
	fun find(text: String, index: Int = 0): ScreenRectangle? = widgets.filter { it.message.string == text }.getOrNull(index)?.rectangle

	private fun letGo() {
		focus(null)
		pressed = null
		grabbed = null
		grip = null
	}

	private fun focus(box: LineBox?) {
		if (box === focused) return
		focused?.isFocused = false
		focused = box
		box?.isFocused = true
	}

	/** The items that fit, from [first] on. */
	private fun visible(screenHeight: Int): List<T> {
		val items = items
		val room = screenHeight - 8 - HEAD - footHeight
		if (items.sumOf(::height) <= room) {
			first = 0
			return items
		}
		first = first.coerceIn(0, items.size - 1)
		var left = room - MORE
		return items.drop(first).takeWhile {
			left -= height(it)
			left >= 0
		}
	}

	private fun height(screenHeight: Int): Int {
		if (!unfolded) return HEAD
		val visible = visible(screenHeight)
		return HEAD + visible.sumOf(::height) + (if (visible.size < items.size) MORE else 0) + footHeight
	}

	private fun draw(graphics: GuiGraphicsExtractor, place: ScreenRectangle, mouseX: Int, mouseY: Int, a: Float) {
		val font = minecraft.font
		val shown = ArrayList<AbstractWidget>()
		val left = place.left() + EDGE + PAD
		val right = place.right() - PAD
		graphics.fill(place.left(), place.top(), place.right(), place.bottom(), BACKGROUND)
		graphics.fill(place.left(), place.top(), place.left() + EDGE, place.bottom(), edge)

		fold.update()
		fold.setRectangle(place.width() - EDGE, HEAD, place.left() + EDGE, place.top())
		shown += fold
		val (title, urgent) = title
		graphics.text(font, title, fold.x + FoldButton.TEXT_LEFT, place.top() + 7, if (urgent) Colors.ORANGE else Colors.MAIN)

		if (unfolded) {
			var top = place.top() + HEAD
			val visible = visible(graphics.guiHeight())
			for (item in visible) {
				graphics.horizontalLine(place.left() + EDGE, place.right() - 1, top, Colors.LINE)
				shown += place(graphics, item, left, right, top + 4)
				top += height(item)
			}
			if (visible.size < items.size) {
				graphics.text(font, "${first + 1} to ${first + visible.size} of ${items.size}, scroll", left, top + 1, Colors.TEXT_MUTED)
				top += MORE
			}
			if (footHeight > 0) {
				graphics.horizontalLine(place.left() + EDGE, place.right() - 1, top, Colors.LINE)
				shown += placeFoot(left, right, top + 3)
			}
		}
		widgets = shown
		for (widget in shown) widget.extractRenderState(graphics, mouseX, mouseY, a)
	}

	// ---- mouse and keyboard ------------------------------------------------------------------

	private fun contains(screen: Screen, x: Double, y: Double): Boolean =
		part.place(screen.width, screen.height).let { x >= it.left() && x < it.right() && y >= it.top() && y < it.bottom() }

	private fun click(screen: Screen, event: MouseButtonEvent): Boolean {
		if (!contains(screen, event.x, event.y)) {
			focus(null)
			return false
		}
		grabbed = event.button()
		val widget = widgets.firstOrNull { it.isMouseOver(event.x, event.y) }
		// Only text needs to know. A button would stay lit.
		focus(widget as? LineBox)
		if (widget === fold) {
			// Whether this is a click or a drag shows later.
			if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) grip = part.place(screen.width, screen.height).let { event.x - it.left() to event.y - it.top() }
			dragged = false
		} else if (widget != null && widget.mouseClicked(event, false)) pressed = widget
		return true
	}

	private fun release(event: MouseButtonEvent): Boolean {
		if (grabbed != event.button()) return false
		pressed?.mouseReleased(event)
		if (grip != null && !dragged) {
			fold.playDownSound(minecraft.soundManager)
			fold.onPress(event)
		}
		pressed = null
		grabbed = null
		grip = null
		return true
	}

	private fun drag(screen: Screen, event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
		if (grabbed != event.button()) return false
		pressed?.mouseDragged(event, dx, dy)
		grip?.let { (x, y) ->
			val place = part.place(screen.width, screen.height)
			// A hand that moves a little while clicking still clicks.
			if (!dragged && hypot(event.x - x - place.left(), event.y - y - place.top()) < DRAG_START) return true
			dragged = true
			part.moveTo(
				(event.x - x).roundToInt().coerceIn(0, screen.width - place.width()), (event.y - y).roundToInt().coerceIn(0, screen.height - place.height()),
				screen.width, screen.height,
			)
		}
		return true
	}

	private fun scroll(screen: Screen, x: Double, y: Double, amount: Double): Boolean {
		if (!contains(screen, x, y)) return false
		if (unfolded && visible(screen.height).size < items.size) {
			// Not past the point where the last one is shown.
			val atEnd = first + visible(screen.height).size >= items.size
			if (amount > 0) first = (first - 1).coerceAtLeast(0) else if (amount < 0 && !atEnd) first++
		}
		return true
	}

	private fun key(screen: Screen, event: KeyEvent): Boolean {
		val box = focused ?: return !screen.isInputCaptured && onKey(event)
		// The screen gets nothing while typing, or E would close it. Leaving the box applies what was typed.
		if (event.isEscape || event.isConfirmation) focus(null) else box.keyPressed(event)
		return true
	}

	/** How much there is on each side of an inventory. */
	protected val roomBeside: Int get() = (minecraft.window.guiScaledWidth - INVENTORY_WIDTH) / 2 - 6

	protected companion object {
		private const val INVENTORY_WIDTH = 176
		const val MIN_WIDTH = 126
		const val EDGE = 2
		const val PAD = 3
		const val HEAD = 21
		const val MORE = 11
		const val BUTTON = 15
		private const val DRAG_START = 3.0
		const val BACKGROUND = 0xF0121212.toInt()
	}
}
