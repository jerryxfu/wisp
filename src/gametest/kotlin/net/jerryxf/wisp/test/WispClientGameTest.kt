package net.jerryxf.wisp.test

import com.mojang.blaze3d.platform.InputConstants
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.flight.ElytraHud
import net.jerryxf.wisp.client.health.ServerHealth
import net.jerryxf.wisp.client.health.ServerInfo
import net.jerryxf.wisp.client.menu.MenuAccess
import net.jerryxf.wisp.client.menu.SearchWords
import net.jerryxf.wisp.client.menu.WispScreen
import net.jerryxf.wisp.client.net.PacketAction
import net.jerryxf.wisp.client.net.PacketDelay
import net.jerryxf.wisp.client.net.PacketDescriber
import net.jerryxf.wisp.client.net.PacketFilter
import net.jerryxf.wisp.client.net.PacketKinds
import net.jerryxf.wisp.client.net.PacketLog
import net.jerryxf.wisp.client.net.PacketTap
import net.jerryxf.wisp.client.net.Treatment
import net.jerryxf.wisp.client.render.BlockMarks
import net.jerryxf.wisp.client.render.EntityEsp
import net.jerryxf.wisp.client.render.WorldRender
import net.jerryxf.wisp.client.settings.Features
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.MasterSwitch.Mode
import net.jerryxf.wisp.client.settings.ServerAccess
import net.jerryxf.wisp.client.settings.ServerAccess.Place
import net.jerryxf.wisp.client.settings.SettingsFile
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.navigation.FocusNavigationEvent
import net.minecraft.client.gui.navigation.ScreenDirection
import net.minecraft.client.gui.screens.PauseScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.commands.suggestions.SuggestionContext
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket
import net.minecraft.network.protocol.common.custom.DiscardedPayload
import net.minecraft.network.protocol.game.ClientboundStartConfigurationPacket
import net.minecraft.resources.Identifier
import java.net.ServerSocket
import java.nio.file.Files
import java.util.Properties

/**
 * End-to-end check against a real client, in a throwaway singleplayer world and on a local server.
 *
 * Run with `./gradlew runClientGameTest`. This code runs on its own thread; anything that touches
 * game state has to go through `runOnClient` / `computeOnClient`.
 */
class WispClientGameTest : FabricClientGameTest {
	override fun runTest(context: ClientGameTestContext) {
		if (!isSelected("menu")) return
		// The standard window is too low for everything that is clicked, with Baritone's strip in the menu.
		context.input.resizeWindow(854, 680)
		context.onClient {
			ServerAccess.replaceAll(emptyList())
			MasterSwitch.mode = Mode.AUTO
			PacketLog.enabled = true
			PacketTap.control = true
		}
		// Through Mod Menu, which finds Wisp's screen by itself. By name, because the test does not compile against it.
		val modMenu = Class.forName("com.terraformersmc.modmenu.ModMenu").getMethod("getConfigScreen", String::class.java, Screen::class.java)
		context.setScreen { modMenu.invoke(null, Wisp.MOD_ID, TitleScreen()) as Screen? }
		context.waitForScreen(WispScreen::class.java)
		context.waitTick()
		context.liveScreenshot("wisp-menu-title")
		// Also there without a server, with nothing filled in.
		context.click("Server")
		context.liveScreenshot("wisp-menu-server-nowhere")
		context.setScreen { TitleScreen() }

		// The same cases as in Shelf's search.test.ts.
		check(SearchWords("mac acb").marks("Macbeth.pptx") == listOf(0..2 to 0, 3..3 to 1)) { "a shared letter is not the earlier word's" }
		check(SearchWords("RÉSUMÉ").match(listOf("resume.docx")) && !SearchWords("labo docx").match(listOf("Labo 4.pdf"))) { "wrong match" }

		singleplayer(context)
		server(context)
		context.input.resizeWindow(854, 480)
		Wisp.logger.info("Wisp client gametest passed")
	}

	private fun singleplayer(context: ClientGameTestContext) {
		context.worldBuilder().create().use { world ->
			val connection = world.connection
			connection.waitForChunksRender()

			// --- packet tap: joining a world alone produces traffic in both directions ---------
			val seen = PacketLog.stats().map { it.first }
			check(seen.any { it.startsWith("clientbound/") }) { "no clientbound packets recorded: $seen" }
			check(seen.any { it.startsWith("serverbound/") }) { "no serverbound packets recorded: $seen" }
			check("clientbound/minecraft:login" in seen) { "play login packet missing: $seen" }
			val sample = PacketLog.tail(1).single()
			Wisp.logger.info("describe sample: {} {}", sample.summary(), PacketDescriber.describe(sample.packet))

			// --- world rendering ---------------------------------------------------------------
			world.server.runCommand("difficulty easy")
			world.server.runCommand("time set noon")
			world.server.runCommand("execute as @p at @s run summon minecraft:husk ^-2 ^ ^6 {NoAI:1b}")
			world.server.runCommand("execute as @p at @s run summon minecraft:cow ^2 ^ ^6 {NoAI:1b}")
			world.server.runCommand("execute as @p at @s run summon minecraft:item ^ ^1 ^4 {Item:{id:\"minecraft:diamond\"},PickupDelay:32767,NoGravity:1b}")
			context.waitTicks(20)

			context.onClient { client ->
				EntityEsp.enabled = true
				EntityEsp.tracers = true
				EntityEsp.labels = true
				EntityEsp.targets.addAll(EntityEsp.Target.entries)
				val feet = client.player!!.blockPosition()
				BlockMarks.toggle(feet.offset(0, -1, 3))
				BlockMarks.toggle(feet.offset(1, 0, 5))
			}
			val framesBefore = WorldRender.frames
			context.waitTicks(10)
			check(WorldRender.frames > framesBefore) { "frame hook is not firing" }
			check(EntityEsp.lastDrawn >= 3) { "expected husk, cow and item to be highlighted, got ${EntityEsp.lastDrawn}" }
			context.liveScreenshot("wisp-esp")

			// --- delay: packets are held, released in order, and the connection survives -------
			context.onClient {
				PacketLog.reset()
				PacketDelay.outboundMs = 250
				PacketDelay.inboundMs = 250
			}
			context.waitTicks(40)
			val delayed = PacketLog.tail(PacketLog.CAPACITY)
			check(delayed.any { it.action == PacketAction.DELAYED && it.id.startsWith("serverbound/") }) { "nothing outbound was delayed" }
			check(delayed.any { it.action == PacketAction.DELAYED && it.id.startsWith("clientbound/") }) { "nothing inbound was delayed" }
			check(context.fromClient { it.connection?.connection?.isConnected == true }) { "disconnected while delaying" }

			context.onClient {
				PacketDelay.outboundMs = 0
				PacketDelay.inboundMs = 0
			}
			context.waitTicks(20)
			check(PacketDelay.heldOutbound == 0 && PacketDelay.heldInbound == 0) { "queue did not drain" }
			check(context.fromClient { it.connection?.connection?.isConnected == true }) { "disconnected after delaying" }

			// The world still advances for the client once the delay is gone.
			val before = context.fromClient { it.level!!.gameTime }
			context.waitTicks(20)
			val after = context.fromClient { it.level!!.gameTime }
			check(after > before) { "client world time is stuck at $before" }

			// --- drop: a dropped packet type is logged as dropped and never reaches the client --
			context.onClient {
				PacketLog.reset()
				PacketKinds.find("received.set_time")!!.choose(Treatment.DROP)
			}
			world.server.runCommand("time set 1000")
			context.waitTicks(30)
			val timeEntries = PacketLog.tail(PacketLog.CAPACITY).filter { it.id == "clientbound/minecraft:set_time" }
			check(timeEntries.isNotEmpty() && timeEntries.all { it.action == PacketAction.DROPPED }) { "set_time was not dropped: ${timeEntries.map { it.summary() }}" }

			context.onClient {
				PacketKinds.find("received.set_time")!!.choose(Treatment.NORMAL)
				EntityEsp.enabled = false
				BlockMarks.clear()
			}
			menu(context)
		}
	}

	/** Uses the menu the way a player does: opens it with the key and clicks and types in it. */
	private fun menu(context: ClientGameTestContext) {
		check(context.fromClient { ServerAccess.place } == Place.SINGLEPLAYER) { "singleplayer not recognised" }

		context.input.pressKey(MenuAccess.key)
		context.waitForScreen(WispScreen::class.java)
		context.click("Extrasensory perception (ESP)")
		check(EntityEsp.enabled) { "clicking the switch did not turn entity boxes on" }
		context.liveScreenshot("wisp-menu-singleplayer")
		context.click("Expand")
		context.click("Glide")
		check(ElytraHud.mode == ElytraHud.Mode.GLIDE) { "clicking a mode did not choose it" }
		context.liveScreenshot("wisp-menu-modes")
		// The slider goes back to speed. A click in its middle is the middle step.
		context.click("Height or speed")
		check(ElytraHud.mode == ElytraHud.Mode.SPEED && ElytraHud.pace == 2) { "clicking the slider chose ${ElytraHud.mode}, ${ElytraHud.pace}" }
		context.input.pressKey(InputConstants.KEY_LEFT)
		context.input.pressKey(InputConstants.KEY_LEFT)
		context.waitTick()
		check(ElytraHud.pace == 0 && ElytraHud.paceName == "Height") { "the arrow keys should move the slider: ${ElytraHud.pace}" }
		context.liveScreenshot("wisp-menu-modes-height")
		context.click("Collapse")
		context.input.setCursorPos(427.0, 400.0) // over the list
		context.input.scroll(-20.0)
		context.waitTicks(2)
		context.click("Expand", index = 7)

		// Text is applied on Enter, not while typing.
		context.input.setCursorPos(427.0, 400.0) // over the list
		context.input.scroll(-5.0) // not to the end, where the features after this one are
		context.waitTicks(2)
		context.liveScreenshot("wisp-menu-recorder")
		context.click("Only record these")
		context.input.typeChars("Set_Time, sound")
		context.waitTick()
		check(PacketFilter.include.isEmpty()) { "a half-typed name was applied: ${PacketFilter.include}" }
		context.input.pressKey(InputConstants.KEY_RETURN)
		context.waitTick()
		check(PacketFilter.include == listOf("set_time", "sound")) { "typed names were not applied: ${PacketFilter.include}" }

		// Every word has to match, and what matches in a folded feature unfolds it.
		context.click("Collapse all")
		check(context.count("Expand") == Features.all.count { it.options.isNotEmpty() }) { "collapse all left something open" }
		context.click("Search")
		context.input.typeChars("esp walls dropped")
		context.waitTick()
		check(context.count("Collapse") == 1 && context.count("Expand") == 0) { "the search should leave only ESP, unfolded" }
		context.liveScreenshot("wisp-menu-search")
		context.click("Collapse")
		check(context.count("Expand") == 1) { "a feature unfolded by the search cannot be folded" }
		context.onClient { client ->
			val screen = client.gui.screen()!!
			val box = screen.children().filterIsInstance<EditBox>().first()
			screen.clearFocus()
			box.nextFocusPath(FocusNavigationEvent.ArrowNavigation(ScreenDirection.UP))
			screen.focused = box
			check(box.capturesInput()) { "a text box needs Enter first after the arrow keys" }
		}
		context.click("Search")
		context.input.pressKey(InputConstants.KEY_BACKSPACE)
		context.waitTick()
		val typed = context.fromClient { it.gui.screen()!!.children().filterIsInstance<EditBox>().first().value }
		// Without the last word it is also Storage ESP.
		check(context.count("Collapse") == 2) { "typing on should unfold it again: \"$typed\" leaves ${context.count("Collapse")} unfolded and ${context.count("Expand")} folded" }
		context.setScreen { WispScreen(null) }
		context.click("Expand all")
		check(context.count("Collapse") == Features.all.count { it.options.isNotEmpty() }) { "expand all left something closed" }
		context.input.resizeWindow(1600, 1000)
		context.waitTicks(3)
		context.liveScreenshot("wisp-menu-large")
		context.input.resizeWindow(854, 680)
		context.waitTicks(3)

		// Everything survives being written and read back.
		context.onClient { EntityEsp.range = 96 }
		context.waitTicks(25)
		check("set_time" in Files.readString(SettingsFile.path)) { "settings were not saved" }
		context.onClient {
			PacketFilter.clear()
			ElytraHud.pace = 4
			EntityEsp.enabled = false
			EntityEsp.range = 8
			EntityEsp.targets.clear()
			SettingsFile.load()
		}
		check(EntityEsp.enabled && EntityEsp.range == 96 && EntityEsp.targets.size == EntityEsp.Target.entries.size && PacketFilter.include.size == 2 && ElytraHud.pace == 0) { "settings did not load back" }

		// Files from 1.0.0, where height was a mode of its own.
		val now = Files.readString(SettingsFile.path)
		for ((old, expected) in listOf("height" to 0, "speed" to 1)) context.onClient {
			ElytraHud.pace = 4
			Files.writeString(SettingsFile.path, """{"features":{"elytra_guide":{"mode":"$old"}}}""")
			SettingsFile.load()
			check(ElytraHud.mode == ElytraHud.Mode.SPEED && ElytraHud.pace == expected) { "$old became ${ElytraHud.mode}, ${ElytraHud.pace}" }
		}
		context.onClient {
			Files.writeString(SettingsFile.path, now)
			SettingsFile.load()
		}

		// A damaged file is kept aside and changes nothing.
		context.onClient {
			Files.writeString(SettingsFile.path, "{ \"features\": ")
			SettingsFile.load()
		}
		check(Files.exists(SettingsFile.path.resolveSibling("wisp.json.broken")) && EntityEsp.range == 96) { "a damaged settings file was not set aside" }

		// Resetting asks first. The safelist is not a setting.
		context.onClient {
			ServerAccess.allow("example.net")
			ElytraHud.numbers = false
			PacketDelay.outboundMs = 100
			MasterSwitch.mode = Mode.SAFE_ONLY
		}
		context.setScreen { WispScreen(null) }
		context.click("Reset settings")
		check(!ElytraHud.numbers && context.count("Are you sure?") == 1) { "it should ask before it resets" }
		context.liveScreenshot("wisp-menu-reset")
		context.click("Are you sure?")
		check(ElytraHud.numbers && EntityEsp.range == 128 && !EntityEsp.enabled && ElytraHud.pace == 3) { "the page was not reset" }
		check(PacketDelay.outboundMs == 100 && MasterSwitch.mode == Mode.SAFE_ONLY) { "it reset more than its page" }
		context.click("Reset Wisp")
		context.click("Are you sure?")
		check(PacketDelay.outboundMs == 0 && MasterSwitch.mode == Mode.AUTO && ServerAccess.servers == listOf("example.net")) { "resetting everything: ${PacketDelay.outboundMs}, ${MasterSwitch.mode}, ${ServerAccess.servers}" }
		context.onClient {
			ServerAccess.remove("example.net")
			Files.writeString(SettingsFile.path, now)
			SettingsFile.load()
		}

		context.onClient { PacketFilter.clear() }
		context.setScreen { PauseScreen(true) }
		context.waitTick()
		check(PacketFilter.include.isEmpty()) { "closing the menu brought back old text: ${PacketFilter.include}" }
		context.liveScreenshot("wisp-pause")
		context.click("Wisp")
		context.waitForScreen(WispScreen::class.java)
		context.setScreen { null }

		context.onClient { it.player!!.connection.sendCommand("wisp menu") }
		context.waitForScreen(WispScreen::class.java)
		context.setScreen { null }
	}

	/** On a server nothing that needs permission runs until the server is on the list. */
	private fun server(context: ClientGameTestContext) {
		val properties = Properties()
		properties.setProperty("accepts-transfers", "true")
		properties.setProperty("max-players", "5")
		// Not the default port: another server on this computer may have it, and the client would join that one.
		properties.setProperty("server-port", ServerSocket(0).use { it.localPort }.toString())
		context.worldBuilder().createServer(properties).use { server ->
			server.connect().use { connection ->
				connection.waitForChunksRender()
				server.runCommand("execute as @p at @s run summon minecraft:cow ^2 ^ ^6 {NoAI:1b}")
				context.onClient {
					EntityEsp.enabled = true
					PacketKinds.find("received.set_time")!!.choose(Treatment.DROP)
				}

				val address = context.fromClient { ServerAccess.address }
				check(address != null && address.startsWith("localhost")) { "wrong address: $address" }
				check(context.fromClient { ServerAccess.place } == Place.UNLISTED) { "server should not be on the list" }
				context.checkRestricted(server, running = false)

				context.input.pressKey(MenuAccess.key)
				context.waitForScreen(WispScreen::class.java)
				context.waitTick()
				context.liveScreenshot("wisp-menu-unlisted")
				context.click("Add to safelist")
				check(context.fromClient { ServerAccess.servers } == listOf(address)) { "the button did not list the server" }
				serverPage(context)
				context.setScreen { null }
				context.checkRestricted(server, running = true)

				// The master switch, on a server that is on the list.
				context.input.pressKey(MenuAccess.key)
				context.waitForScreen(WispScreen::class.java)
				context.click("Safe only")
				context.checkRestricted(server, running = false)
				context.liveScreenshot("wisp-menu-safe-only")
				context.click("All off")
				context.onClient { PacketLog.reset() }
				context.waitTicks(10)
				check(PacketLog.tail(1).isEmpty() && EntityEsp.lastDrawn == 0) { "something still runs with everything off" }

				// And off the list, where only "All on" lets everything run.
				context.click("Remove from safelist")
				context.click("Auto")
				context.checkRestricted(server, running = false)
				context.click("All on")
				context.checkRestricted(server, running = true)
				context.liveScreenshot("wisp-menu-all-on")
				check("\"mode\": \"auto\"" in Files.readString(SettingsFile.path)) { "all on should not be saved" }
				context.setScreen { null }

				context.onClient { ServerAccess.allow(address) }

				// Servers behind a proxy send players back to configuration on the same connection.
				context.onClient { ServerAccess.onEnterWorld(it.connection!!.connection, isRealm = false) }
				check(context.fromClient { ServerAccess.place } == Place.LISTED) { "re-entering forgot the server" }

				// Transferred to the same server under a name that is not on the list.
				val port = address.substringAfter(':', "25565")
				server.runCommand("transfer 127.0.0.1 $port @a")
				context.waitFor({ ServerAccess.address?.startsWith("127.0.0.1") == true && it.level != null }, 200)
				connection.waitForChunksRender()
				check(context.fromClient { ServerAccess.place } == Place.UNLISTED) { "a transfer kept the permission" }
				check(MasterSwitch.mode == Mode.AUTO) { "all on survived a transfer" }
				check(context.fromClient { it.currentServer?.ip } == address) { "vanilla now tracks transfers, ServerAccess may be simplified" }
				context.checkRestricted(server, running = false)
			}
		}
		check(context.fromClient { ServerAccess.place } == Place.NOWHERE && !MasterSwitch.allowsRestricted) { "still allowed after leaving" }
	}

	/** The server page, open in the menu, on a server that is on the safelist. */
	private fun serverPage(context: ClientGameTestContext) {
		context.click("Server")
		context.waitTicks(60)
		context.onClient {
			check(ServerInfo.players == "1 / 5" && ServerInfo.software != null) { "players ${ServerInfo.players}, software ${ServerInfo.software}" }
			check((ServerInfo.viewDistance ?: 0) > 1 && (ServerInfo.simulationDistance ?: 0) > 1 && ServerInfo.onlineMode != null) { "the join packet was not read" }
			check(ServerHealth.speedText.first != "-" && ServerHealth.pingText.first.endsWith(" ms")) { "${ServerHealth.speedText}, ${ServerHealth.pingText}" }
		}
		// Plugins only give themselves away on servers that have them, so these are made up.
		context.onClient {
			val connection = it.connection!!
			for (command in listOf("essentials:home", "essentials:tpa", "bukkit:plugins")) ServerInfo.commands!!.addChild(LiteralArgumentBuilder.literal<SuggestionContext>(command).build())
			ServerInfo.onReceive(connection.connection, ClientboundCustomPayloadPacket(DiscardedPayload(Identifier.parse("voicechat:state"))))
		}
		context.waitTicks(2)
		context.onClient {
			val found = ServerInfo.plugins().associate { plugin -> plugin.name to plugin.from }
			check(found["essentials"] == "/home, /tpa" && found["Simple Voice Chat"] == "channel voicechat:state" && found.size == 2) { "found $found" }
		}
		context.liveScreenshot("wisp-menu-server")
		context.click("Expand")
		context.liveScreenshot("wisp-menu-server-plugins")
		context.click("Collapse")

		// The feature is off, but the page still shows how the server is doing.
		context.onClient { ServerHealth.enabled = false }
		context.waitTicks(60)
		check(context.fromClient { ServerHealth.speedText.first } != "-") { "the page needs the feature to be on" }
		context.click("Features")
		context.waitTicks(2)
		check(context.fromClient { ServerHealth.speedText.first } == "-") { "it still watches the server after the page was left" }
		context.onClient { ServerHealth.enabled = true }

		// A proxy moves the player to another server. The game keeps the commands until that one sends its own, but they say nothing about it.
		context.onClient {
			ServerInfo.onReceive(it.connection!!.connection, ClientboundStartConfigurationPacket.INSTANCE)
			check(ServerInfo.plugins().isEmpty()) { "plugins of the server before: ${ServerInfo.plugins()}" }
		}
	}

	/** Both kinds of restricted feature, with their switches on. */
	private fun ClientGameTestContext.checkRestricted(server: TestServerContext, running: Boolean) {
		onClient { PacketLog.reset() }
		server.runCommand("time set 1000")
		waitTicks(30)
		check((EntityEsp.lastDrawn > 0) == running) { "entity boxes: ${EntityEsp.lastDrawn} drawn, expected running = $running" }
		val time = PacketLog.tail(PacketLog.CAPACITY).filter { it.id == "clientbound/minecraft:set_time" }
		val expected = if (running) PacketAction.DROPPED else PacketAction.PASSED
		check(time.isNotEmpty() && time.all { it.action == expected }) { "set_time: ${time.map { it.summary() }}, expected $expected" }
	}
}
