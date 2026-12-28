package net.jerryxf.wisp.client.command

import com.mojang.brigadier.arguments.BoolArgumentType
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.LongArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument
import net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.jerryxf.wisp.client.chat.ChatLock
import net.jerryxf.wisp.client.chat.amount
import net.jerryxf.wisp.client.chat.fromWisp
import net.jerryxf.wisp.client.flight.ElytraGuide
import net.jerryxf.wisp.client.flight.ElytraHud
import net.jerryxf.wisp.client.health.ServerHealth
import net.jerryxf.wisp.client.menu.MenuAccess
import net.jerryxf.wisp.client.net.OwnPackets
import net.jerryxf.wisp.client.net.PacketDelay
import net.jerryxf.wisp.client.net.PacketDescriber
import net.jerryxf.wisp.client.net.PacketFilter
import net.jerryxf.wisp.client.net.PacketKind
import net.jerryxf.wisp.client.net.PacketKinds
import net.jerryxf.wisp.client.net.PacketLog
import net.jerryxf.wisp.client.net.PacketTap
import net.jerryxf.wisp.client.net.Treatment
import net.jerryxf.wisp.client.notes.Note
import net.jerryxf.wisp.client.notes.Notes
import net.jerryxf.wisp.client.protect.CrashProtection
import net.jerryxf.wisp.client.render.BlockMarks
import net.jerryxf.wisp.client.render.EntityEsp
import net.jerryxf.wisp.client.render.Esp
import net.jerryxf.wisp.client.render.EspTarget
import net.jerryxf.wisp.client.render.StorageEsp
import net.jerryxf.wisp.client.settings.Feature
import net.jerryxf.wisp.client.settings.Features
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.ServerAccess
import net.jerryxf.wisp.client.settings.ServerAccess.Place
import net.jerryxf.wisp.client.speedrun.EyeThrows
import net.jerryxf.wisp.client.speedrun.Run
import net.jerryxf.wisp.client.speedrun.RunTimer
import net.jerryxf.wisp.client.speedrun.TICK_MS
import net.jerryxf.wisp.client.speedrun.timeText
import net.minecraft.ChatFormatting
import net.minecraft.commands.suggestions.SuggestionContext
import net.minecraft.network.chat.Component
import kotlin.reflect.KMutableProperty0
import kotlin.reflect.KMutableProperty1

private typealias Ctx = CommandContext<FabricClientCommandSource>
private typealias Node = LiteralArgumentBuilder<FabricClientCommandSource>

/**
 * `/wisp ...`, a client-side command: it is parsed and run locally and never sent to the server.
 *
 * With a value a command changes a setting and says `ESP: false -> true`. Without one it shows it, `ESP: true`, as Baritone's
 * `#set` does.
 *
 * It changes the same settings as the menu, and [MasterSwitch] decides what runs no matter what is
 * typed here.
 */
object WispCommand {
	private const val SLIDER = "Slider from height to speed"
	private const val ONLY = "Only record these"
	private const val NEVER = "Never record these"

	fun register() {
		ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
			dispatcher.register(
				literal("wisp")
					.executes { status(it) }
					.then(literal("menu").executes {
						MenuAccess.openSoon()
						1
					})
					.then(literal("layout").executes {
						MenuAccess.openLayoutSoon()
						1
					})
					.then(mode())
					.then(esp("esp", EntityEsp, EntityEsp.Target.entries, Features.entityBoxes))
					.then(esp("storage", StorageEsp, StorageEsp.Target.entries, Features.storageBoxes))
					.then(mark())
					.then(note())
					.then(notes())
					.then(eye())
					.then(timer())
					.then(chatLock())
					.then(elytra())
					.then(server())
					.then(protection())
					.then(packets())
			)
		}
	}

	private fun mode(): Node = literal("mode").executes { choose(it, MasterSwitch.mode) }.also { node ->
		for (mode in MasterSwitch.Mode.entries) node.then(literal(mode.key).executes { choose(it, mode) })
	}

	private fun choose(ctx: Ctx, mode: MasterSwitch.Mode): Int =
		change(ctx, "Master switch", { MasterSwitch.mode }, { "${it.label}. ${it.description}" }, { it.label }) { MasterSwitch.mode = mode }

	// ---- rendering -------------------------------------------------------------------------

	private fun <T> esp(command: String, esp: Esp<T>, all: List<T>, feature: Feature): Node where T : Enum<T>, T : EspTarget {
		val node = flag(command, feature.shortName, esp::enabled, feature)
			.then(flag("tracers", "Tracers", esp::tracers).then(blocks("range", "Tracer range", esp::tracerRange)))
			.then(flag("labels", "Labels", esp::labels))
			.then(flag("through_walls", "Through walls", esp::throughWalls))
			.then(blocks("range", "Box range", esp::range))

		// /wisp esp target players|hostile|... is about one category.
		val target = literal("target").executes { say(it, "${feature.shortName} shows: ${esp.targets.joinToString { t -> t.label }.ifEmpty { "nothing" }}") }
		for (kind in all) {
			target.then(
				literal(kind.key).executes { change(it, kind.label, { kind in esp.targets }) }.then(trueOrFalse { ctx, value ->
					change(ctx, kind.label, { kind in esp.targets }) { if (value) esp.targets.add(kind) else esp.targets.remove(kind) }
				})
			)
		}
		return node.then(target)
	}

	private fun blocks(name: String, label: String, range: KMutableProperty0<Int>): Node =
		number(name, "blocks", 1..Esp.MAX_RANGE, label, range, { amount(it, "block") })

	private fun mark(): Node = literal("mark")
		.executes { ctx ->
			val pos = BlockMarks.aimed() ?: return@executes fail(ctx, "Look at a block first.")
			val added = BlockMarks.toggle(pos)
			if (added) BlockMarks.enabled = true
			say(ctx, "${if (added) "Marked" else "Unmarked"} ${pos.toShortString()} (${BlockMarks.count} in total)")
			if (added) warnIfOffHere(ctx, Features.blockMarks) else 1
		}
		.then(literal("clear").executes { say(it, "Removed ${amount(BlockMarks.clear(), "marker")}") })
		.then(flag("through_walls", "Block markers through walls", BlockMarks::throughWalls))

	/** `/wisp note <text>`, and `/wisp note here [text]` with the coordinates. */
	private fun note(): Node = literal("note")
		.executes { listNotes(it) }
		.then(literal("here")
			.executes { noted(it, Notes.addHere("")) }
			.then(argument("text", StringArgumentType.greedyString()).executes { noted(it, Notes.addHere(StringArgumentType.getString(it, "text"))) }))
		.then(argument("text", StringArgumentType.greedyString()).executes { noted(it, Notes.add(StringArgumentType.getString(it, "text"))) })

	private fun noted(ctx: Ctx, note: Note?): Int {
		if (note == null) return fail(ctx, "There is nothing to note.")
		say(ctx, "Noted: ${note.line}")
		return warnIfOffHere(ctx, Features.notes)
	}

	/** What to do with them is not under `note`, where it would be the first word of a new one. */
	private fun notes(): Node = literal("notes")
		.executes { listNotes(it) }
		.then(trueOrFalse { ctx, value -> setFlag(ctx, "Notes", Notes::enabled, value, Features.notes) })
		.then(numbered("mark") { ctx, note -> Notes.mark(note)?.let { fail(ctx, it) } ?: say(ctx, "${if (Notes.isMarked(note)) "Marked" else "Unmarked"} ${note.line}") })
		.then(numbered("send") { _, note ->
			Notes.send(note)
			1
		})
		.then(numbered("pin") { ctx, note ->
			Notes.pin(note, !note.pinned)
			say(ctx, "${if (note.pinned) "Pinned" else "Unpinned"} ${note.line}")
		})
		.then(numbered("delete") { ctx, note ->
			Notes.delete(note)
			say(ctx, "Deleted ${note.line}")
		})

	private fun numbered(name: String, run: (Ctx, Note) -> Int): Node = literal(name).then(argument("number", IntegerArgumentType.integer(1)).executes { ctx ->
		val number = IntegerArgumentType.getInteger(ctx, "number")
		Notes.here.getOrNull(number - 1)?.let { run(ctx, it) } ?: fail(ctx, "There is no note $number. /wisp notes shows them.")
	})

	private fun listNotes(ctx: Ctx): Int {
		val notes = Notes.here
		if (notes.isEmpty()) return say(ctx, "No notes here yet. Add one with /wisp note <text>, or /wisp note here <text> for your coordinates.")
		for ((index, note) in notes.withIndex()) say(ctx, "${index + 1}. ${note.line}${if (note.pinned) ", pinned" else ""}")
		return notes.size
	}

	/** What the links of the stronghold calculator run. */
	private fun eye(): Node {
		fun simple(name: String, run: () -> Unit) = literal(name).executes {
			run()
			1
		}
		fun result(name: String, run: (Int) -> String?) = literal(name).then(argument("number", IntegerArgumentType.integer(1)).executes { ctx ->
			run(IntegerArgumentType.getInteger(ctx, "number"))?.let { fail(ctx, it) } ?: 1
		})
		return literal("eye")
			.executes {
				EyeThrows.tellThrows()
				1
			}
			.then(simple("calculate", EyeThrows::calculate))
			.then(simple("undo", EyeThrows::undo))
			.then(simple("clear", EyeThrows::clear))
			.then(literal("paste").executes { ctx -> EyeThrows.paste()?.let { fail(ctx, it) } ?: 1 })
			.then(result("mark", EyeThrows::mark))
			.then(result("save", EyeThrows::save))
			.then(result("send", EyeThrows::send))
	}

	private fun timer(): Node = literal("timer")
		.executes { ctx -> RunTimer.run?.let { tellRun(ctx, it, "Timer") } ?: say(ctx, "No run yet. /wisp timer start starts one.") }
		.then(trueOrFalse { ctx, value -> setFlag(ctx, Features.runTimer.name, RunTimer::enabled, value, Features.runTimer) })
		.then(literal("start").executes { ctx ->
			RunTimer.enabled = true
			RunTimer.start()?.let { fail(ctx, it) } ?: run {
				say(ctx, "Timer: running")
				warnIfOffHere(ctx, Features.runTimer)
			}
		})
		.then(literal("stop").executes { ctx -> RunTimer.stop()?.let { fail(ctx, it) } ?: say(ctx, "Timer: stopped. Start goes on from here.") })
		.then(literal("reset").executes { ctx ->
			val running = RunTimer.run?.state == Run.State.RUNNING
			RunTimer.reset()
			if (running) RunTimer.start()
			say(ctx, if (running) "Timer: started over" else "Timer: cleared")
		})
		.then(literal("best")
			.executes { ctx -> RunTimer.best?.let { tellRun(ctx, it, "Your best") } ?: say(ctx, "No finished run yet.") }
			.then(literal("clear").executes { ctx ->
				RunTimer.forgetBest()
				say(ctx, "Forgot your best run.")
			}))

	private fun tellRun(ctx: Ctx, run: Run, name: String): Int {
		say(ctx, "$name: ${timeText(run.ticks * TICK_MS)} in the game, ${timeText(RunTimer.realMs(run))} in real time${if (run.state == Run.State.STOPPED) ", stopped" else ""}")
		if (run.splits.isNotEmpty()) say(ctx, run.splits.entries.joinToString { (split, time) -> "${split.label} ${timeText(time.ticks * TICK_MS, tenths = false)}" })
		return 1
	}

	/** `send` is what the link of a stopped message runs. */
	private fun chatLock(): Node = literal("chatlock")
		.executes { lockChat(it, ChatLock.enabled) }
		.then(trueOrFalse(::lockChat))
		.then(literal("send").then(argument("number", IntegerArgumentType.integer(1)).executes {
			if (ChatLock.send(IntegerArgumentType.getInteger(it, "number"))) 1 else fail(it, "That message was already sent, or is no longer there.")
		}))

	private fun lockChat(ctx: Ctx, locked: Boolean): Int {
		change(ctx, "Chat lock", { ChatLock.enabled }, { if (it) "true. Messages are not sent until you click on them." else "false" }) { ChatLock.enabled = locked }
		// With the master switch on All off they are sent after all.
		return warnIfOffHere(ctx, Features.chatLock)
	}

	// ---- flying, the server and the game ---------------------------------------------------

	private fun elytra(): Node = flag("elytra", Features.elytraGuide.name, ElytraHud::enabled, Features.elytraGuide)
		.then(literal("speed").executes { fly(it, ElytraHud.Mode.SPEED) })
		.then(literal("glide").executes { fly(it, ElytraHud.Mode.GLIDE) })
		// Not `off`, which sounds like switching off the whole feature.
		.then(literal("numbers").executes { fly(it, ElytraHud.Mode.OFF) })
		.then(literal("slider")
			.executes { change(it, SLIDER, { ElytraHud.pace + 1 }) }
			.then(argument("step", IntegerArgumentType.integer(1, ElytraGuide.PACES)).executes {
				change(it, SLIDER, { ElytraHud.pace + 1 }) { ElytraHud.pace = IntegerArgumentType.getInteger(it, "step") - 1 }
				// As in the menu, where moving the slider also chooses its mode.
				if (ElytraHud.mode == ElytraHud.Mode.SPEED && ElytraHud.enabled) 1 else fly(it, ElytraHud.Mode.SPEED)
			}))

	private fun fly(ctx: Ctx, mode: ElytraHud.Mode): Int {
		change(ctx, "Flight mode", { ElytraHud.mode }, { it.label }, { it.label }) { ElytraHud.mode = mode }
		if (!ElytraHud.enabled) change(ctx, Features.elytraGuide.name, { ElytraHud.enabled }) { ElytraHud.enabled = true }
		return warnIfOffHere(ctx, Features.elytraGuide)
	}

	private fun protection(): Node = flag("protection", Features.crashProtection.name, CrashProtection::enabled, Features.crashProtection)
		.then(number("max", "entities", CrashProtection.ENTITY_RANGE, Features.maxEntities.name, CrashProtection::maxEntities))

	private fun server(): Node = flag("server", Features.serverHealth.name, ServerHealth::enabled, Features.serverHealth)

	// ---- network ---------------------------------------------------------------------------

	private fun packets(): Node = literal("packets")
		.executes { packetStatus(it) }
		.then(flag("record", "Packet recorder", PacketLog::enabled))
		.then(flag("control", "Packet control", PacketTap::control, Features.packetControl))
		.then(pattern("include", ONLY, "all", PacketFilter.include))
		.then(pattern("exclude", NEVER, "none", PacketFilter.exclude))
		.then(literal("normal").then(kind { ctx, kind -> choose(ctx, kind, Treatment.NORMAL) }))
		.then(literal("hold").then(kind { ctx, kind -> choose(ctx, kind, Treatment.HOLD) }))
		.then(literal("drop").then(kind { ctx, kind -> choose(ctx, kind, Treatment.DROP) }).then(literal("held").executes { say(it, "Dropped ${amount(PacketDelay.discard(), "packet")}") }))
		.then(literal("log").then(kindSwitch("logged", PacketKind::log)))
		.then(literal("pin").then(kindSwitch("pinned", PacketKind::pinned)))
		.then(literal("send").then(argument("name", StringArgumentType.greedyString())
			.suggests { _, builder -> SuggestionContext.suggest(OwnPackets.saved.map { it.name }, builder) }
			.executes { ctx ->
				val name = StringArgumentType.getString(ctx, "name")
				val packet = OwnPackets.find(name) ?: return@executes fail(ctx, "No saved packet is called $name.")
				val problem = packet.send()
				if (problem == null) say(ctx, if (packet.times == 1) "Sent ${packet.name}" else "Sent ${packet.name} ${packet.times} times") else fail(ctx, "${packet.name}: $problem")
			}))
		.then(literal("release").executes { say(it, "Released ${amount(PacketDelay.release(), "packet")}") })
		.then(literal("reset").executes {
			for (kind in PacketKinds.all) {
				kind.choose(Treatment.NORMAL)
				kind.log = false
			}
			say(it, "Every packet is back to Normal, and none are logged.")
		})
		.then(
			literal("filters")
				.executes { packetStatus(it) }
				.then(literal("clear").executes {
					PacketFilter.clear()
					say(it, "Filters cleared.")
				})
		)
		.then(
			literal("recent")
				.executes { recent(it, 10) }
				.then(argument("count", IntegerArgumentType.integer(1, 50)).executes {
					recent(it, IntegerArgumentType.getInteger(it, "count"))
				})
		)
		.then(
			literal("show").then(
				argument("number", LongArgumentType.longArg(1)).executes { ctx ->
					val entry = PacketLog.find(LongArgumentType.getLong(ctx, "number"))
						?: return@executes fail(ctx, "That packet is no longer recorded.")
					say(ctx, entry.summary())
					say(ctx, "${entry.packet.javaClass.simpleName} ${PacketDescriber.describe(entry.packet, 1500)}")
				}
			)
		)
		.then(
			literal("stats")
				.executes { ctx ->
					val stats = PacketLog.stats()
					say(ctx, "${stats.size} packet types, ${stats.sumOf { it.second }} packets")
					for ((id, count) in stats.take(15)) say(ctx, "  $count × $id")
					1
				}
				.then(literal("reset").executes {
					PacketLog.reset()
					say(it, "Recorded packets and counts cleared.")
				})
		)
		.then(
			literal("delay")
				.executes { packetStatus(it) }
				.then(delay("sent", PacketDelay::outboundMs))
				.then(delay("received", PacketDelay::inboundMs))
				.then(delay("both", PacketDelay::outboundMs, PacketDelay::inboundMs))
				.then(kindArgument().then(argument("ms", IntegerArgumentType.integer(0, PacketDelay.MAX_MS)).executes { ctx ->
					val kind = findKind(ctx) ?: return@executes 0
					choose(ctx, kind, Treatment.DELAY, IntegerArgumentType.getInteger(ctx, "ms"))
				}))
		)

	private fun delay(name: String, vararg times: KMutableProperty0<Int>): Node {
		fun set(ctx: Ctx, ms: Int?): Int {
			for (time in times) change(ctx, if (time == PacketDelay::outboundMs) "Delay sent" else "Delay received", time::get, { "$it ms" }) { if (ms != null) time.set(ms) }
			if (ms == null || ms == 0) return 1
			PacketTap.control = true
			return warnIfOffHere(ctx, Features.packetControl)
		}
		return literal(name).executes { set(it, null) }
			.then(argument("ms", IntegerArgumentType.integer(0, PacketDelay.MAX_MS)).executes { set(it, IntegerArgumentType.getInteger(it, "ms")) })
	}

	private fun choose(ctx: Ctx, kind: PacketKind, treatment: Treatment, delayMs: Int = kind.delayMs): Int {
		change(ctx, kind.commandName, { if (kind.treatment == Treatment.DELAY) "Delay ${kind.delayMs} ms" else kind.treatment.label }) {
			kind.delayMs = delayMs
			kind.choose(treatment)
		}
		return if (treatment == Treatment.NORMAL) 1 else warnIfOffHere(ctx, Features.packetControl)
	}

	/** A packet by name, such as `container_click`, or `sent.container_close` when both directions have it. */
	private fun kind(run: (Ctx, PacketKind) -> Int) = kindArgument().executes { ctx -> findKind(ctx)?.let { run(ctx, it) } ?: 0 }

	/** `<packet>` says what is chosen for it, `<packet> true|false` chooses it. */
	private fun kindSwitch(what: String, property: KMutableProperty1<PacketKind, Boolean>) =
		kind { ctx, kind -> change(ctx, "${kind.commandName} $what", { property.get(kind) }) }.then(trueOrFalse { ctx, value ->
			val kind = findKind(ctx) ?: return@trueOrFalse 0
			change(ctx, "${kind.commandName} $what", { property.get(kind) }) { property.set(kind, value) }
		})

	private fun kindArgument() = argument("packet", StringArgumentType.word()).suggests { _, builder ->
		// Any part of the name will do, because nobody knows how they start.
		PacketKinds.all.map { it.commandName }.filter { builder.remainingLowerCase in it }.forEach(builder::suggest)
		builder.buildFuture()
	}

	private fun findKind(ctx: Ctx): PacketKind? {
		val text = StringArgumentType.getString(ctx, "packet").lowercase()
		return PacketKinds.find(text).also { if (it == null) fail(ctx, "No packet is called $text. If it goes both ways, type sent.$text or received.$text.") }
	}

	/**
	 * `<name> <text>` adds or removes a substring pattern; suggestions are the packet ids recorded so
	 * far. Adding one switches on recording.
	 */
	private fun pattern(name: String, label: String, empty: String, list: MutableList<String>): Node = literal(name).then(
		argument("text", StringArgumentType.greedyString())
			.suggests { _, builder -> SuggestionContext.suggest(PacketLog.knownIds(), builder) }
			.executes {
				val text = StringArgumentType.getString(it, "text").trim().lowercase()
				change(it, label, { list.joinToString().ifEmpty { empty } }) {
					val added = if (list.remove(text)) false else list.add(text)
					if (added) PacketLog.enabled = true
				}
			}
	)

	private fun recent(ctx: Ctx, count: Int): Int {
		val entries = PacketLog.tail(count)
		if (entries.isEmpty()) {
			return fail(ctx, if (PacketLog.enabled) "Nothing recorded yet." else "The packet recorder is off. Turn it on with /wisp packets record true.")
		}
		val newest = entries.last().nanos
		for (entry in entries) {
			val agoMs = (newest - entry.nanos) / 1_000_000
			say(ctx, "${entry.summary()}  -${agoMs} ms")
		}
		return entries.size
	}

	// ---- shared ----------------------------------------------------------------------------

	/** Where the player is and what runs there. */
	private fun status(ctx: Ctx): Int {
		val place = when (ServerAccess.place) {
			Place.NOWHERE -> "Not in a world"
			Place.SINGLEPLAYER -> "Singleplayer"
			else -> ServerAccess.address ?: "Server without an address"
		}
		say(ctx, "$place. Master switch: ${MasterSwitch.mode.label}")
		val (on, off) = Features.all.partition { it.enabled.get() }
		val (running, stopped) = on.partition { it.allowed }
		fun names(features: List<Feature>) = features.joinToString { it.shortName }.ifEmpty { "none" }
		say(ctx, "On: ${names(running)}")
		say(ctx, "Off: ${names(off)}")
		if (stopped.isNotEmpty()) say(ctx, "${if (MasterSwitch.mode == MasterSwitch.Mode.AUTO) "Off here" else "Off in ${MasterSwitch.mode.label}"}: ${names(stopped)}")
		if (PacketDelay.onHold > 0) say(ctx, "${amount(PacketDelay.onHold, "packet")} held")
		return 1
	}

	/** What was chosen for packets. */
	private fun packetStatus(ctx: Ctx): Int {
		say(ctx, "Packet control: ${PacketTap.control}, ${amount(PacketDelay.onHold, "packet")} held")
		say(ctx, "Delay sent: ${PacketDelay.outboundMs} ms, Delay received: ${PacketDelay.inboundMs} ms")
		for (treatment in Treatment.entries - Treatment.NORMAL) list(ctx, treatment.label) { it.treatment == treatment }
		list(ctx, "Pinned") { it.pinned }
		list(ctx, "Logged") { it.log }
		say(ctx, "Packet recorder: ${PacketLog.enabled}. $ONLY: ${PacketFilter.include.joinToString().ifEmpty { "all" }}. $NEVER: ${PacketFilter.exclude.joinToString().ifEmpty { "none" }}")
		return 1
	}

	/** Not when there are none. */
	private fun list(ctx: Ctx, label: String, which: (PacketKind) -> Boolean) {
		val names = PacketKinds.all.filter(which).joinToString { it.commandName }
		if (names.isNotEmpty()) say(ctx, "$label: $names")
	}

	/**
	 * [label] is what it is called in chat. `<name>` shows the setting, `<name> true|false` changes it. For the switch of a [feature] it
	 * also says when that may not run here.
	 */
	private fun flag(name: String, label: String, property: KMutableProperty0<Boolean>, feature: Feature? = null): Node = literal(name)
		.executes { setFlag(it, label, property, property.get(), feature) }
		.then(trueOrFalse { ctx, value -> setFlag(ctx, label, property, value, feature) })

	private fun setFlag(ctx: Ctx, label: String, property: KMutableProperty0<Boolean>, value: Boolean, feature: Feature?): Int {
		change(ctx, label, property::get) { if (property.get() != value) property.set(value) }
		return if (value && feature != null) warnIfOffHere(ctx, feature) else 1
	}

	private fun trueOrFalse(run: (Ctx, Boolean) -> Int) =
		argument("value", BoolArgumentType.bool()).executes { run(it, BoolArgumentType.getBool(it, "value")) }

	/** `<name>` shows a number, `<name> <number>` changes it. */
	private fun number(name: String, unit: String, range: IntRange, label: String, property: KMutableProperty0<Int>, text: (Int) -> String = Int::toString): Node = literal(name)
		.executes { change(it, label, property::get, text) }
		.then(argument(unit, IntegerArgumentType.integer(range.first, range.last)).executes {
			change(it, label, property::get, text) { property.set(IntegerArgumentType.getInteger(it, unit)) }
		})

	/** Does [set] and says what came of it: `Box range: 64 -> 32 blocks`, or only the value when it stayed the same. [short] is for the old one. */
	private fun <T> change(ctx: Ctx, label: String, value: () -> T, text: (T) -> String = { it.toString() }, short: (T) -> String = { it.toString() }, set: () -> Unit = {}): Int {
		val old = value()
		set()
		val new = value()
		return say(ctx, "$label: ${if (old == new) "" else "${short(old)} -> "}${text(new)}")
	}

	private fun warnIfOffHere(ctx: Ctx, feature: Feature): Int {
		if (feature.enabled.get() && !feature.allowed) {
			val why = if (MasterSwitch.mode == MasterSwitch.Mode.AUTO) "this server is not on your safelist" else "the master switch is on ${MasterSwitch.mode.label}"
			say(ctx, "${feature.shortName} stays off: $why")
		}
		return 1
	}

	private fun say(ctx: Ctx, text: String): Int {
		ctx.source.sendFeedback(fromWisp(Component.literal(text).withStyle(ChatFormatting.WHITE)))
		return 1
	}

	private fun fail(ctx: Ctx, text: String): Int {
		ctx.source.sendError(fromWisp(Component.literal(text)))
		return 0
	}
}
