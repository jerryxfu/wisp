package net.jerryxf.wisp.client.health

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.health.HealthMeter.State
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.hud.HudLayout
import net.jerryxf.wisp.client.hud.HudPart
import net.jerryxf.wisp.client.hud.lineUp
import net.jerryxf.wisp.client.hud.sign
import net.jerryxf.wisp.client.menu.Colors
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.CommonPacketTypes
import net.minecraft.network.protocol.game.ClientboundSetTimePacket
import net.minecraft.network.protocol.game.GamePacketTypes
import net.minecraft.network.protocol.ping.ClientboundPongResponsePacket
import net.minecraft.network.protocol.ping.ServerboundPingRequestPacket
import net.minecraft.util.Util
import java.util.Locale
import kotlin.math.max

/**
 * Ticks per second and ping in the corner of the screen, and a sign when the server hangs or the
 * connection is gone.
 *
 * It sends one packet per second, the ping that the game itself sends while its own ping chart is open.
 */
object ServerHealth {
	var enabled = true
	var line = true
	var signs = true

	private val meter = HealthMeter()

	/** Whether it is watching a server right now. */
	private var active = false
	private var paused = false
	private var ticks = 0

	var state = State.FINE
		private set

	/** Null when the server's clock does not say. */
	var tps: Double? = null
		private set

	/** What it should be. Only `/tick rate` changes that. */
	private var goal = 20.0
	private var frozen = false

	/** In milliseconds. */
	val ping: Int? get() = meter.ping

	/** Seconds of the silence that is going on, or of the last one. */
	var silence = 0.0
		private set

	/** Ticks left to say how long the silence was, after it is over. */
	private var backTicks = 0

	/** What servers and their plugins send from other threads too, even while the server is stuck. */
	private val notFromTicks = setOf(
		CommonPacketTypes.CLIENTBOUND_KEEP_ALIVE, CommonPacketTypes.CLIENTBOUND_PING, CommonPacketTypes.CLIENTBOUND_CUSTOM_PAYLOAD,
		GamePacketTypes.CLIENTBOUND_SYSTEM_CHAT, GamePacketTypes.CLIENTBOUND_PLAYER_CHAT, GamePacketTypes.CLIENTBOUND_DISGUISED_CHAT,
		GamePacketTypes.CLIENTBOUND_TAB_LIST, GamePacketTypes.CLIENTBOUND_PLAYER_INFO_UPDATE, GamePacketTypes.CLIENTBOUND_PLAYER_INFO_REMOVE,
		GamePacketTypes.CLIENTBOUND_COMMAND_SUGGESTIONS,
	)

	val linePart = HudPart(
		"server_line", "TPS and ping", isOn = { enabled && line },
		size = { Minecraft.getInstance().font.let { it.width("20.0 TPS") + GAP + it.width("999 ms") } to 8 },
		// The corner itself is for the coordinates, which other mods show there.
		home = { _, _, _, _ -> 159 to 4 },
		sample = { graphics, part -> drawLine(graphics, Minecraft.getInstance().font, part, "20.0 TPS", Colors.TEXT, "34 ms", Colors.TEXT) },
	)

	val signPart = HudPart(
		"server_sign", "Server signs", isOn = { enabled && signs },
		size = { Minecraft.getInstance().font.width("NO CONNECTION 10 s") + 11 to 15 },
		// Under the first boss bar.
		home = { screenWidth, _, width, _ -> screenWidth / 2 - width / 2 to 36 },
		sample = { graphics, part ->
			sign(graphics, Minecraft.getInstance().font, "SERVER HANGS 3 s", part.left() + part.width() / 2, part.top(), Colors.RED_DARK, Colors.RED)
		},
	)

	fun register() {
		ClientTickEvents.END_CLIENT_TICK.register(::tick)
		HudElementRegistry.addLast(Wisp.id("server_health"), GuardedElement("Server health") { graphics, _ ->
			if (active && !HudLayout.isOpen) draw(graphics, Minecraft.getInstance())
		})
	}

	/**
	 * Every packet as it comes in, on the network thread. That is before Wisp drops or delays it, so
	 * that Wisp's own doing does not look like the server's. [heldMs] is how long it will be delayed.
	 */
	fun onReceive(packet: Packet<*>, heldMs: Int) {
		if (!enabled) return
		val now = now()
		when (packet) {
			is ClientboundPongResponsePacket -> meter.pong(now, now - (Util.getMillis() - packet.time()) / 1000.0, heldMs)
			is ClientboundSetTimePacket -> meter.clock(now, packet.gameTime())
			else -> if (packet.type() !in notFromTicks) meter.sign(now)
		}
	}

	private fun tick(minecraft: Minecraft) {
		val now = now()
		val connection = minecraft.connection
		val level = minecraft.level
		val watching = enabled && MasterSwitch.allowsSafe && connection != null && level != null && minecraft.player != null
		// Pausing stops a singleplayer world, and that is not a problem to report.
		val resuming = paused && !minecraft.isPaused
		paused = minecraft.isPaused
		if (watching && (!active || resuming)) {
			meter.start(now)
			state = State.FINE
			tps = null
			backTicks = 0
			ticks = 0
		}
		active = watching
		if (!watching || paused) return

		if (ticks++ % 20 == 0) connection.send(ServerboundPingRequestPacket(Util.getMillis()))

		goal = level.tickRateManager().tickrate().toDouble()
		frozen = level.tickRateManager().isFrozen
		if (frozen) meter.forgetClock()

		if (backTicks > 0) backTicks--
		val before = state
		state = meter.state(now)
		if (state != State.FINE) {
			silence = meter.silence(now)
		} else if (before != State.FINE) {
			backTicks = BACK_TICKS
		}
		tps = if (state == State.HANGING) 0.0 else if (state == State.FINE) meter.tps(now, goal) else null
	}

	private fun draw(graphics: GuiGraphicsExtractor, minecraft: Minecraft) {
		val font = minecraft.font
		// The debug screen covers where the line is at first.
		if (line && !minecraft.debugOverlay.showDebugScreen()) drawLine(graphics, font)
		if (!signs || paused) return
		val part = signPart.place(graphics.guiWidth(), graphics.guiHeight())
		val x = part.left() + part.width() / 2
		val text = when (state) {
			State.HANGING -> "SERVER HANGS"
			State.LOST -> "NO CONNECTION"
			State.SILENT -> "NO ANSWER"
			State.FINE -> {
				if (backTicks > 0) sign(graphics, font, "BACK AFTER ${decimal(silence)} s", x, part.top(), Colors.GREEN_DARK, Colors.GREEN)
				return
			}
		}
		val hangs = state == State.HANGING
		sign(graphics, font, "$text ${silence.toInt()} s", x, part.top(), if (hangs) Colors.RED_DARK else Colors.ORANGE_DARK, if (hangs) Colors.RED else Colors.ORANGE)
	}

	private fun drawLine(graphics: GuiGraphicsExtractor, font: Font) {
		val tps = tps
		val speed = when {
			frozen -> "Frozen"
			tps == null -> "- TPS"
			else -> "${decimal(tps)} TPS"
		}
		val color = if (frozen || tps == null) Colors.GRAY_LIGHT else tpsColor(tps / goal)
		val answered = ping.takeIf { state != State.LOST && state != State.SILENT }
		drawLine(graphics, font, linePart.place(graphics.guiWidth(), graphics.guiHeight()), speed, color, "${answered ?: "-"} ms", pingColor(answered))
	}

	private fun drawLine(graphics: GuiGraphicsExtractor, font: Font, part: ScreenRectangle, speed: String, speedColor: Int, delay: String, delayColor: Int) {
		// Always as wide, or the ping would jump when the ticks go below 10.
		val first = max(font.width("20.0 TPS"), font.width(speed)) + GAP
		val left = part.lineUp(first + font.width(delay), graphics.guiWidth())
		graphics.text(font, speed, left, part.top(), speedColor)
		graphics.text(font, delay, left + first, part.top(), delayColor)
	}

	/** [part] is how much of the speed it should have. */
	private fun tpsColor(part: Double): Int = when {
		part >= 0.9 -> Colors.TEXT
		part >= 0.75 -> Colors.YELLOW_VIVID
		part >= 0.5 -> Colors.ORANGE_VIVID
		else -> Colors.RED_VIVID
	}

	private fun pingColor(ping: Int?): Int = when {
		ping == null -> if (state == State.FINE) Colors.GRAY_LIGHT else Colors.ORANGE_VIVID
		ping >= 400 -> Colors.ORANGE_VIVID
		ping >= 200 -> Colors.YELLOW_VIVID
		else -> Colors.TEXT
	}

	private fun decimal(number: Double): String = String.format(Locale.ROOT, "%.1f", number)

	private fun now(): Double = System.nanoTime() / 1e9

	/** Between the ticks and the ping. */
	private const val GAP = 8
	private const val BACK_TICKS = 80
}
