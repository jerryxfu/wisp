package net.jerryxf.wisp.client.chat

import net.jerryxf.wisp.client.menu.Colors
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.MutableComponent

/** [text] with `[Wisp]` in front, as every message from Wisp in chat has it. */
internal fun fromWisp(text: Component): MutableComponent = Component.empty()
	.append(Component.literal("[").withColor(Colors.BLUE_VIVID and 0xFFFFFF))
	.append(Component.literal("Wisp").withColor(Colors.MAIN and 0xFFFFFF))
	.append(Component.literal("] ").withColor(Colors.BLUE_VIVID and 0xFFFFFF))
	.append(text)

/** Shows it in the player's own chat. */
internal fun tellPlayer(text: String) = tellPlayer(Component.literal(text))

internal fun tellPlayer(text: Component) {
	Minecraft.getInstance().player?.sendSystemMessage(fromWisp(text))
}

/** `[text]`, which runs `/wisp command` when it is clicked. */
internal fun link(text: String, command: String, explanation: String): MutableComponent = Component.literal("[$text]").withStyle { style ->
	style.withColor(Colors.MAIN and 0xFFFFFF).withUnderlined(true)
		.withClickEvent(ClickEvent.RunCommand("/wisp $command"))
		.withHoverEvent(HoverEvent.ShowText(Component.literal(explanation)))
}

/** `1 packet`, `3 packets`. */
internal fun amount(count: Int, what: String): String = if (count == 1) "1 $what" else "$count ${what}s"
