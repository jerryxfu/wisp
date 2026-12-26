package net.jerryxf.wisp.client.net

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.SharedConstants
import net.minecraft.client.Minecraft
import net.minecraft.network.protocol.Packet
import java.util.Base64

/**
 * A packet the player filled in and gave a name. It is kept as the bytes that would be sent, so that
 * also what cannot be typed, such as an item, is the same the next time.
 */
class SavedPacket internal constructor(
	val name: String, val kind: PacketKind, val times: Int,
	private val bytes: String, private val auto: Set<String>, private val version: String,
) {
	/** Fails with a message for the player. */
	fun open(): PacketForm {
		check(version == VERSION) { "Saved in Minecraft $version. Make it again for this version." }
		val form = PacketForm.of(PacketBytes.read(Base64.getDecoder().decode(bytes)))
		for (value in form.values) if (value.canBeAuto) value.auto = value.name in auto
		return form
	}

	/** Returns what went wrong, or null. */
	fun send(): String? = OwnPackets.attempt { OwnPackets.sendNow(open().build(), times) }

	internal fun write() = JsonObject().apply {
		addProperty("name", name)
		addProperty("packet", kind.id)
		addProperty("times", times)
		addProperty("bytes", bytes)
		add("auto", JsonArray().also { array -> auto.forEach(array::add) })
		addProperty("minecraft", version)
	}

	internal companion object {
		val VERSION: String get() = SharedConstants.getCurrentVersion().name()

		fun of(name: String, kind: PacketKind, form: PacketForm, times: Int) = SavedPacket(
			name, kind, times, Base64.getEncoder().encodeToString(PacketBytes.write(form.build())),
			form.values.filter { it.auto }.map { it.name }.toSet(), VERSION,
		)

		fun read(json: JsonObject) = SavedPacket(
			json.get("name").asString,
			PacketKinds.find(json.get("packet").asString)?.takeIf { it.sent } ?: throw IllegalArgumentException("no such packet"),
			json.get("times").asInt.coerceIn(OwnPackets.TIMES), json.get("bytes").asString,
			json.getAsJsonArray("auto").map { it.asString }.toSet(), json.get("minecraft").asString,
		)
	}
}

/** Packets the player sends themself, and the ones they saved. Client thread only. */
object OwnPackets {
	val TIMES = 1..100

	private val list = ArrayList<SavedPacket>()
	val saved: List<SavedPacket> get() = list

	fun find(name: String): SavedPacket? = list.firstOrNull { it.name.equals(name, ignoreCase = true) }

	/** Sends what is in the form. Returns what went wrong, or null. */
	fun send(form: PacketForm, times: Int): String? = attempt { sendNow(form.build(), times) }

	/** The name for one that gets none from the player: the game's own, with the first number that is free. */
	fun freeName(kind: PacketKind): String = generateSequence(1) { it + 1 }.map { "${kind.name} $it" }.first { find(it) == null }

	/** Saves it, in the place of [instead] or of one with the same name. Fails with a message for the player. */
	fun save(name: String, kind: PacketKind, form: PacketForm, times: Int, instead: SavedPacket?): SavedPacket {
		val clean = name.trim().ifEmpty { instead?.name ?: freeName(kind) }
		val packet = SavedPacket.of(clean, kind, form, times)
		val old = instead?.takeIf { it in list } ?: find(clean)
		val at = list.indexOf(old)
		if (at >= 0) list[at] = packet else list += packet
		list.removeAll { it !== packet && it.name.equals(clean, ignoreCase = true) }
		return packet
	}

	fun delete(packet: SavedPacket) {
		list.remove(packet)
	}

	/** They leave together, so the server handles them in the same tick. They do not wait behind what is on hold. */
	internal fun sendNow(packet: Packet<*>, times: Int) {
		val connection = checkNotNull(Minecraft.getInstance().connection) { "Join a world first" }.connection
		check(MasterSwitch.allowsRestricted) { "Sending is off here" }
		// Here a wrong value is only a message. In the connection it would end the game on this server.
		PacketBytes.write(packet)
		PacketTap.control = true
		PacketDelay.sendOwn(connection, packet, times)
		repeat(times) { PacketLog.record(packet, PacketAction.CUSTOM) }
	}

	internal fun attempt(action: () -> Unit): String? = try {
		action()
		null
	} catch (e: Exception) {
		if (e !is IllegalStateException) Wisp.logger.info("Could not make or send a packet", e)
		generateSequence<Throwable>(e) { it.cause }.last().let { it.message ?: it.javaClass.simpleName }
	}

	fun write() = JsonArray().also { array -> for (packet in list) array.add(packet.write()) }

	fun read(json: JsonArray) {
		list.clear()
		for (element in json) {
			try {
				list += SavedPacket.read(element.asJsonObject)
			} catch (e: Exception) {
				Wisp.logger.warn("Ignoring a saved packet: {}", element, e)
			}
		}
	}
}
