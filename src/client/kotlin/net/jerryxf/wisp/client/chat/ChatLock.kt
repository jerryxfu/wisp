package net.jerryxf.wisp.client.chat

import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents
import net.jerryxf.wisp.client.baritone.Baritone
import net.jerryxf.wisp.client.menu.Colors
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent

/**
 * Keeps chat messages from being sent by accident. Instead they show in your own chat, with a link that
 * still sends them. Commands are not messages and always go through, also those of Baritone.
 */
object ChatLock {
	var enabled = false

	/** The latest ones that were not sent, by the number in their link. */
	private val kept = LinkedHashMap<Int, String>()
	private var lastNumber = 0

	/** True while a message is sent from its link. */
	private var sending = false

	fun register() {
		ClientSendMessageEvents.ALLOW_CHAT.register { message ->
			val allowed = !enabled || !MasterSwitch.allowsSafe || sending || Baritone.takes(message)
			if (!allowed) keep(message)
			allowed
		}
	}

	private fun keep(message: String) {
		val number = ++lastNumber
		kept[number] = message
		if (kept.size > MAX_KEPT) kept.remove(kept.keys.first())
		val link = Component.literal("[Send it]").withStyle { style ->
			style.withColor(Colors.MAIN and 0xFFFFFF).withUnderlined(true)
				.withClickEvent(ClickEvent.RunCommand("/wisp chatlock send $number"))
				.withHoverEvent(HoverEvent.ShowText(Component.literal("Sends this message to everyone.")))
		}
		// The link comes first, where it stays in the same place however long the message is.
		Minecraft.getInstance().player?.sendSystemMessage(
			Component.empty().append(link).append(Component.literal(" Not sent: ").withColor(Colors.ORANGE and 0xFFFFFF)).append(message)
		)
	}

	/** Sends one after all. False when it was sent already, or is too long ago. */
	fun send(number: Int): Boolean {
		if (Minecraft.getInstance().connection == null) return false
		sendNow(kept.remove(number) ?: return false)
		return true
	}

	/** Sends what the player asked for with a click or a command, which cannot be by accident. */
	fun sendNow(message: String) {
		val connection = Minecraft.getInstance().connection ?: return
		sending = true
		try {
			connection.sendChat(message)
		} finally {
			sending = false
		}
	}

	/** What was meant for one server should not go to the next. */
	fun onLeaveWorld() = kept.clear()

	private const val MAX_KEPT = 20
}
