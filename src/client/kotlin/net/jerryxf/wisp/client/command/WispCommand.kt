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
import net.jerryxf.wisp.client.menu.MenuAccess
import net.jerryxf.wisp.client.net.PacketDelay
import net.jerryxf.wisp.client.net.PacketDescriber
import net.jerryxf.wisp.client.net.PacketFilter
import net.jerryxf.wisp.client.net.PacketLog
import net.jerryxf.wisp.client.net.PacketTap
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
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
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
			.then(
				literal("range").then(
					argument("blocks", IntegerArgumentType.integer(1, EntityEsp.MAX_RANGE)).executes {
						EntityEsp.range = IntegerArgumentType.getInteger(it, "blocks")
						say(it, "esp range = ${EntityEsp.range}")
					}
				)
			)

		// /wisp esp target players|hostile|passive|items toggles one category.
		val target = literal("target")
		for (kind in EntityEsp.Target.entries) {
			target.then(
				literal(kind.name.lowercase()).executes {
					if (!EntityEsp.targets.remove(kind)) EntityEsp.targets.add(kind)
					say(it, "esp targets = ${EntityEsp.targets.joinToString { t -> t.name.lowercase() }}")
				}
			)
		}
		return node.then(target)
	}

	private fun mark(): Node = literal("mark")
		.executes { ctx ->
			val hit = ctx.source.client.hitResult
			if (hit !is BlockHitResult || hit.type == HitResult.Type.MISS) {
				return@executes fail(ctx, "look at a block first")
			}
			val pos = hit.blockPos
			val added = BlockMarks.toggle(pos)
			if (added) BlockMarks.enabled = true
			say(ctx, "${if (added) "marked" else "unmarked"} ${pos.toShortString()} (${BlockMarks.count} total)")
		}
		.then(literal("clear").executes { say(it, "cleared ${BlockMarks.clear()} marks") })
		.then(flag("walls", BlockMarks::throughWalls))

	// ---- network ---------------------------------------------------------------------------

	private fun packets(): Node = literal("packets")
		.executes { status(it) }
		.then(flag("record", PacketLog::enabled))
		.then(flag("log", PacketLog::toFile, Features.packetLog))
		.then(flag("chat", PacketLog::toChat, Features.packetLog))
		.then(flag("control", PacketTap::control, Features.packetControl))
		.then(pattern("include", PacketFilter.include))
		.then(pattern("exclude", PacketFilter.exclude))
		.then(pattern("drop", PacketFilter.drop, Features.packetControl))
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

	/**
	 * `<name> <text>` adds or removes a substring pattern; suggestions are the packet ids recorded so
	 * far. Adding one switches on the [feature] it is for.
	 */
	private fun pattern(name: String, list: MutableList<String>, feature: Feature = Features.packetLog): Node = literal(name).then(
		argument("text", StringArgumentType.greedyString())
			.suggests { _, builder -> SharedSuggestionProvider.suggest(PacketLog.knownIds(), builder) }
			.executes {
				val text = StringArgumentType.getString(it, "text").trim().lowercase()
				val added = if (list.remove(text)) false else list.add(text)
				if (added) feature.enabled.set(true)
				say(it, "$name ${if (added) "+" else "-"} \"$text\" → ${list.ifEmpty { "none" }}")
				warnIfOffHere(it, feature)
			}
	)

	private fun tail(ctx: Ctx, count: Int): Int {
		val entries = PacketLog.tail(count)
		if (entries.isEmpty()) {
			return fail(ctx, if (PacketLog.enabled) "nothing recorded yet" else "the packet log is off, turn it on with /wisp packets record")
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
		say(ctx, "packet log ${onOff(PacketLog.enabled)}: file ${onOff(PacketLog.toFile)}, chat ${onOff(PacketLog.toChat)}, " +
			"include ${PacketFilter.include.ifEmpty { "all" }}, exclude ${PacketFilter.exclude.ifEmpty { "none" }}")
		say(ctx, "packet control ${onOff(PacketTap.control)}: drop ${PacketFilter.drop.ifEmpty { "none" }}, delay out ${PacketDelay.outboundMs} ms (${PacketDelay.heldOutbound} held), in ${PacketDelay.inboundMs} ms (${PacketDelay.heldInbound} held)")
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
			val why = if (MasterSwitch.mode == MasterSwitch.Mode.AUTO) "this server is not on your list" else "the master switch is on ${MasterSwitch.mode.label}"
			say(ctx, "${feature.name} stays off: $why (/wisp menu)")
		}
		return 1
	}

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
