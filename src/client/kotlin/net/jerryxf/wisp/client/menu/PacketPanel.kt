package net.jerryxf.wisp.client.menu

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.hud.HudPart
import net.jerryxf.wisp.client.net.PacketDelay
import net.jerryxf.wisp.client.net.PacketKind
import net.jerryxf.wisp.client.net.PacketKinds
import net.jerryxf.wisp.client.net.PacketTap
import net.jerryxf.wisp.client.net.Treatment
import net.minecraft.client.DeltaTracker
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import kotlin.math.roundToInt

/**
 * The pinned packets next to the inventory and every other menu with slots, with what to do with them
 * and the buttons that release or throw away what is on hold. It can be folded, and dragged by its top.
 *
 * It is not a widget of those screens: they take a click outside their slots, also one on a widget,
 * as throwing away the item on the cursor. So it takes the mouse and the keyboard before they do.
 */
object PacketPanel {
	var enabled = true
	var unfolded = true

	/** Free in the game, and next to the key of the menu. */
	val releaseKey = KeyMapping("key.wisp.release", InputConstants.KEY_K, MenuAccess.category)

	private const val EDGE = 2
	private const val PAD = 3
	private const val HEAD = 21
	private const val FOOT = 20
	private const val MORE = 11
	private const val BUTTON = 15
	private const val SPACE = 4
	private const val INVENTORY_WIDTH = 176
	private const val MIN_WIDTH = 126

	private val minecraft get() = Minecraft.getInstance()
	private val controls = HashMap<PacketKind, PacketControls>()

	private val fold by lazy { FlatButton("", 54, BUTTON) { unfolded = !unfolded } }
	private val release by lazy { FlatButton("", 10, BUTTON) { PacketDelay.release() } }
	private val discard by lazy { FlatButton("Throw away", 10, BUTTON) { PacketDelay.discard() } }

	/** The first pinned packet that is shown, when they do not all fit. */
	private var first = 0

	/** What is on the panel now, to find what is under the mouse. */
	private var widgets = emptyList<AbstractWidget>()

	/** The one that was pressed, and the one that gets what is typed. */
	private var pressed: AbstractWidget? = null
	private var focused: AbstractWidget? = null

	/** The mouse button that went down on the panel. What that one does is not for the screen. */
	private var grabbed: Int? = null

	/** Where the panel is held, while it is being dragged. */
	private var grip: Pair<Double, Double>? = null

	val part = HudPart(
		"packet_panel", "Packet panel", isOn = { enabled && PacketTap.control },
		size = { screenHeight -> panelWidth() to height(screenHeight) },
		home = { _, _, _, _ -> 4 to 4 },
		sample = { graphics, place -> draw(graphics, place, -1, -1, 0f) },
	)

	private val guard = GuardedElement("Packet panel") { graphics, _ ->
		draw(graphics, place(graphics.guiWidth(), graphics.guiHeight()), mouseX, mouseY, partialTick)
	}
	private var mouseX = 0
	private var mouseY = 0
	private var partialTick = 0f

	fun register() {
		KeyMappingHelper.registerKeyMapping(releaseKey)
		ClientTickEvents.END_CLIENT_TICK.register { while (releaseKey.consumeClick()) PacketDelay.release() }
		ScreenEvents.AFTER_INIT.register { _, screen, _, _ -> if (screen is AbstractContainerScreen<*>) attach(screen) }
	}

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
			val box = focused as? LineBox
			box?.charTyped(event)
			box == null
		}
	}

	/** Only where it can do something. */
	private val isShown: Boolean get() = enabled && PacketTap.controlling

	private fun place(screenWidth: Int, screenHeight: Int): ScreenRectangle = part.place(screenWidth, screenHeight)

	/** Where the button with this text is, for the tests. [index] picks one when several share the text. */
	fun find(text: String, index: Int = 0): ScreenRectangle? = widgets.filter { it.message.string == text }.getOrNull(index)?.rectangle

	private fun letGo() {
		focus(null)
		pressed = null
		grabbed = null
		grip = null
	}

	private fun focus(widget: AbstractWidget?) {
		if (widget === focused) return
		focused?.isFocused = false
		focused = widget
		widget?.isFocused = true
	}

	// ---- size --------------------------------------------------------------------------------

	private fun controls(kind: PacketKind): PacketControls = controls.getOrPut(kind) { PacketControls(kind, SPACE, BUTTON, sliderWidth = 10, boxWidth = 44) {} }

	/** The four buttons in one row, with the edges. */
	private val wide: Int by lazy { EDGE + 2 * PAD + PacketControls.width(controls(PacketKinds.all.first()).buttons) }

	/**
	 * As wide as the four buttons, or when there is less room than that beside an inventory, as wide as
	 * the room. Then the first button goes next to the name.
	 */
	private fun panelWidth(): Int = ((minecraft.window.guiScaledWidth - INVENTORY_WIDTH) / 2 - 6).coerceIn(MIN_WIDTH, wide)

	private fun height(kind: PacketKind): Int =
		(if (panelWidth() < wide) 2 * BUTTON - 1 else 10 + BUTTON) + 6 + if (kind.treatment == Treatment.DELAY) BUTTON + 2 else 0

	private fun pinned(): List<PacketKind> = PacketKinds.all.filter { it.pinned }

	/** The pinned packets that fit, from [first] on. */
	private fun visible(screenHeight: Int): List<PacketKind> {
		val pinned = pinned()
		val room = screenHeight - 8 - HEAD - FOOT
		if (pinned.sumOf(::height) <= room) {
			first = 0
			return pinned
		}
		first = first.coerceIn(0, pinned.size - 1)
		var left = room - MORE
		return pinned.drop(first).takeWhile {
			left -= height(it)
			left >= 0
		}
	}

	private fun height(screenHeight: Int): Int {
		if (!unfolded) return HEAD
		val visible = visible(screenHeight)
		return HEAD + visible.sumOf(::height) + (if (visible.size < pinned().size) MORE else 0) + FOOT
	}

	// ---- drawing -----------------------------------------------------------------------------

	private fun draw(graphics: GuiGraphicsExtractor, place: ScreenRectangle, mouseX: Int, mouseY: Int, a: Float) {
		val font = minecraft.font
		val shown = ArrayList<AbstractWidget>()
		val left = place.left() + EDGE + PAD
		val right = place.right() - PAD
		val held = PacketDelay.onHold
		graphics.fill(place.left(), place.top(), place.right(), place.bottom(), BACKGROUND)
		graphics.fill(place.left(), place.top(), place.left() + EDGE, place.bottom(), if (held > 0) Colors.ORANGE else Colors.MAIN)

		fold.message = Component.literal(if (unfolded) "Collapse" else "Expand")
		fold.setPosition(right - fold.width, place.top() + 3)
		shown += fold
		// Folded, how much is on hold is all that matters.
		val title = if (!unfolded && held > 0) "$held held" else "Packets"
		graphics.text(font, title, left, place.top() + 7, if (!unfolded && held > 0) Colors.ORANGE else Colors.MAIN)

		if (unfolded) {
			var top = place.top() + HEAD
			val visible = visible(graphics.guiHeight())
			for (kind in visible) {
				graphics.horizontalLine(place.left() + EDGE, place.right() - 1, top, Colors.LINE)
				shown += placeKind(graphics, kind, left, right, top + 4)
				top += height(kind)
			}
			val pinned = pinned()
			if (visible.size < pinned.size) {
				graphics.text(font, "${first + 1} to ${first + visible.size} of ${pinned.size}, scroll", left, top + 1, Colors.TEXT_MUTED)
				top += MORE
			}
			graphics.horizontalLine(place.left() + EDGE, place.right() - 1, top, Colors.LINE)
			release.message = Component.literal("Release $held")
			release.width = (right - left - 2) / 2 - 2
			discard.width = right - left - 2 - release.width
			release.setPosition(left, top + 3)
			discard.setPosition(right - discard.width, top + 3)
			shown += release
			shown += discard
		}
		widgets = shown
		for (widget in shown) widget.extractRenderState(graphics, mouseX, mouseY, a)
	}

	private fun placeKind(graphics: GuiGraphicsExtractor, kind: PacketKind, left: Int, right: Int, top: Int): List<AbstractWidget> {
		val font = minecraft.font
		val controls = controls(kind)
		val buttons = controls.buttons
		val normal = buttons.first()
		val narrow = right - left < PacketControls.width(buttons)
		val nameRoom = if (narrow) right - left - normal.width - 3 else right - left
		// Next to a button there is no room for the arrow, unless the same name is there for both directions.
		val twice = pinned().count { it.name == kind.name } > 1
		val name = if (narrow && !twice) kind.name else "${kind.arrow} ${kind.name}"
		// The end says more than the start: container_click, container_close.
		val fitting = if (font.width(name) <= nameRoom) name else "…" + font.plainSubstrByWidth(name, nameRoom - font.width("…"), true)
		graphics.text(font, fitting, left, if (narrow) top + 4 else top, if (kind.isChanged) Colors.MAIN else Colors.TEXT)
		var y = top
		if (narrow) {
			normal.setPosition(right - normal.width, y)
			y += BUTTON - 1
			PacketControls.place(buttons.drop(1), right - PacketControls.width(buttons.drop(1)), y)
		} else {
			y += 10
			PacketControls.place(buttons, left, y)
		}
		if (kind.treatment != Treatment.DELAY) return buttons
		val (slider, box) = controls.time
		slider.width = right - left - box.width - 2
		slider.height = BUTTON
		box.height = BUTTON
		PacketControls.place(controls.time, left, y + BUTTON + 2, 2)
		return buttons + controls.time
	}

	// ---- mouse and keyboard ------------------------------------------------------------------

	private fun contains(screen: Screen, x: Double, y: Double): Boolean =
		place(screen.width, screen.height).let { x >= it.left() && x < it.right() && y >= it.top() && y < it.bottom() }

	private fun click(screen: Screen, event: MouseButtonEvent): Boolean {
		if (!contains(screen, event.x, event.y)) {
			focus(null)
			return false
		}
		grabbed = event.button()
		val widget = widgets.firstOrNull { it.isMouseOver(event.x, event.y) }
		// Only text needs to know. A button would stay lit.
		focus(widget as? LineBox)
		if (widget != null) {
			if (widget.mouseClicked(event, false)) pressed = widget
		} else if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			val place = place(screen.width, screen.height)
			if (event.y < place.top() + HEAD) grip = event.x - place.left() to event.y - place.top()
		}
		return true
	}

	private fun release(event: MouseButtonEvent): Boolean {
		if (grabbed != event.button()) return false
		pressed?.mouseReleased(event)
		pressed = null
		grabbed = null
		grip = null
		return true
	}

	private fun drag(screen: Screen, event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
		if (grabbed != event.button()) return false
		pressed?.mouseDragged(event, dx, dy)
		grip?.let { (x, y) ->
			val place = place(screen.width, screen.height)
			part.moveTo(
				(event.x - x).roundToInt().coerceIn(0, screen.width - place.width()), (event.y - y).roundToInt().coerceIn(0, screen.height - place.height()),
				screen.width, screen.height,
			)
		}
		return true
	}

	private fun scroll(screen: Screen, x: Double, y: Double, amount: Double): Boolean {
		if (!contains(screen, x, y)) return false
		if (unfolded && visible(screen.height).size < pinned().size) {
			// Not past the point where the last one is shown.
			val atEnd = first + visible(screen.height).size >= pinned().size
			if (amount > 0) first = (first - 1).coerceAtLeast(0) else if (amount < 0 && !atEnd) first++
		}
		return true
	}

	private fun key(screen: Screen, event: KeyEvent): Boolean {
		val box = focused as? LineBox
		if (box != null) {
			// The screen gets nothing while typing, or E would close it. Leaving the box applies what was typed.
			if (event.isEscape || event.isConfirmation) focus(null) else box.keyPressed(event)
			return true
		}
		if (!releaseKey.matches(event) || screen.isInputCaptured) return false
		PacketDelay.release()
		return true
	}

	private const val BACKGROUND = 0xF0121212.toInt()
}
