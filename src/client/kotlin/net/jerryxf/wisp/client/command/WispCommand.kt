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
import net.jerryxf.wisp.client.render.BlockMarks
import net.jerryxf.wisp.client.render.EntityEsp
import net.jerryxf.wisp.client.render.WorldRender
import net.jerryxf.wisp.client.settings.Feature
import net.jerryxf.wisp.client.settings.Features
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.ServerAccess
import net.minecraft.ChatFormatting
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.network.chat.Component
import kotlin.reflect.KMutableProperty0

private typealias Ctx = CommandContext<FabricClientCommandSource>
private typealias Node = LiteralArgumentBuilder<FabricClientCommandSource>

/**
 * `/wisp ...`, a client-side command: it is parsed and run locally and never sent to the server.
 *
 * It changes the same settings as the menu, and [MasterSwitch] decides what runs no matter what is
 * typed here.
 */
object WispCommand {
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
					.then(esp())
					.then(mark())
					.then(chat())
					.then(packets())
			)
		}
	}

	private fun mode(): Node = literal("mode").also { node ->
		for (mode in MasterSwitch.Mode.entries) {
			node.then(literal(mode.key).executes {
				MasterSwitch.mode = mode
				say(it, "${mode.label}: ${mode.description}")
			})
		}
	}

	// ---- rendering -------------------------------------------------------------------------

	private fun esp(): Node {
		val node = literal("esp")
			.executes { set(it, "esp", EntityEsp::enabled, !EntityEsp.enabled, Features.entityBoxes) }
			.then(flag("tracers", EntityEsp::tracers))
			.then(flag("labels", EntityEsp::labels))
			.then(flag("walls", EntityEsp::throughWalls))
			.then(blocks("range", EntityEsp::range))
			.then(blocks("tracer_range", EntityEsp::tracerRange))

		// /wisp esp target players|hostile|... toggles one category.
		val target = literal("target")
		for (kind in EntityEsp.Target.entries) {
			target.then(
				literal(kind.key).executes {
					if (!EntityEsp.targets.remove(kind)) EntityEsp.targets.add(kind)
					say(it, "esp targets = ${EntityEsp.targets.joinToString { t -> t.name.lowercase() }}")
				}
			)
		}
		return node.then(target)
	}

	private fun blocks(name: String, range: KMutableProperty0<Int>): Node = literal(name).then(
		argument("blocks", IntegerArgumentType.integer(1, EntityEsp.MAX_RANGE)).executes {
			range.set(IntegerArgumentType.getInteger(it, "blocks"))
			say(it, "esp $name = ${range.get()}")
		}
	)

	private fun mark(): Node = literal("mark")
		.executes { ctx ->
			val pos = BlockMarks.aimed() ?: return@executes fail(ctx, "look at a block first")
			val added = BlockMarks.toggle(pos)
			if (added) BlockMarks.enabled = true
			say(ctx, "${if (added) "marked" else "unmarked"} ${pos.toShortString()} (${BlockMarks.count} total)")
			if (added) warnIfOffHere(ctx, Features.blockMarks) else 1
		}
		.then(literal("clear").executes { say(it, "cleared ${BlockMarks.clear()} marks") })
		.then(flag("walls", BlockMarks::throughWalls))

	/** `off` stops messages from being sent, as the chat lock in the menu. `send` is what the link of a stopped message runs. */
	private fun chat(): Node = literal("chat")
		.executes { say(it, if (ChatLock.enabled) "chat is off, messages are not sent" else "chat is on") }
		.then(literal("off").executes {
			ChatLock.enabled = true
			say(it, "chat is off: messages are not sent until you click on them")
			// With the master switch on All off they are sent after all.
			warnIfOffHere(it, Features.chatLock)
		})
		.then(literal("on").executes {
			ChatLock.enabled = false
			say(it, "chat is on")
		})
		.then(literal("send").then(argument("number", IntegerArgumentType.integer(1)).executes {
			if (ChatLock.send(IntegerArgumentType.getInteger(it, "number"))) 1 else fail(it, "that message was already sent, or is gone")
		}))

	// ---- network ---------------------------------------------------------------------------

	private fun packets(): Node = literal("packets")
		.executes { status(it) }
		.then(flag("record", PacketLog::enabled))
		.then(flag("control", PacketTap::control, Features.packetControl))
		.then(pattern("include", PacketFilter.include))
		.then(pattern("exclude", PacketFilter.exclude))
		.then(literal("normal").then(kind { ctx, kind -> choose(ctx, kind, Treatment.NORMAL) }))
		.then(literal("hold").then(kind { ctx, kind -> choose(ctx, kind, Treatment.HOLD) }))
		.then(literal("drop").then(kind { ctx, kind -> choose(ctx, kind, Treatment.DROP) }))
		.then(literal("log").then(kind { ctx, kind ->
			kind.log = !kind.log
			say(ctx, "${kind.commandName}: ${if (kind.log) "shown in chat" else "not shown in chat"}")
		}))
		.then(literal("pin").then(kind { ctx, kind ->
			kind.pinned = !kind.pinned
			say(ctx, "${kind.commandName}: ${if (kind.pinned) "on the panel in the inventory" else "not on the panel"}")
		}))
		.then(literal("send").then(argument("name", StringArgumentType.greedyString())
			.suggests { _, builder -> SharedSuggestionProvider.suggest(OwnPackets.saved.map { it.name }, builder) }
			.executes { ctx ->
				val name = StringArgumentType.getString(ctx, "name")
				val packet = OwnPackets.find(name) ?: return@executes fail(ctx, "no saved packet is called $name")
				val problem = packet.send()
				if (problem == null) say(ctx, "sent ${packet.name}, ${packet.times} times") else fail(ctx, "${packet.name}: $problem")
			}))
		.then(literal("release").executes { say(it, "released ${PacketDelay.release()} packets") })
		.then(literal("discard").executes { say(it, "threw away ${PacketDelay.discard()} packets") })
		.then(literal("reset").executes {
			for (kind in PacketKinds.all) {
				kind.choose(Treatment.NORMAL)
				kind.log = false
			}
			say(it, "every packet is back to normal, and none is shown in chat")
		})
		.then(
			literal("filters")
				.executes { status(it) }
				.then(literal("clear").executes {
					PacketFilter.clear()
					say(it, "filters cleared")
				})
		)
		.then(
			literal("tail")
				.executes { tail(it, 10) }
				.then(argument("count", IntegerArgumentType.integer(1, 50)).executes {
					tail(it, IntegerArgumentType.getInteger(it, "count"))
				})
		)
		.then(
			literal("show").then(
				argument("seq", LongArgumentType.longArg(1)).executes { ctx ->
					val entry = PacketLog.find(LongArgumentType.getLong(ctx, "seq"))
						?: return@executes fail(ctx, "that packet is no longer in the buffer")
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
					say(it, "packet log and counters reset")
				})
		)
		.then(
			literal("delay")
				.executes { status(it) }
				.then(delay("out") { PacketDelay.outboundMs = it })
				.then(delay("in") { PacketDelay.inboundMs = it })
				.then(delay("both") {
					PacketDelay.outboundMs = it
					PacketDelay.inboundMs = it
				})
				.then(kindArgument().then(argument("ms", IntegerArgumentType.integer(0, PacketDelay.MAX_MS)).executes { ctx ->
					val kind = findKind(ctx) ?: return@executes 0
					kind.delayMs = IntegerArgumentType.getInteger(ctx, "ms")
					choose(ctx, kind, Treatment.DELAY)
				}))
		)

	private fun delay(name: String, apply: (Int) -> Unit): Node = literal(name).then(
		argument("ms", IntegerArgumentType.integer(0, PacketDelay.MAX_MS)).executes {
			val ms = IntegerArgumentType.getInteger(it, "ms")
			apply(ms)
			if (ms > 0) PacketTap.control = true
			say(it, "delay: out ${PacketDelay.outboundMs} ms, in ${PacketDelay.inboundMs} ms")
			warnIfOffHere(it, Features.packetControl)
		}
	)

	private fun choose(ctx: Ctx, kind: PacketKind, treatment: Treatment): Int {
		kind.choose(treatment)
		say(ctx, "${kind.commandName}: ${treatment.label.lowercase()}${if (treatment == Treatment.DELAY) " ${kind.delayMs} ms" else ""}")
		return if (treatment == Treatment.NORMAL) 1 else warnIfOffHere(ctx, Features.packetControl)
	}

	/** A packet by name, such as `container_click`, or `sent.container_close` when both directions have it. */
	private fun kind(run: (Ctx, PacketKind) -> Int) = kindArgument().executes { ctx -> findKind(ctx)?.let { run(ctx, it) } ?: 0 }

	private fun kindArgument() = argument("packet", StringArgumentType.word()).suggests { _, builder ->
		// Any part of the name will do, because nobody knows how they start.
		PacketKinds.all.map { it.commandName }.filter { builder.remainingLowerCase in it }.forEach(builder::suggest)
		builder.buildFuture()
	}

	private fun findKind(ctx: Ctx): PacketKind? {
		val text = StringArgumentType.getString(ctx, "packet").lowercase()
		return PacketKinds.find(text).also { if (it == null) fail(ctx, "no packet is called $text, or both sent.$text and received.$text are") }
	}

	/**
	 * `<name> <text>` adds or removes a substring pattern; suggestions are the packet ids recorded so
	 * far. Adding one switches on recording.
	 */
	private fun pattern(name: String, list: MutableList<String>): Node = literal(name).then(
		argument("text", StringArgumentType.greedyString())
			.suggests { _, builder -> SharedSuggestionProvider.suggest(PacketLog.knownIds(), builder) }
			.executes {
				val text = StringArgumentType.getString(it, "text").trim().lowercase()
				val added = if (list.remove(text)) false else list.add(text)
				if (added) PacketLog.enabled = true
				say(it, "$name ${if (added) "+" else "-"} \"$text\" → ${list.ifEmpty { "none" }}")
			}
	)

	private fun tail(ctx: Ctx, count: Int): Int {
		val entries = PacketLog.tail(count)
		if (entries.isEmpty()) {
			return fail(ctx, if (PacketLog.enabled) "nothing recorded yet" else "the packet recorder is off, turn it on with /wisp packets record")
		}
		val newest = entries.last().nanos
		for (entry in entries) {
			val agoMs = (newest - entry.nanos) / 1_000_000
			say(ctx, "${entry.summary()}  -${agoMs}ms")
		}
		return entries.size
	}

	// ---- shared ----------------------------------------------------------------------------

	private fun status(ctx: Ctx): Int {
		say(ctx, "server: ${ServerAccess.address ?: ServerAccess.place.name.lowercase()}, master switch on ${MasterSwitch.mode.label}, features many servers forbid ${if (MasterSwitch.allowsRestricted) "allowed" else "off"}")
		say(ctx, "esp ${onOff(EntityEsp.enabled)}: targets ${EntityEsp.targets.joinToString { it.name.lowercase() }}, " +
			"tracers ${onOff(EntityEsp.tracers)}, labels ${onOff(EntityEsp.labels)}, walls ${onOff(EntityEsp.throughWalls)}, range ${EntityEsp.range}")
		say(ctx, "marks ${onOff(BlockMarks.enabled)}: ${BlockMarks.count}, frames hooked: ${WorldRender.frames}, entities drawn last frame: ${EntityEsp.lastDrawn}")
		say(ctx, "packet recorder ${onOff(PacketLog.enabled)}: include ${PacketFilter.include.ifEmpty { "all" }}, exclude ${PacketFilter.exclude.ifEmpty { "none" }}, " +
			"in chat ${names { it.log }}")
		say(ctx, "packet control ${onOff(PacketTap.control)}: drop ${names { it.treatment == Treatment.DROP }}, hold ${names { it.treatment == Treatment.HOLD }}, " +
			"delay ${names { it.treatment == Treatment.DELAY }}")
		say(ctx, "everything sent ${PacketDelay.outboundMs} ms later (${PacketDelay.heldOutbound} waiting), received ${PacketDelay.inboundMs} ms (${PacketDelay.heldInbound} waiting), ${PacketDelay.onHold} on hold")
		return 1
	}

	/**
	 * `<name>` flips the setting, `<name> true|false` sets it. Turning on a part of a [feature] turns
	 * on the feature too.
	 */
	private fun flag(name: String, property: KMutableProperty0<Boolean>, feature: Feature? = null): Node = literal(name)
		.executes { set(it, name, property, !property.get(), feature) }
		.then(argument("value", BoolArgumentType.bool()).executes {
			set(it, name, property, BoolArgumentType.getBool(it, "value"), feature)
		})

	private fun set(ctx: Ctx, name: String, property: KMutableProperty0<Boolean>, value: Boolean, feature: Feature?): Int {
		property.set(value)
		if (value) feature?.enabled?.set(true)
		say(ctx, "$name ${onOff(value)}")
		return if (value && feature != null) warnIfOffHere(ctx, feature) else 1
	}

	private fun warnIfOffHere(ctx: Ctx, feature: Feature): Int {
		if (feature.enabled.get() && !feature.allowed) {
			val why = if (MasterSwitch.mode == MasterSwitch.Mode.AUTO) "this server is not on your safelist" else "the master switch is on ${MasterSwitch.mode.label}"
			say(ctx, "${feature.name} stays off: $why (/wisp menu)")
		}
		return 1
	}

	private fun names(which: (PacketKind) -> Boolean): String = PacketKinds.all.filter(which).joinToString { it.commandName }.ifEmpty { "none" }

	private fun onOff(value: Boolean) = if (value) "on" else "off"

	private fun say(ctx: Ctx, text: String): Int {
		ctx.source.sendFeedback(Component.literal("[wisp] ").withStyle(ChatFormatting.LIGHT_PURPLE).append(Component.literal(text).withStyle(ChatFormatting.WHITE)))
		return 1
	}

	private fun fail(ctx: Ctx, text: String): Int {
		ctx.source.sendError(Component.literal("[wisp] $text"))
		return 0
	}
}
