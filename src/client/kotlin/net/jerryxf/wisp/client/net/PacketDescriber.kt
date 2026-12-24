package net.jerryxf.wisp.client.net

import net.minecraft.core.Holder
import net.minecraft.network.HashedStack
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.Packet
import net.minecraft.world.item.ItemStack
import java.lang.reflect.Modifier
import java.util.Optional

/**
 * Turns a packet into readable text by reading its fields reflectively.
 *
 * Minecraft has shipped unobfuscated since 26.1, so the field names printed here are the real
 * ones from Mojang's source and can be searched for directly in the decompiled code.
 */
object PacketDescriber {
	private const val MAX_DEPTH = 2
	private const val MAX_ITEMS = 6

	fun describe(packet: Packet<*>, maxLength: Int = 600): String {
		val text = try {
			fields(packet, 0)
		} catch (e: Exception) {
			"<unreadable: ${e.javaClass.simpleName}>"
		}
		return if (text.length > maxLength) text.take(maxLength) + "…" else text
	}

	private fun fields(obj: Any, depth: Int): String {
		val parts = ArrayList<String>()
		var type: Class<*>? = obj.javaClass
		while (type != null && type != Any::class.java) {
			for (field in type.declaredFields) {
				if (Modifier.isStatic(field.modifiers) || field.isSynthetic) continue
				// trySetAccessible returns false instead of throwing for JDK-internal classes.
				if (!field.trySetAccessible()) continue
				parts += "${field.name}=${value(field.get(obj), depth + 1)}"
			}
			type = type.superclass
		}
		return parts.joinToString(", ", "{", "}")
	}

	/** One value from a packet. */
	fun value(value: Any?): String = try {
		value(value, 1)
	} catch (e: Exception) {
		"<unreadable: ${e.javaClass.simpleName}>"
	}

	private fun value(value: Any?, depth: Int): String = when (value) {
		null -> "null"
		is Number, is Boolean, is Char, is Enum<*> -> value.toString()
		is CharSequence -> "\"$value\""
		is Component -> "\"${value.string}\""
		HashedStack.EMPTY -> "empty"
		is HashedStack.ActualItem -> "${value.count()} ${value.item().registeredName}"
		is ItemStack -> if (value.isEmpty) "empty" else value.toString()
		is Holder<*> -> value.registeredName
		is Optional<*> -> if (value.isPresent) value(value.get(), depth) else "empty"
		is ByteArray -> "byte[${value.size}]"
		is IntArray -> "int[${value.size}]"
		is LongArray -> "long[${value.size}]"
		is Array<*> -> "${value.javaClass.componentType.simpleName}[${value.size}]"
		is Collection<*> -> items(value, value.size, depth)
		is Map<*, *> -> value.entries.take(MAX_ITEMS).joinToString(", ", "[", if (value.size > MAX_ITEMS) ", … ${value.size} total]" else "]") { "${it.key}: ${value(it.value, depth + 1)}" }
		else -> when {
			// JDK and library types (UUID, Instant, ByteBuf, ...) describe themselves well enough.
			!value.javaClass.name.startsWith("net.minecraft.") -> value.toString()
			value.javaClass.isRecord || depth > MAX_DEPTH -> value.toString()
			else -> value.javaClass.simpleName + fields(value, depth)
		}
	}

	private fun items(items: Collection<*>, size: Int, depth: Int): String {
		val shown = items.take(MAX_ITEMS).joinToString(", ") { value(it, depth + 1) }
		return if (size > MAX_ITEMS) "[$shown, … $size total]" else "[$shown]"
	}
}
