package net.jerryxf.wisp.client.net

import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import it.unimi.dsi.fastutil.ints.Int2ObjectMap
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.network.HashedStack
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.PacketType
import net.minecraft.network.protocol.common.CommonPacketTypes
import net.minecraft.network.protocol.cookie.CookiePacketTypes
import net.minecraft.network.protocol.game.GamePacketTypes
import net.minecraft.network.protocol.game.GameProtocols
import net.minecraft.network.protocol.game.ServerGamePacketListener
import net.minecraft.network.protocol.ping.PingPacketTypes
import net.minecraft.resources.Identifier
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import sun.misc.Unsafe
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.time.Instant
import java.util.Optional
import java.util.OptionalInt
import java.util.UUID

/** One value in a packet. [name] is the game's own, with a dot when it is inside another value. */
class PacketValue internal constructor(val name: String, val type: Class<*>, value: Any?) {
	var value: Any? = value
		private set

	private val first = value

	val isChanged: Boolean get() = auto != firstAuto || !auto && value != first

	/**
	 * What depends on the menu that is open can be filled in when the packet is sent: its numbers, which
	 * are new every time, and how it looks on the screen. With an old look, the server believes that the
	 * screen already shows what this click does, and does not correct it.
	 */
	val canBeAuto: Boolean = name in AUTOMATIC
	private val firstAuto = canBeAuto
	var auto = canBeAuto

	val isSwitch: Boolean = type == Boolean::class.java

	/** The names to choose from, for a value that has only a few. */
	val choices: List<String>? = type.enumConstants?.map { (it as Enum<*>).name }
	private val isTyped: Boolean = type in TYPED

	/** Anything else, such as a whole item, stays what it was. */
	val canChange: Boolean = isSwitch || choices != null || isTyped

	val text: String
		get() = when (val value = value) {
			is Enum<*> -> value.name
			is BlockPos -> "${value.x} ${value.y} ${value.z}"
			is Vec3 -> "${value.x} ${value.y} ${value.z}"
			is String -> value
			else -> PacketDescriber.value(value)
		}

	/** Whether [typed] fits. If it does not, nothing changes. */
	fun change(typed: String): Boolean {
		val parsed: Any? = try {
			parse(typed)
		} catch (_: IllegalArgumentException) {
			null
		}
		if (parsed == null) return false
		value = parsed
		return true
	}

	private fun parse(typed: String): Any? {
		val text = typed.trim()
		val parts = text.split(' ', ',').filter { it.isNotEmpty() }
		return when {
			type == String::class.java -> typed
			type == Boolean::class.java -> text.toBooleanStrict()
			type == Int::class.java -> text.toInt()
			type == Long::class.java -> text.toLong()
			type == Short::class.java -> text.toShort()
			type == Byte::class.java -> text.toByte()
			type == Float::class.java -> text.toFloat()
			type == Double::class.java -> text.toDouble()
			type == BlockPos::class.java -> if (parts.size == 3) BlockPos(parts[0].toInt(), parts[1].toInt(), parts[2].toInt()) else null
			type == Vec3::class.java -> if (parts.size == 3) Vec3(parts[0].toDouble(), parts[1].toDouble(), parts[2].toDouble()) else null
			type == Identifier::class.java -> Identifier.tryParse(text)
			type == UUID::class.java -> UUID.fromString(text)
			else -> type.enumConstants?.firstOrNull { (it as Enum<*>).name == text }
		}
	}

	/** What to put in the packet that is sent now. */
	internal fun current(): Any? {
		if (!auto) return value
		val minecraft = Minecraft.getInstance()
		val menu = minecraft.player?.containerMenu ?: return value
		return when (name) {
			"stateId" -> menu.stateId
			// Sending it from here changed nothing on the screen.
			"changedSlots" -> Int2ObjectMaps.emptyMap<HashedStack>()
			"carriedItem" -> HashedStack.create(menu.carried, minecraft.connection!!.decoratedHashOpsGenenerator())
			else -> menu.containerId
		}
	}

	private companion object {
		val AUTOMATIC = setOf("containerId", "stateId", "changedSlots", "carriedItem")
		val TYPED = setOf<Class<*>>(
			String::class.java, Int::class.java, Long::class.java, Short::class.java, Byte::class.java, Float::class.java, Double::class.java,
			BlockPos::class.java, Vec3::class.java, Identifier::class.java, UUID::class.java,
		)
	}
}

/** What is in a packet, value by value, and a new packet with what was changed. */
class PacketForm private constructor(private val root: Part, hidden: Set<String>) {
	private sealed interface Node
	private class Leaf(val value: PacketValue) : Node
	private class Part(val type: Class<*>, val children: List<Pair<java.lang.reflect.Member?, Node>>) : Node

	val values: List<PacketValue> = leaves(root).filter { it.name !in hidden }

	private fun leaves(node: Node): List<PacketValue> = when (node) {
		is Leaf -> listOf(node.value)
		is Part -> node.children.flatMap { leaves(it.second) }
	}

	/** A new packet with the values as they are now. The one this was made from stays as it is. */
	fun build(): Packet<*> = make(root) as Packet<*>

	private fun make(node: Node): Any? {
		if (node is Leaf) return node.value.current()
		val part = node as Part
		val values = part.children.map { make(it.second) }
		if (part.type.isRecord) {
			val constructor = part.type.getDeclaredConstructor(*part.type.recordComponents.map { it.type }.toTypedArray())
			constructor.isAccessible = true
			try {
				return constructor.newInstance(*values.toTypedArray())
			} catch (e: InvocationTargetException) {
				throw e.cause ?: e
			}
		}
		// The other packets are plain classes, and their constructors do not follow their fields.
		val made = UNSAFE.allocateInstance(part.type)
		part.children.forEachIndexed { index, (field, _) -> (field as java.lang.reflect.Field).set(made, values[index]) }
		return made
	}

	companion object {
		private const val MAX_DEPTH = 2

		private val UNSAFE = Unsafe::class.java.getDeclaredField("theUnsafe").also { it.isAccessible = true }.get(null) as Unsafe

		/** The four kinds of moving share one class, with values that three of them do not send. */
		private val HIDDEN = mapOf(
			"move_player_pos" to setOf("yRot", "xRot", "hasPos", "hasRot"),
			"move_player_rot" to setOf("x", "y", "z", "hasPos", "hasRot"),
			"move_player_pos_rot" to setOf("hasPos", "hasRot"),
			"move_player_status_only" to setOf("x", "y", "z", "yRot", "xRot", "hasPos", "hasRot"),
		)

		fun of(packet: Packet<*>): PacketForm =
			PacketForm(part(packet.javaClass, packet, "", 0), PacketKinds.of(packet.type())?.let { HIDDEN[it.name] }.orEmpty())

		/** With plain values, for a kind that was not seen yet. Null when it has something in it that cannot be made up. */
		fun empty(kind: PacketKind): PacketForm? = try {
			PacketForm(emptyPart(classes[kind.type] ?: return null, "", 0), HIDDEN[kind.name].orEmpty())
		} catch (_: UnsupportedOperationException) {
			null
		}

		private fun members(type: Class<*>): List<Triple<java.lang.reflect.Member?, String, Class<*>>> {
			if (type.isRecord) return type.recordComponents.map { Triple(it.accessor.also { get -> get.isAccessible = true }, it.name, it.type) }
			val fields = generateSequence(type) { it.superclass }.takeWhile { it != Any::class.java }.toList().asReversed().flatMap { it.declaredFields.toList() }
			return fields.filter { !Modifier.isStatic(it.modifiers) && !it.isSynthetic }.map {
				it.isAccessible = true
				Triple(it, it.name, it.type)
			}
		}

		private fun part(type: Class<*>, from: Any, prefix: String, depth: Int): Part = Part(type, members(type).map { (member, name, memberType) ->
			val value = if (member is java.lang.reflect.Method) member.invoke(from) else (member as java.lang.reflect.Field).get(from)
			member to if (value != null && opens(memberType, depth)) part(memberType, value, "$prefix$name.", depth + 1) else Leaf(PacketValue(prefix + name, memberType, value))
		})

		private fun emptyPart(type: Class<*>, prefix: String, depth: Int): Part = Part(type, members(type).map { (member, name, memberType) ->
			member to if (opens(memberType, depth)) emptyPart(memberType, "$prefix$name.", depth + 1) else Leaf(PacketValue(prefix + name, memberType, empty(memberType)))
		})

		/** Whether a value is shown as the values inside it. */
		private fun opens(type: Class<*>, depth: Int): Boolean = depth < MAX_DEPTH && type.isRecord && type.name.startsWith("net.minecraft.") &&
			type.recordComponents.any { PacketValue("", it.type, null).canChange }

		private fun empty(type: Class<*>): Any? {
			val minecraft = Minecraft.getInstance()
			return when (type) {
				Boolean::class.java -> false
				Int::class.java -> 0
				Long::class.java -> 0L
				Short::class.java -> 0.toShort()
				Byte::class.java -> 0.toByte()
				Float::class.java -> 0f
				Double::class.java -> 0.0
				String::class.java -> ""
				BlockPos::class.java -> minecraft.player?.blockPosition() ?: BlockPos.ZERO
				Vec3::class.java -> minecraft.player?.position() ?: Vec3.ZERO
				BlockHitResult::class.java -> minecraft.hitResult as? BlockHitResult ?: throw UnsupportedOperationException()
				UUID::class.java -> UUID(0, 0)
				Instant::class.java -> Instant.now()
				Optional::class.java -> Optional.empty<Any>()
				OptionalInt::class.java -> OptionalInt.empty()
				List::class.java, Collection::class.java -> emptyList<Any>()
				Set::class.java -> emptySet<Any>()
				Map::class.java -> emptyMap<Any, Any>()
				Int2ObjectMap::class.java -> Int2ObjectMaps.emptyMap<Any>()
				else -> type.enumConstants?.first()
					?: type.fields.firstOrNull { it.name == "EMPTY" && Modifier.isStatic(it.modifiers) && type.isAssignableFrom(it.type) }?.get(null)
					?: throw UnsupportedOperationException(type.name)
			}
		}

		/** The class of each kind of packet, from how the game declares them. */
		private val classes: Map<PacketType<*>, Class<*>> by lazy {
			listOf(GamePacketTypes::class.java, CommonPacketTypes::class.java, PingPacketTypes::class.java, CookiePacketTypes::class.java)
				.flatMap { it.fields.toList() }
				.mapNotNull { field ->
					val type = field.get(null) as? PacketType<*> ?: return@mapNotNull null
					val packet = (field.genericType as? ParameterizedType)?.actualTypeArguments?.singleOrNull()
					((packet as? ParameterizedType)?.rawType ?: packet).let { if (it is Class<*>) type to it else null }
				}.toMap()
		}
	}
}

/** Writes packets the way they are sent, and reads them back. */
internal object PacketBytes {
	/** Null when not in a world: what an item or a block is called depends on the server. */
	private fun codec() = Minecraft.getInstance().connection?.let { connection ->
		// The same as the game's own, which does not check these two on this side either.
		val context = object : GameProtocols.Context {
			override fun hasInfiniteMaterials() = true
			override fun canUseCommandBlocks() = true
		}
		GameProtocols.SERVERBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(connection.registryAccess()), context).codec()
	} ?: throw IllegalStateException("Join a world first")

	fun write(packet: Packet<*>): ByteArray = Unpooled.buffer().use { buffer ->
		@Suppress("UNCHECKED_CAST")
		codec().encode(buffer, packet as Packet<in ServerGamePacketListener>)
		ByteArray(buffer.readableBytes()).also(buffer::readBytes)
	}

	fun read(bytes: ByteArray): Packet<*> = Unpooled.wrappedBuffer(bytes).use { codec().decode(it) }

	private fun <T> ByteBuf.use(action: (ByteBuf) -> T): T = try {
		action(this)
	} finally {
		release()
	}
}
