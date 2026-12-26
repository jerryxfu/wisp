package net.jerryxf.wisp.client.menu

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.jerryxf.wisp.client.chat.tellPlayer
import net.jerryxf.wisp.client.net.OwnPackets
import net.jerryxf.wisp.client.net.PacketDelay
import net.jerryxf.wisp.client.net.PacketKind
import net.jerryxf.wisp.client.net.PacketKinds
import net.jerryxf.wisp.client.net.PacketTap
import net.jerryxf.wisp.client.net.SavedPacket
import net.jerryxf.wisp.client.net.Treatment
import net.minecraft.client.KeyMapping
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import net.minecraft.util.Util

/** The pinned packets, with what to do with them and the buttons that release or drop what is on hold. */
object PacketPanel : SidePanel<PacketKind>("packet_panel", "Packets", { PacketPanel.enabled && PacketTap.control }, { _, _, _, _ -> 4 to 4 }) {
	/** For both panels. */
	var enabled = true

	/** Free in the game, and next to the key of the menu. */
	val releaseKey = KeyMapping("key.wisp.release", InputConstants.KEY_K, MenuAccess.category)

	private const val SPACE = 4

	private val controls = HashMap<PacketKind, PacketControls>()
	private val release by lazy { FlatButton("", 10, BUTTON) { PacketDelay.release() } }
	private val discard by lazy { FlatButton("", 10, BUTTON) { PacketDelay.discard() } }

	/** Only where it can do something. */
	override val isShown get() = enabled && PacketTap.controlling
	override val items get() = PacketKinds.all.filter { it.pinned }
	override val footHeight get() = 20
	override val edge get() = if (PacketDelay.onHold > 0) Colors.ORANGE else Colors.MAIN

	/** Folded, how much is on hold is all that matters. */
	override val title get() = PacketDelay.onHold.let { if (!unfolded && it > 0) "$it held" to true else super.title }

	override fun register() {
		super.register()
		KeyMappingHelper.registerKeyMapping(releaseKey)
		ClientTickEvents.END_CLIENT_TICK.register { while (releaseKey.consumeClick()) PacketDelay.release() }
	}

	override fun onKey(event: KeyEvent): Boolean {
		if (!releaseKey.matches(event)) return false
		PacketDelay.release()
		return true
	}

	private fun controls(kind: PacketKind): PacketControls = controls.getOrPut(kind) { PacketControls(kind, SPACE, BUTTON, sliderWidth = 10, boxWidth = 44) {} }

	/** The four buttons in one row, with the edges. */
	private val wide: Int by lazy { EDGE + 2 * PAD + PacketControls.width(controls(PacketKinds.all.first()).buttons) }

	/**
	 * As wide as the four buttons, or when there is less room than that beside an inventory, as wide as
	 * the room. Then the first button goes next to the name.
	 */
	override val width get() = roomBeside.coerceIn(MIN_WIDTH, wide)

	override fun height(item: PacketKind): Int =
		(if (width < wide) 2 * BUTTON - 1 else 10 + BUTTON) + 6 + if (item.treatment == Treatment.DELAY) BUTTON + 2 else 0

	override fun placeFoot(left: Int, right: Int, top: Int): List<AbstractWidget> {
		release.message = Component.literal("Release ${PacketDelay.onHold}")
		discard.message = Component.literal("Drop ${PacketDelay.onHold}")
		release.width = (right - left - 2) / 2 - 2
		discard.width = right - left - 2 - release.width
		release.setPosition(left, top)
		discard.setPosition(right - discard.width, top)
		return listOf(release, discard)
	}

	override fun place(graphics: GuiGraphicsExtractor, item: PacketKind, left: Int, right: Int, top: Int): List<AbstractWidget> {
		val font = minecraft.font
		val controls = controls(item)
		val buttons = controls.buttons
		val normal = buttons.first()
		val narrow = right - left < PacketControls.width(buttons)
		val nameRoom = if (narrow) right - left - normal.width - 3 else right - left
		// Next to a button there is no room for the arrow, unless the same name is there for both directions.
		val twice = items.count { it.name == item.name } > 1
		val name = if (narrow && !twice) item.name else "${item.arrow} ${item.name}"
		// The end says more than the start: container_click, container_close.
		graphics.text(font, font.fitEnd(name, nameRoom), left, if (narrow) top + 4 else top, if (item.isChanged) Colors.MAIN else Colors.TEXT)
		var y = top
		if (narrow) {
			normal.setPosition(right - normal.width, y)
			y += BUTTON - 1
			PacketControls.place(buttons.drop(1), right - PacketControls.width(buttons.drop(1)), y)
		} else {
			y += 10
			PacketControls.place(buttons, left, y)
		}
		if (item.treatment != Treatment.DELAY) return buttons
		val (slider, box) = controls.time
		slider.width = right - left - box.width - 2
		slider.height = BUTTON
		box.height = BUTTON
		PacketControls.place(controls.time, left, y + BUTTON + 2, 2)
		return buttons + controls.time
	}
}

/** The packets the player saved, with a button to send each. */
object SavedPanel : SidePanel<SavedPacket>(
	"saved_panel", "Saved packets", { PacketPanel.enabled && PacketTap.control && OwnPackets.saved.isNotEmpty() },
	{ screenWidth, _, width, _ -> screenWidth - width - 4 to 4 },
) {
	private const val SHOWN_MS = 1000

	private val buttons = HashMap<SavedPacket, FlatButton>()

	/** What was sent last, to say so on its button for a moment. */
	private var sent: SavedPacket? = null
	private var sentAt = 0L
	private var failed = false

	override val isShown get() = PacketPanel.enabled && PacketTap.controlling && OwnPackets.saved.isNotEmpty()
	override val items get() = OwnPackets.saved
	override val width get() = roomBeside.coerceIn(MIN_WIDTH, 146)
	override fun height(item: SavedPacket) = BUTTON + 7

	override fun place(graphics: GuiGraphicsExtractor, item: SavedPacket, left: Int, right: Int, top: Int): List<AbstractWidget> {
		buttons.keys.retainAll(items.toSet())
		val button = buttons.getOrPut(item) { FlatButton("Send", 36, BUTTON) { send(item) } }
		val recent = item === sent && Util.getMillis() - sentAt < SHOWN_MS
		button.message = Component.literal(if (!recent) "Send" else if (failed) "Failed" else "Sent")
		button.setPosition(right - button.width, top)
		val font = minecraft.font
		val room = right - left - button.width - 4
		// Of a name with a number, the number has to stay.
		val name = if (item.name.startsWith(item.kind.name)) font.fitEnd(item.name, room) else font.fit(item.name, room)
		graphics.text(font, name, left, top + 4, Colors.TEXT)
		return listOf(button)
	}

	private fun send(packet: SavedPacket) {
		val problem = packet.send()
		sent = packet
		sentAt = Util.getMillis()
		failed = problem != null
		if (problem != null) tellPlayer("${packet.name}: $problem")
	}
}
