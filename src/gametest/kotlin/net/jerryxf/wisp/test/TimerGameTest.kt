package net.jerryxf.wisp.test

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.hud.LayoutScreen
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.speedrun.Run
import net.jerryxf.wisp.client.speedrun.RunTimer
import net.jerryxf.wisp.client.speedrun.Split
import net.jerryxf.wisp.client.speedrun.differenceText
import net.jerryxf.wisp.client.speedrun.timeText
import net.minecraft.client.gui.screens.PauseScreen
import net.minecraft.client.gui.screens.WinScreen
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentUtils
import net.minecraft.world.level.Level
import kotlin.math.abs

/** The speedrun timer, through a whole run. */
class TimerGameTest : FabricClientGameTest {
	override fun runTest(context: ClientGameTestContext) {
		if (!isSelected("timer")) return
		check(timeText(3_723_456) == "1:02:03.4" && timeText(59_950, tenths = false) == "0:59" && differenceText(-65_000) == "-1:05" && differenceText(12_340) == "+0:12.3") { "wrong texts" }
		context.onClient {
			MasterSwitch.mode = MasterSwitch.Mode.AUTO
			it.options.guiScale().set(2)
			RunTimer.enabled = true
		}
		context.input.resizeWindow(1280, 800)
		context.worldBuilder().adjustSettings { it.gameMode = WorldCreationUiState.SelectedGameMode.SURVIVAL }.create().use { world ->
			context.waitTicks(20)
			check(context.run().state == Run.State.RUNNING) { "it did not start in a new world" }
			world.server.runCommand("gamemode creative @a")

			// --- the time in the game is that of the world, and a pause stops only that one ------
			val (ticks, clock) = context.times(world)
			context.waitTicks(60)
			val (ticksAfter, clockAfter) = context.times(world)
			check(abs((ticksAfter - ticks) - (clockAfter - clock)) <= 2) { "${ticksAfter - ticks} ticks, the world had ${clockAfter - clock}" }
			context.setScreen { PauseScreen(true) }
			context.waitTicks(5)
			val paused = context.fromClient { RunTimer.run!!.let { it.ticks to it.realMs } }
			context.waitTicks(20)
			val later = context.fromClient { RunTimer.run!!.let { it.ticks to it.realMs } }
			check(later.first == paused.first && later.second > paused.second) { "in a pause: $paused, then $later" }
			context.setScreen { null }

			// --- the splits -------------------------------------------------------------------------
			play(context, world)
			val first = context.run()
			check(first.state == Run.State.FINISHED && first.splits.keys.toList() == Split.entries) { "${first.state}: ${first.splits.keys}" }
			check(first.splits.values.map { it.ticks }.zipWithNext().all { (a, b) -> a <= b }) { "the splits go back in time" }
			check(context.fromClient { RunTimer.best } === first) { "the first run should be the best" }
			// This also brings the player back to the Overworld.
			context.onClient { it.gui.screen()!!.onClose() }
			context.waitFor({ it.level?.dimension() == Level.OVERWORLD && it.gui.screen() == null }, 200)
			context.waitTicks(5)
			context.liveScreenshot("wisp-timer-finished")

			// --- kept in the file ----------------------------------------------------------------
			context.onClient { RunTimer.load() }
			val loaded = context.run()
			check(loaded.ticks == first.ticks && loaded.splits.size == 7 && context.fromClient { RunTimer.best!!.ticks } == first.ticks) { "not loaded" }
			check(context.fromClient { RunTimer.compared(loaded) } == null) { "it is compared with itself" }

			// --- a slower run does not replace it, and the key stops and goes on --------------------
			context.command("timer reset")
			context.command("timer start")
			context.waitTicks(10)
			context.input.pressKey(InputConstants.KEY_U)
			context.waitTicks(3)
			val stopped = context.run().ticks
			context.waitTicks(20)
			check(context.run().state == Run.State.STOPPED && context.run().ticks == stopped) { "the key did not stop it: ${context.run().state}, $stopped then ${context.run().ticks}, ${context.fromClient { it.gui.screen() }}" }
			context.input.pressKey(InputConstants.KEY_U)
			context.waitTicks(5)
			check(context.run().state == Run.State.RUNNING && context.run().ticks in stopped + 1..stopped + 10) { "it went from $stopped to ${context.run().ticks}" }
			// As if it had already gone on for longer than the first one.
			context.onClient { RunTimer.run!!.ticks += first.ticks }
			world.server.runCommand("execute in minecraft:the_nether run tp @a 0 100 0")
			context.waitTicks(40)
			context.liveScreenshot("wisp-timer-running")
			context.setScreen { LayoutScreen(null) }
			context.waitTicks(3)
			context.liveScreenshot("wisp-timer-layout")
			context.setScreen { null }
			play(context, world, again = true)
			check(context.run().state == Run.State.FINISHED && context.fromClient { RunTimer.best!!.ticks } == first.ticks) { "a slower run became the best" }
			context.setScreen { null }
			check(GuardedElement.failures.isEmpty()) { "failed: ${GuardedElement.failures}" }
		}

		// Not in a creative world. It has the name and the seed of the one before, but not its run.
		context.worldBuilder().adjustSettings { it.gameMode = WorldCreationUiState.SelectedGameMode.CREATIVE }.create().use {
			context.waitTicks(20)
			val old = context.fromClient { client -> RunTimer.run?.let { "a run that is ${it.state} at ${it.ticks} ticks, in ${client.gameMode!!.playerMode}" } }
			check(old == null) { "there should be no run in a creative world, but there is $old" }
			context.onClient { RunTimer.enabled = false }
		}
		Wisp.logger.info("Wisp timer gametest passed")
	}

	/** From the Nether to the credits. */
	private fun play(context: ClientGameTestContext, world: TestSingleplayerContext, again: Boolean = false) {
		val run = world.server::runCommand
		run("advancement revoke @a everything")
		run("execute in minecraft:the_nether run tp @a 0 100 0")
		context.waitTicks(40)
		check(Split.NETHER in context.run().splits) { "the Nether was not noticed" }
		run("advancement grant @a only minecraft:nether/find_bastion")
		context.waitTicks(5)
		run("advancement grant @a only minecraft:nether/find_fortress")
		context.waitTicks(5)
		check(context.run().splits.keys == setOf(Split.NETHER, Split.BASTION, Split.FORTRESS)) { "splits: ${context.run().splits.keys}" }

		// A friend finds the stronghold.
		context.onClient { RunTimer.friends = false }
		friendGets(world, "advancements.story.follow_ender_eye.title")
		context.waitTicks(5)
		check(Split.STRONGHOLD !in context.run().splits) { "friends are switched off" }
		context.onClient { RunTimer.friends = true }
		friendGets(world, "advancements.story.mine_diamond.title")
		friendGets(world, "advancements.story.follow_ender_eye.title")
		context.waitTicks(5)
		check(context.run().splits.keys.last() == Split.STRONGHOLD && context.run().splits.size == 4) { "a friend's stronghold: ${context.run().splits.keys}" }

		run("execute in minecraft:the_end run tp @a 0 100 0")
		context.waitFor({ it.level?.dimension() == Level.END }, 200)
		context.waitTicks(40)
		// The second time the dragon of the first run is still there, dying.
		check(Split.END in context.run().splits && (again || Split.DRAGON !in context.run().splits)) { "the End: ${context.run().splits.keys}" }
		run("execute in minecraft:the_end run summon minecraft:ender_dragon 0 110 20")
		context.waitTicks(10)
		// What a fight ends with. The kill command takes it away without letting it die.
		world.server.runOnServer<RuntimeException> { server -> server.getLevel(Level.END)!!.dragons.forEach { it.health = 0f } }
		context.waitTicks(20)
		check(Split.DRAGON in context.run().splits && context.run().state == Run.State.RUNNING) { "the dragon: ${context.run().splits.keys}" }
		world.server.runOnServer<RuntimeException> { server ->
			server.playerList.players[0].showEndCredits()
		}
		context.waitFor({ it.gui.screen() is WinScreen }, 100)
		context.waitTicks(3)
	}

	private fun friendGets(world: TestSingleplayerContext, title: String) = world.server.runOnServer<RuntimeException> { server ->
		val name = ComponentUtils.wrapInSquareBrackets(Component.translatable(title))
		server.playerList.broadcastSystemMessage(Component.translatable("chat.type.advancement.task", Component.literal("Friend"), name), false)
	}

	private fun ClientGameTestContext.run(): Run = fromClient { RunTimer.run } ?: error("there is no run")

	private fun ClientGameTestContext.times(world: TestSingleplayerContext): Pair<Long, Long> = fromClient { RunTimer.run!!.ticks to it.level!!.levelData.gameTime }

	private fun ClientGameTestContext.command(text: String) {
		onClient { it.player!!.connection.sendCommand("wisp $text") }
		waitTicks(2)
	}
}
