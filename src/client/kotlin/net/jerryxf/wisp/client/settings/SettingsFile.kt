package net.jerryxf.wisp.client.settings

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.fabricmc.loader.api.FabricLoader
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.baritone.Baritone
import net.jerryxf.wisp.client.hud.HudLayout
import net.jerryxf.wisp.client.hud.HudPart
import net.jerryxf.wisp.client.menu.NotesPanel
import net.jerryxf.wisp.client.menu.PacketPanel
import net.jerryxf.wisp.client.menu.ProtectionPanel
import net.jerryxf.wisp.client.menu.SavedPanel
import net.jerryxf.wisp.client.net.OwnPackets
import net.jerryxf.wisp.client.net.PacketKind
import net.jerryxf.wisp.client.net.PacketKinds
import net.jerryxf.wisp.client.render.EntityEsp
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/**
 * Keeps every feature's settings, the switches above them, what was chosen per packet, the layout and the server list in `config/wisp.json`.
 *
 * Nothing has to announce a change: [saveIfChanged] runs once a second and compares.
 */
object SettingsFile {
	val path: Path = FabricLoader.getInstance().configDir.resolve("wisp.json")

	private val gson = GsonBuilder().setPrettyPrinting().create()
	private var saved: JsonObject? = null

	/** All of Wisp back to how it is for a new player, except what they collected: the safelist, saved packets and notes. Baritone's own settings are not Wisp's. */
	fun resetAll() {
		MasterSwitch.mode = MasterSwitch.Mode.AUTO
		Baritone.enabled = true
		for (feature in Features.all) Features.reset(feature.options + feature.elsewhere + feature.enabled)
		PacketKinds.all.forEach(PacketKind::reset)
		HudLayout.parts.forEach(HudPart::reset)
		for (panel in listOf(PacketPanel, SavedPanel, ProtectionPanel, NotesPanel)) panel.unfolded = true
	}

	fun load() {
		// Made now, while everything is still at its default, because it remembers those.
		Features.all
		if (!Files.exists(path)) return
		val json = try {
			JsonParser.parseString(Files.readString(path)).asJsonObject
		} catch (e: Exception) {
			// Keep the unreadable file: the next save would overwrite it.
			val aside = path.resolveSibling("wisp.json.broken")
			Wisp.logger.error("Could not read {}, using defaults. The old file is now {}", path, aside, e)
			Files.move(path, aside, REPLACE_EXISTING)
			return
		}

		attempt("mode") { json.get("mode")?.let { MasterSwitch.read(it.asString) } }
		attempt("baritone") { json.get("baritone")?.let { Baritone.enabled = it.asBoolean } }
		attempt("servers") { ServerAccess.replaceAll(json.getAsJsonArray("servers")?.mapNotNull { ServerAccess.parse(it.asString) }.orEmpty()) }
		(json.get("layout") as? JsonObject)?.let(HudLayout::read)
		(json.get("packets") as? JsonObject)?.let(PacketKinds::read)
		attempt("saved_packets") { json.getAsJsonArray("saved_packets")?.let(OwnPackets::read) }
		attempt("saved_panel_open") { json.get("saved_panel_open")?.let { SavedPanel.unfolded = it.asBoolean } }
		attempt("protection_panel_open") { json.get("protection_panel_open")?.let { ProtectionPanel.unfolded = it.asBoolean } }
		attempt("packet_panel_open") { json.get("packet_panel_open")?.let { PacketPanel.unfolded = it.asBoolean } }
		attempt("notes_panel_open") { json.get("notes_panel_open")?.let { NotesPanel.unfolded = it.asBoolean } }
		val features = json.get("features") as? JsonObject ?: return
		attempt("elytra mode") { (features.get(Features.elytraGuide.id) as? JsonObject)?.let(::joinModes) }
		attempt("esp categories") { (features.get(Features.entityBoxes.id) as? JsonObject)?.let(::splitCategories) }
		for (feature in Features.all) {
			val values = features.get(feature.id) as? JsonObject ?: continue
			for (option in feature.options + feature.elsewhere + feature.enabled) {
				val value = values.get(option.key) ?: continue
				attempt("${feature.id}.${option.key}") { option.read(value) }
			}
		}
	}

	/** What older files have in one, so that everything stays on or off as it was. */
	private fun splitCategories(esp: JsonObject) {
		fun isOn(key: String) = esp.get(key)?.asBoolean == true
		// In 1.0.0 these mobs were hostile or "other".
		if (esp.has("passive") && !esp.has("neutral")) {
			esp.addProperty("neutral", isOn("passive") || isOn("hostile"))
			esp.addProperty("aquatic", isOn("passive"))
			esp.addProperty("villagers", isOn("passive"))
		}
		// In 1.0.0 there was one switch for all tracers, and until 1.1.0 one for all labels. Only what had a box had those.
		for ((all, each) in listOf("tracers" to "tracer", "labels" to "label")) {
			if (esp.has(all)) for (target in EntityEsp.Target.entries) {
				if (!esp.has("${each}_${target.key}")) esp.addProperty("${each}_${target.key}", isOn(all) && isOn(target.key))
			}
		}
	}

	/** In 1.0.0 height was a mode of its own, and speed lost no height. */
	private fun joinModes(elytra: JsonObject) {
		if (elytra.has("pace")) return
		when (elytra.get("mode")?.asString) {
			"height" -> {
				elytra.addProperty("mode", "speed")
				elytra.addProperty("pace", 0)
			}
			"speed" -> elytra.addProperty("pace", 1)
		}
	}

	fun saveIfChanged() {
		val current = snapshot()
		if (current == saved) return
		// Remembered even when writing fails, so a full disk is not logged every second.
		saved = current
		try {
			Files.createDirectories(path.parent)
			// Written next to the real file first, so a crash halfway cannot leave half a file.
			val temporary = path.resolveSibling("wisp.json.tmp")
			Files.writeString(temporary, gson.toJson(current))
			Files.move(temporary, path, REPLACE_EXISTING)
		} catch (e: Exception) {
			Wisp.logger.error("Could not save {}", path, e)
		}
	}

	private fun snapshot() = JsonObject().apply {
		addProperty("mode", MasterSwitch.write())
		addProperty("baritone", Baritone.enabled)
		add("features", JsonObject().apply {
			for (feature in Features.all) {
				add(feature.id, JsonObject().apply {
					add(feature.enabled.key, feature.enabled.write())
					for (option in feature.options + feature.elsewhere) add(option.key, option.write())
				})
			}
		})
		add("packets", PacketKinds.write())
		add("saved_packets", OwnPackets.write())
		addProperty("packet_panel_open", PacketPanel.unfolded)
		addProperty("saved_panel_open", SavedPanel.unfolded)
		addProperty("protection_panel_open", ProtectionPanel.unfolded)
		addProperty("notes_panel_open", NotesPanel.unfolded)
		add("layout", HudLayout.write())
		add("servers", JsonArray().also { array -> ServerAccess.servers.forEach(array::add) })
	}

	/** One bad value, for example from editing the file by hand, should not cost the others. */
	private fun attempt(what: String, read: () -> Unit) {
		try {
			read()
		} catch (e: Exception) {
			Wisp.logger.warn("Ignoring the saved value of {}", what, e)
		}
	}
}
