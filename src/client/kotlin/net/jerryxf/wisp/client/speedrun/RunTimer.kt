package net.jerryxf.wisp.client.speedrun

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.loader.api.FabricLoader
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.chat.tellPlayer
import net.jerryxf.wisp.client.menu.MenuAccess
import net.jerryxf.wisp.client.settings.CurrentWorld
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.LevelLoadingScreen
import net.minecraft.client.gui.screens.WinScreen
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.contents.TranslatableContents
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket
import net.minecraft.world.entity.boss.enderdragon.EnderDragon
import net.minecraft.world.level.GameType
import net.minecraft.world.level.Level
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlin.math.abs

/**
 * Times a run through the game. The time in the game goes by the ticks of the world, so it stands still while singleplayer is paused, and it
 * is what runs are compared by. The real time goes on for as long as the player is in the world.
 *
 * Runs are kept per world, so that one with friends can go on another day. They are in a file of their own, because they are the player's
 * and no reset may touch them. Client thread only.
 */
object RunTimer {
	val path: Path = FabricLoader.getInstance().configDir.resolve("wisp-timer.json")

	// Free in the game. O is for its friends list.
	val key = KeyMapping("key.wisp.timer", InputConstants.KEY_U, MenuAccess.category)

	/** Off at first, or it would be there in every new world of somebody who does not run. */
	var enabled = false
	var showSplits = true
	var showReal = true
	var friends = true
	var automatic = true

	/** The latest worlds. The last one was changed last. */
	private val runs = LinkedHashMap<String, Run>()
	private const val KEPT = 20

	/** The fastest run, alone and with others. */
	private val bests = HashMap<String, Run>()

	private var world: String? = null

	/** The run of the world the player is in. */
	val run: Run? get() = world?.let(runs::get)

	/** What it is compared with. */
	val best: Run? get() = bests[category]

	/** With friends the same things go faster, so those are apart. */
	private val category: String get() = Minecraft.getInstance().singleplayerServer.let { if (it != null && !it.isPublished) "alone" else "friends" }

	private var ticksToSave = 0

	/** When the real time was last added, or 0. */
	private var addedAt = 0L

	/** The last time of the world that made sense. Null until the server said what it is. */
	private var clock: Long? = null

	/** A new world that has not shown yet. */
	private var isNew = false

	fun register() {
		KeyMappingHelper.registerKeyMapping(key)
		ClientTickEvents.END_CLIENT_TICK.register(::tick)
		ClientLifecycleEvents.CLIENT_STOPPING.register { save() }
		ClientReceiveMessageEvents.GAME.register { message, _ -> onMessage(message) }
	}

	fun onLeaveWorld() {
		if (world != null) save()
		world = null
		clock = null
		addedAt = 0
		isNew = false
	}

	private val isAllowed get() = enabled && MasterSwitch.allowsSafe

	private fun tick(minecraft: Minecraft) {
		val level = minecraft.level
		val player = minecraft.player
		var pressed = false
		while (key.consumeClick()) pressed = true
		if (level == null || player == null) return
		if (world == null) {
			world = CurrentWorld.id
			val server = minecraft.singleplayerServer
			isNew = server != null && server.overworld().levelData.gameTime < NEW_TICKS
			// Of a deleted world with the same name and seed, as when practising one seed.
			if (isNew) world?.let(runs::remove)
		}
		if (!isAllowed) {
			addedAt = 0
			clock = null
			// Switched on later, this world is not new anymore.
			isNew = false
			return
		}
		if (pressed) toggle()
		if (isNew && minecraft.gui.screen() !is LevelLoadingScreen) {
			isNew = false
			val mode = minecraft.gameMode?.playerMode
			if (automatic && (mode == GameType.SURVIVAL || mode == GameType.ADVENTURE)) start()
		}
		val run = run
		if (run?.state != Run.State.RUNNING) {
			addedAt = 0
			clock = null
			return
		}
		val now = System.nanoTime()
		if (addedAt != 0L) run.realMs += (now - addedAt) / 1_000_000
		// What is left after whole milliseconds counts the next time.
		addedAt = if (addedAt == 0L) now else now - (now - addedAt) % 1_000_000
		count(run, level.levelData.gameTime)

		if (level.dimension() == Level.NETHER) pass(Split.NETHER)
		if (level.dimension() == Level.END) {
			pass(Split.END)
			if (Split.DRAGON !in run.splits && level.entitiesForRendering().any { it is EnderDragon && it.isDeadOrDying }) pass(Split.DRAGON)
			// They only come after the portal. The ones from the title screen have no world.
			if (minecraft.gui.screen() is WinScreen) finish()
		}
		if (++ticksToSave >= SAVE_TICKS) save()
	}

	/** In another dimension the time starts at 0 until the server says what it is, and that also takes a moment after joining. */
	private fun count(run: Run, time: Long) {
		val before = clock
		if (before == null) {
			if (time > 0) clock = time
			return
		}
		if (time < before - JUMP) return
		clock = time
		if (time <= before + JUMP) run.ticks = (run.ticks + time - before).coerceAtLeast(0)
	}

	/** The real time of this moment, and not of the last tick. */
	fun realMs(run: Run): Long = run.realMs + if (addedAt == 0L || run.state != Run.State.RUNNING) 0 else (System.nanoTime() - addedAt) / 1_000_000

	private fun pass(split: Split) {
		val run = run ?: return
		if (run.state != Run.State.RUNNING || split in run.splits) return
		run.splits[split] = RunTime(run.ticks, run.realMs)
		save()
	}

	private fun finish() {
		val run = run ?: return
		pass(Split.FINISH)
		run.state = Run.State.FINISHED
		val before = best
		val isBest = before == null || run.ticks < before.ticks
		val compared = if (before == null) "" else (run.ticks - before.ticks).let { " ${timeText(abs(it) * TICK_MS)} ${if (it < 0) "faster" else "slower"} than your best." }
		if (isBest) {
			// The one on the screen still shows the difference with the best before it.
			previousBest = before
			bests[category] = run
		} else previousBest = null
		save()
		tellPlayer("Finished in ${timeText(run.ticks * TICK_MS)} in the game, ${timeText(run.realMs)} in real time.$compared${if (isBest) " That is your new best!" else ""}")
	}

	/** What a run that became the best was compared with. */
	private var previousBest: Run? = null

	/** What the display compares [run] with. */
	fun compared(run: Run): Run? = best.let { if (it != null && run.state == Run.State.FINISHED && it.ticks == run.ticks && it.realMs == run.realMs) previousBest else it }

	// ---- what the player does --------------------------------------------------------------------

	/** Starts one, or goes on with one that was stopped. Returns what went wrong, or null. */
	fun start(): String? {
		val world = world ?: CurrentWorld.id ?: return "You are not in a world."
		val run = run
		if (run?.state == Run.State.RUNNING) return "It is already running. /wisp timer reset starts over."
		if (run?.state == Run.State.STOPPED) run.state = Run.State.RUNNING else begin(world)
		save()
		return null
	}

	private fun begin(world: String) {
		runs.remove(world)
		runs[world] = Run()
		if (runs.size > KEPT) runs.remove(runs.keys.first())
		clock = null
		addedAt = 0
	}

	fun stop(): String? {
		val run = run?.takeIf { it.state == Run.State.RUNNING } ?: return "It is not running."
		run.realMs = realMs(run)
		run.state = Run.State.STOPPED
		save()
		return null
	}

	fun reset() {
		world?.let(runs::remove)
		clock = null
		addedAt = 0
		save()
	}

	fun forgetBest() {
		bests.remove(category)
		previousBest = null
		save()
	}

	private fun toggle() {
		if (run?.state == Run.State.RUNNING) stop() else start()
	}

	// ---- signs of a split ------------------------------------------------------------------------

	/** On the network thread. What the player had already comes with a reset, when they join. */
	fun onReceive(packet: Packet<*>) {
		if (!enabled || packet !is ClientboundUpdateAdvancementsPacket || packet.shouldReset()) return
		val passed = packet.progress().filter { (_, progress) -> progress.completedCriteria.any() }.keys.filter { it.namespace == "minecraft" }.mapNotNull { Split.ofAdvancement(it.path) }
		if (passed.isNotEmpty()) Minecraft.getInstance().execute { if (isAllowed) passed.forEach(::pass) }
	}

	/** Everybody hears of an advancement, in the chat. */
	private fun onMessage(message: Component) {
		if (!isAllowed || !friends || run?.state != Run.State.RUNNING) return
		val contents = message.contents as? TranslatableContents ?: return
		if (!contents.key.startsWith("chat.type.advancement.")) return
		val title = contents.args.getOrNull(1) as? Component ?: return
		Split.entries.firstOrNull { it.titleKey != null && mentions(title, it.titleKey) }?.let(::pass)
	}

	/** The title is inside brackets, which are a text of their own. */
	private fun mentions(text: Component, key: String): Boolean {
		val contents = text.contents as? TranslatableContents
		return contents?.key == key || contents?.args.orEmpty().any { it is Component && mentions(it, key) } || text.siblings.any { mentions(it, key) }
	}

	// ---- the file --------------------------------------------------------------------------------

	fun load() {
		runs.clear()
		bests.clear()
		previousBest = null
		if (!Files.exists(path)) return
		try {
			val json = JsonParser.parseString(Files.readString(path)).asJsonObject
			for ((name, run) in json.getAsJsonObject("best").entrySet()) bests[name] = Run.read(run.asJsonObject)
			for ((name, run) in json.getAsJsonObject("runs").entrySet()) runs[name] = Run.read(run.asJsonObject)
		} catch (e: Exception) {
			// Keep the unreadable file: the next run would overwrite it.
			val aside = path.resolveSibling("wisp-timer.json.broken")
			Wisp.logger.error("Could not read {}. The old file is now {}", path, aside, e)
			runs.clear()
			bests.clear()
			Files.move(path, aside, REPLACE_EXISTING)
		}
	}

	private fun save() {
		ticksToSave = 0
		if (runs.isEmpty() && bests.isEmpty() && !Files.exists(path)) return
		val json = JsonObject()
		json.add("best", JsonObject().also { all -> for ((name, run) in bests) all.add(name, run.write()) })
		json.add("runs", JsonObject().also { all -> for ((name, run) in runs) all.add(name, run.write()) })
		try {
			Files.createDirectories(path.parent)
			// Written next to the real file first, so a crash halfway cannot leave half a file.
			val temporary = path.resolveSibling("wisp-timer.json.tmp")
			Files.writeString(temporary, gson.toJson(json))
			Files.move(temporary, path, REPLACE_EXISTING)
		} catch (e: Exception) {
			Wisp.logger.error("Could not save {}", path, e)
		}
	}

	private val gson = GsonBuilder().setPrettyPrinting().create()

	/** A world that is this young was just made. */
	private const val NEW_TICKS = 100

	/** A minute. When the time of the world changes by more at once, it was not the time that passed. */
	private const val JUMP = 1200

	/** Every ten seconds, for when the game crashes. */
	private const val SAVE_TICKS = 200
}
