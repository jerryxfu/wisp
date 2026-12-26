package net.jerryxf.wisp.client.health

import com.mojang.brigadier.tree.CommandNode
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.jerryxf.wisp.client.settings.ServerAccess
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientPacketListener
import net.minecraft.client.multiplayer.ServerData
import net.minecraft.commands.suggestions.SuggestionContext
import net.minecraft.network.Connection
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket
import net.minecraft.network.protocol.game.ClientboundCommandsPacket
import net.minecraft.network.protocol.game.ClientboundLoginPacket
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheRadiusPacket
import net.minecraft.network.protocol.game.ClientboundSetSimulationDistancePacket
import net.minecraft.network.protocol.game.ClientboundStartConfigurationPacket
import net.minecraft.resources.Identifier
import java.util.concurrent.ConcurrentHashMap

/**
 * What a server tells about itself to everyone who joins. It only reads what comes in and never asks
 * for anything, so the server cannot notice it. A server can leave things out or make them up.
 */
object ServerInfo {
	/** A plugin or mod on the server, and [from] what that shows. */
	data class Found(val name: String, val from: String)

	/** What came in on one connection. Written by the network thread. */
	private class Seen(val connection: Connection) {
		val channels: MutableSet<Identifier> = ConcurrentHashMap.newKeySet()

		@Volatile
		var login: ClientboundLoginPacket? = null

		@Volatile
		var viewDistance = 0

		@Volatile
		var simulationDistance = 0

		/** Whether it sent its commands. Until then, the game keeps those of the server before it. */
		@Volatile
		var commands = false
	}

	@Volatile
	private var latest: Seen? = null

	/** These are the server software and the game itself. Parts of Fabric API, such as `fabric-command-api-v2`, are also left out: the client adds a command of its own with that name. */
	private val notPlugins = setOf("minecraft", "brigadier", "bukkit", "spigot", "paper", "purpur", "folia", "bungeecord", "velocity", "fabric", "neoforge", "forge", "c")

	/** Where the name in the packets is not the name people know. */
	private val knownAs = mapOf("vv" to "ViaVersion", "voicechat" to "Simple Voice Chat")

	/** Every packet as it comes in, on the network thread. */
	fun onReceive(connection: Connection, packet: Packet<*>) {
		when (packet) {
			is ClientboundCustomPayloadPacket -> seen(connection).channels.add(packet.payload().type().id())
			is ClientboundLoginPacket -> seen(connection).let {
				it.viewDistance = packet.chunkRadius()
				it.simulationDistance = packet.simulationDistance()
				it.login = packet
			}
			is ClientboundSetChunkCacheRadiusPacket -> seen(connection).viewDistance = packet.radius
			is ClientboundSetSimulationDistancePacket -> seen(connection).simulationDistance = packet.simulationDistance()
			is ClientboundCommandsPacket -> seen(connection).commands = true
			// A proxy does this to move the player to another server on the same connection.
			is ClientboundStartConfigurationPacket -> latest = Seen(connection)
		}
	}

	private fun seen(connection: Connection): Seen = latest?.takeIf { it.connection === connection } ?: Seen(connection).also { latest = it }

	fun onLeaveWorld(left: Connection) {
		if (latest?.connection === left) latest = null
	}

	// What follows is for the client thread.

	private val listener: ClientPacketListener? get() = Minecraft.getInstance().connection
	private val here: Seen? get() = latest?.takeIf { it.connection === listener?.connection }

	val software: String? get() = listener?.serverBrand()?.let(::plain)?.ifEmpty { null }

	/** Only known after the server list asked for it, and not for the server a transfer went to. */
	val version: String? get() {
		val data = listener?.serverData ?: return null
		if (data.state() != ServerData.State.SUCCESSFUL && data.state() != ServerData.State.INCOMPATIBLE) return null
		return if (ServerAccess.parse(data.ip) == ServerAccess.address) plain(data.version.string) else null
	}

	val players: String? get() = listener?.let { "${it.listedOnlinePlayers.size} / ${here?.login?.maxPlayers() ?: "-"}" }
	val viewDistance: Int? get() = here?.viewDistance?.takeIf { it > 0 }
	val simulationDistance: Int? get() = here?.simulationDistance?.takeIf { it > 0 }
	val onlineMode: Boolean? get() = here?.login?.onlineMode()
	val secureChat: Boolean? get() = here?.login?.enforcesSecureChat()

	/** All commands of this server. The game only hands them out with the result of reading a command, so it reads an empty one. */
	val commands: CommandNode<SuggestionContext>? get() =
		listener?.takeIf { here?.commands == true }?.let { it.commandSuggestions().parse("", it.suggestionsProvider).parseResults().context.rootNode }

	/**
	 * Plugins and mods that give themselves away: by a command with their name in front, such as
	 * `essentials:home`, or by a channel for packets of their own.
	 */
	fun plugins(): List<Found> {
		if (listener == null) return emptyList()
		val commands = commands?.children.orEmpty().map { it.name }.filter { ':' in it }.groupBy({ it.substringBefore(':') }, { it.substringAfter(':') })
		// What it sent something on, and what it said it listens to.
		val channels = (here?.channels.orEmpty() + ClientPlayNetworking.getSendable()).groupBy { it.namespace }
		return (commands.keys + channels.keys).filter { it.lowercase() !in notPlugins && !it.startsWith("fabric-") }.map { id ->
			val from = commands[id]?.sorted()?.joinToString(", ") { "/$it" } ?: "channel ${channels.getValue(id).minOf { it.toString() }}"
			Found(knownAs[id] ?: id, from)
		}.sortedBy { it.name.lowercase() }
	}

	private fun plain(text: String): String = ChatFormatting.stripFormatting(text).orEmpty().trim()
}
