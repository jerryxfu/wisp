package net.jerryxf.wisp.test

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext
import net.fabricmc.loader.api.FabricLoader
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.baritone.Baritone
import net.jerryxf.wisp.client.menu.MenuAccess
import net.jerryxf.wisp.client.menu.WispScreen
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.SettingsFile
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Blocks
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/** Two widgets are called "Baritone": the switch in the strip, and the button that opens the page. */
private const val SWITCH = 0
private const val PAGE = 1

/**
 * The page with Baritone's settings and the switch for it, with the real Baritone. It compares with Baritone's own file and
 * `#set` command, and does not use its classes: with `-Pbaritone=none` they are not there, and then
 * the page should not be either.
 */
class BaritoneGameTest : FabricClientGameTest {
	private val isLoaded = FabricLoader.getInstance().isModLoaded("baritone")

	override fun runTest(context: ClientGameTestContext) {
		// Whichever test runs, since it is there in all of them.
		if (isLoaded) context.exitWithoutWaiting()
		if (!isSelected("baritone")) return
		// The standard window is too low to have both settings that are searched for in view.
		context.input.resizeWindow(854, 640)
		context.worldBuilder().create().use { world ->
			world.connection.waitForChunksRender()
			context.input.pressKey(MenuAccess.key)
			context.waitForScreen(WispScreen::class.java)
			if (isLoaded) {
				page(context)
				switch(context, world.server)
			} else {
				check(context.count("Baritone") == 0 && context.count("Server") == 1) { "Baritone is in the menu without being there" }
			}
			context.setScreen { null }
			// Leaving cancels everything, which Baritone does not allow every task to survive.
			context.onClient { Baritone.enabled = false }
		}
		context.onClient { Baritone.enabled = true }
		context.input.resizeWindow(854, 480)
		Wisp.logger.info("Baritone page gametest passed, Baritone loaded: {}", isLoaded)
	}
}

/**
 * Baritone 1.20.0 leaves threads running that keep the game from closing, until Minecraft's watchdog
 * calls it a crash after 15 seconds. Later builds do not. A failed test has ended the game by itself
 * before the game's thread ends.
 */
private fun ClientGameTestContext.exitWithoutWaiting() {
	val game = fromClient { Thread.currentThread() }
	thread(isDaemon = true, name = "Wisp test exit") {
		game.join()
		exitProcess(0)
	}
}

private fun page(context: ClientGameTestContext) {
	val groups = context.fromClient { Baritone.groups }
	Wisp.logger.info("Baritone groups: {}", groups.map { "${it.name} ${it.settings.size}" })
	val names = groups.flatMap { group -> group.settings.map { it.option.key } }
	check(names.size > 200 && names.distinct().size == names.size) { "settings missing or twice: $names" }
	check(groups.none { it.name == "Other" }) { "settings without a group: ${groups.last().settings.map { it.option.key }}" }
	check(groups.sumOf { it.changed } == 0) { "a fresh Baritone has changed settings" }

	// --- the most used ones are unfolded, a change is saved and marked ----------------------------
	context.click("Baritone", PAGE)
	check(context.count("Collapse") == 1 && context.count("Expand") == groups.size - 1) { "only the most used should be unfolded" }
	context.click("Break blocks")
	context.waitTicks(2)
	check("allowBreak false" in saved(context)) { "a switch was not saved: ${saved(context)}" }
	check(context.count("Reset") == 1) { "a changed setting has no button to put it back" }
	context.liveScreenshot("wisp-baritone")
	context.input.setCursorPos(427.0, 400.0) // over the list
	context.input.scroll(-100.0)
	context.waitTicks(2)
	context.liveScreenshot("wisp-baritone-groups")
	context.input.setCursorPos(427.0, 400.0)
	context.input.scroll(100.0)
	context.waitTicks(2)

	// --- commands and the page agree, also while it is open ---------------------------------------
	context.command("#set allowPlace false")
	check(context.count("Reset") == 2) { "a command does not show on the page" }
	context.click("Reset", index = 1)
	context.waitTicks(2)
	check("allowPlace" !in saved(context) && "allowBreak false" in saved(context)) { "reset: ${saved(context)}" }
	context.click("Reset")

	// --- a slider and a typed number --------------------------------------------------------------
	context.search("max fall")
	check(context.count("Max fall height") == 0 && context.count("3 blocks") == 1 && context.count("maxFallHeightBucket") == 1) { "wrong search result" }
	context.liveScreenshot("wisp-baritone-search")
	context.command("#set maxFallHeightNoWater 7")
	check(context.count("7 blocks") == 1) { "the slider does not follow a command" }
	context.click("7 blocks")
	context.waitTicks(2)
	check(context.count("7 blocks") == 0 && "maxFallHeightNoWater 1" in saved(context)) { "the slider was not saved: ${saved(context)}" }
	context.click("Reset")
	check(context.count("3 blocks") == 1) { "the slider does not follow a reset" }

	context.type("maxFallHeightBucket", "abc")
	context.liveScreenshot("wisp-baritone-refused")
	check("maxFallHeightBucket" !in saved(context)) { "nonsense was saved: ${saved(context)}" }
	context.type("maxFallHeightBucket", "30")
	check("maxFallHeightBucket 30" in saved(context)) { "a number was not saved: ${saved(context)}" }
	context.type("maxFallHeightBucket", "20")
	check("maxFallHeightBucket" !in saved(context)) { "the default counts as a change: ${saved(context)}" }

	// --- the other kinds: a list, a choice, a color -----------------------------------------------
	context.search("blockstoavoid")
	context.type("blocksToAvoid", "stone, dirt")
	check("blocksToAvoid stone,dirt" in saved(context)) { "a list was not saved: ${saved(context)}" }
	context.command("#set load")
	check(context.fromClient { Baritone.groups.sumOf { it.changed } } == 1) { "Baritone cannot read back what was saved: ${saved(context)}" }
	context.type("blocksToAvoid", "")
	check("blocksToAvoid stone,dirt" in saved(context)) { "an empty list cannot be saved: ${saved(context)}" }
	context.click("Reset")
	context.search("schematic mirror")
	context.click("None")
	context.waitTicks(2)
	check("buildSchematicMirror LEFT_RIGHT" in saved(context)) { "a choice was not saved: ${saved(context)}" }
	context.click("Reset")
	context.search("color goal")
	context.type("colorGoalBox", "171, 205, 239")
	check("colorGoalBox 171,205,239" in saved(context)) { "a color was not saved: ${saved(context)}" }
	context.liveScreenshot("wisp-baritone-colors")

	// --- it survives closing, and a large window --------------------------------------------------
	context.setScreen { null }
	context.command("#set reset colorGoalBox")
	context.setScreen { WispScreen(null) }
	context.click("Baritone", PAGE)
	check(context.fromClient { Baritone.groups.sumOf { it.changed } } == 0) { "something is still changed: ${saved(context)}" }
	context.search("durationms")
	context.liveScreenshot("wisp-baritone-long-name")
	context.input.resizeWindow(1600, 1000)
	context.waitTicks(3)
	context.search("")
	// The most used settings are unfolded from the start, so the button folds those first.
	context.click("Collapse all")
	check(context.count("Expand") == groups.size) { "collapse all left something open" }
	context.click("Expand all")
	check(context.count("Collapse") == groups.size) { "expand all left something closed" }
	context.liveScreenshot("wisp-baritone-large")
	context.input.resizeWindow(854, 640)
	context.waitTicks(3)
}

/** Baritone's own switch, with a Baritone that is really walking and mining. */
private fun switch(context: ClientGameTestContext, server: TestServerContext) {
	context.setScreen { null }
	context.command("#goto ~200 ~ ~")
	context.waitFor({ it.player!!.deltaMovement.horizontalDistance() > 0.1 }, 200)
	context.setScreen { WispScreen(null) }
	context.setScreen { null }
	check(context.walked() > 3) { "opening the menu alone already stops Baritone, so this test proves nothing" }

	context.flip()
	check(!Baritone.enabled) { "the switch does not work" }
	context.waitTicks(40) // to finish a jump
	check(context.walked() < 0.1) { "still walking after switching off" }
	context.command("#goto ~200 ~ ~")
	check(context.walked() < 0.1) { "a command made it walk while switched off" }
	context.liveScreenshot("wisp-baritone-off-command")
	context.setScreen { WispScreen(null) }
	context.waitTicks(25)
	context.liveScreenshot("wisp-baritone-off")
	check("\"baritone\": false" in Files.readString(SettingsFile.path)) { "the switch was not saved" }

	// Not the master switch either.
	context.click("All off")
	context.click("Baritone", SWITCH)
	context.setScreen { null }
	check(context.walked() < 0.1) { "it went on with an old task when switched on" }
	context.command("#goto ~200 ~ ~")
	context.waitFor({ it.player!!.deltaMovement.horizontalDistance() > 0.1 }, 200)
	check(context.walked() > 3) { "it does not walk after switching on" }
	context.onClient { MasterSwitch.mode = MasterSwitch.Mode.AUTO }
	context.command("#cancel")

	// By hand a log takes three seconds.
	val logs = context.fromClient { client -> client.player!!.blockPosition().let { feet -> BlockPos.betweenClosedStream(feet.offset(4, 0, -1), feet.offset(4, 1, 1)).map { it.immutable() }.toList() } }
	val left = { context.fromClient { client -> logs.count { client.level!!.getBlockState(it).`is`(Blocks.OAK_LOG) } } }
	for (log in logs) server.runCommand("setblock ${log.x} ${log.y} ${log.z} minecraft:oak_log")
	context.waitTicks(5)
	check(left() == logs.size) { "the logs are not there" }
	context.command("#mine oak_log")
	context.waitFor({ it.gameMode!!.destroyStage >= 2 }, 400)
	context.flip()
	context.waitTicks(20)
	val before = left()
	context.waitTicks(100)
	check(before > 0 && left() == before) { "still mining after switching off: $before logs, then ${left()}" }
	context.flip()
}

/** Presses the switch in the menu. */
private fun ClientGameTestContext.flip() {
	setScreen { WispScreen(null) }
	click("Baritone", SWITCH)
	setScreen { null }
}

/** How far the player gets in two seconds. */
private fun ClientGameTestContext.walked(): Double {
	val start = fromClient { it.player!!.position() }
	waitTicks(40)
	return fromClient { it.player!!.position().subtract(start).horizontalDistance() }
}

private fun saved(context: ClientGameTestContext): String =
	context.fromClient { Files.readString(it.gameDirectory.toPath().resolve("baritone/settings.txt")) }

/** Baritone keeps chat messages that start with `#` for itself. */
private fun ClientGameTestContext.command(text: String) {
	onClient { it.player!!.connection.sendChat(text) }
	waitTicks(3)
}

private fun ClientGameTestContext.search(text: String) = type("Search", text)

/** Replaces the text in a box and confirms it. */
private fun ClientGameTestContext.type(box: String, text: String) {
	click(box)
	repeat(40) { input.pressKey(InputConstants.KEY_BACKSPACE) }
	if (text.isNotEmpty()) input.typeChars(text)
	input.pressKey(InputConstants.KEY_RETURN)
	waitTicks(3)
}
