package net.jerryxf.wisp.client.notes

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.fabricmc.loader.api.FabricLoader
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.chat.ChatLock
import net.jerryxf.wisp.client.render.BlockMarks
import net.jerryxf.wisp.client.settings.ServerAccess
import net.minecraft.client.Minecraft
import net.minecraft.client.server.IntegratedServer
import net.minecraft.core.BlockPos
import net.minecraft.core.GlobalPos
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.util.StringUtil
import net.minecraft.world.level.Level
import net.minecraft.world.level.storage.LevelResource
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** Something the player wants to remember. Only one with a [place] can be without text. */
class Note internal constructor(text: String, val place: GlobalPos?, pinned: Boolean = false) {
	var text = text
		internal set

	/** Whether it is on the screen while playing. */
	var pinned = pinned
		internal set

	/** `120 64 -300`, or null without a place. */
	val coordinates: String? get() = place?.pos?.let { "${it.x} ${it.y} ${it.z}" }

	/** In one line, with the dimension, as it goes to the chat. */
	val line: String get() = if (place == null) text else "${if (text.isEmpty()) "" else "$text: "}$coordinates (${dimensionName(place.dimension)})"

	internal fun write() = JsonObject().apply {
		addProperty("text", text)
		if (pinned) addProperty("pinned", true)
		if (place != null) {
			addProperty("dimension", place.dimension.identifier().toString())
			addProperty("x", place.pos.x)
			addProperty("y", place.pos.y)
			addProperty("z", place.pos.z)
		}
	}

	internal companion object {
		fun read(json: JsonObject) = Note(
			Notes.clean(json.get("text").asString),
			json.get("dimension")?.let {
				val dimension = ResourceKey.create(Registries.DIMENSION, Identifier.parse(it.asString))
				GlobalPos(dimension, BlockPos(json.get("x").asInt, json.get("y").asInt, json.get("z").asInt))
			},
			json.get("pinned")?.asBoolean == true,
		)
	}
}

/** What the player calls it. One from a mod or a plugin goes by its own name. */
internal fun dimensionName(dimension: ResourceKey<Level>): String = when (dimension) {
	Level.OVERWORLD -> "Overworld"
	Level.NETHER -> "Nether"
	Level.END -> "End"
	else -> dimension.identifier().path
}

/**
 * Notes, separate for every world and server. They are in a file of their own and not with the settings, because they are the player's, and
 * no reset may touch them. Written at each change. Client thread only.
 */
object Notes {
	/** What fits in a chat message together with coordinates. */
	const val MAX_LENGTH = 180

	val path: Path = FabricLoader.getInstance().configDir.resolve("wisp-notes.json")

	var enabled = true

	/** Whether the panel is in the inventory, and whether what is pinned is on the screen. */
	var panel = true
	var onScreen = true

	private val gson = GsonBuilder().setPrettyPrinting().create()
	private val byWorld = LinkedHashMap<String, MutableList<Note>>()

	private var server: IntegratedServer? = null
	private var serverName = ""

	/** Those of the world the player is in, in the order they were made. */
	val here: List<Note> get() = world()?.let(byWorld::get).orEmpty()

	/** Where the player is, or null outside of a world. */
	private fun world(): String? {
		val minecraft = Minecraft.getInstance()
		if (minecraft.level == null) return null
		val own = minecraft.singleplayerServer ?: return "server ${ServerAccess.address ?: minecraft.currentServer?.name ?: "unknown"}"
		if (own !== server) {
			server = own
			// With the seed, because a new world can get the folder of one that was deleted.
			serverName = "world ${own.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().fileName} ${own.overworld().seed}"
		}
		return serverName
	}

	fun clean(text: String): String = StringUtil.filterText(text).trim().take(MAX_LENGTH)

	/** Null when there is nothing to note. */
	fun add(text: String, place: GlobalPos? = null): Note? {
		val world = world() ?: return null
		val clean = clean(text)
		if (clean.isEmpty() && place == null) return null
		return Note(clean, place).also {
			byWorld.getOrPut(world, ::ArrayList) += it
			save()
		}
	}

	/** The same, with the block the player stands in. */
	fun addHere(text: String): Note? {
		val player = Minecraft.getInstance().player ?: return null
		return add(text, GlobalPos(player.level().dimension(), player.blockPosition()))
	}

	/** False when nothing would be left of it. */
	fun edit(note: Note, text: String): Boolean {
		val clean = clean(text)
		if (clean.isEmpty() && note.place == null) return false
		note.text = clean
		save()
		return true
	}

	fun pin(note: Note, pinned: Boolean) {
		note.pinned = pinned
		save()
	}

	fun delete(note: Note) {
		byWorld.values.forEach { it.remove(note) }
		byWorld.values.removeIf { it.isEmpty() }
		save()
	}

	/** To everyone, also with the chat lock on: this is never by accident. */
	fun send(note: Note) = ChatLock.sendNow(note.line)

	fun isMarked(note: Note): Boolean = note.place != null && BlockMarks.isMarked(note.place)

	/** Marks its place, or takes the marker away. Returns what went wrong, or null. */
	fun mark(note: Note): String? {
		val place = note.place ?: return "That note has no coordinates."
		if (place.dimension != Minecraft.getInstance().level?.dimension()) return "That is in another dimension: ${dimensionName(place.dimension)}."
		if (BlockMarks.toggle(place, note.text)) BlockMarks.enabled = true
		return null
	}

	fun load() {
		byWorld.clear()
		if (!Files.exists(path)) return
		try {
			for ((world, notes) in JsonParser.parseString(Files.readString(path)).asJsonObject.entrySet()) {
				byWorld[world] = notes.asJsonArray.mapTo(ArrayList()) { Note.read(it.asJsonObject) }
			}
		} catch (e: Exception) {
			// Keep the unreadable file: the next note would overwrite it.
			val aside = path.resolveSibling("wisp-notes.json.broken")
			Wisp.logger.error("Could not read {}. The old file is now {}", path, aside, e)
			byWorld.clear()
			Files.move(path, aside, REPLACE_EXISTING)
		}
	}

	private fun save() {
		val json = JsonObject()
		for ((world, notes) in byWorld) json.add(world, JsonArray().also { array -> notes.forEach { array.add(it.write()) } })
		try {
			Files.createDirectories(path.parent)
			// Written next to the real file first, so a crash halfway cannot leave half a file.
			val temporary = path.resolveSibling("wisp-notes.json.tmp")
			Files.writeString(temporary, gson.toJson(json))
			Files.move(temporary, path, REPLACE_EXISTING)
		} catch (e: Exception) {
			Wisp.logger.error("Could not save {}", path, e)
		}
	}
}
