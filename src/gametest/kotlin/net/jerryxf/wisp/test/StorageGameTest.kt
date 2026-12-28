package net.jerryxf.wisp.test

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.menu.WispScreen
import net.jerryxf.wisp.client.render.StorageEsp
import net.jerryxf.wisp.client.render.StorageEsp.Target
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.SettingsFile

/** Storage ESP. */
class StorageGameTest : FabricClientGameTest {
	override fun runTest(context: ClientGameTestContext) {
		if (!isSelected("storage")) return
		context.onClient {
			MasterSwitch.mode = MasterSwitch.Mode.AUTO
			it.options.guiScale().set(2)
		}
		context.input.resizeWindow(1280, 800)
		context.worldBuilder().create().use { world ->
			world.connection.waitForChunksRender()
			val run = world.server::runCommand
			run("time set noon")
			// Between two chunks, so that the double chest is in both.
			val feet = context.fromClient { it.player!!.blockPosition() }
			val border = (feet.x shr 4 shl 4) + 16
			val y = feet.y
			val z = feet.z
			run("tp @p $border $y $z 0 10")
			context.waitTicks(20)
			fun place(block: String, x: Int, ahead: Int) = run("setblock ${border + x} $y ${z + ahead} minecraft:$block")

			// --- every group ------------------------------------------------------------------------
			place("chest[facing=north,type=left]", -1, 6)
			place("chest[facing=north,type=right]", 0, 6)
			place("barrel", 3, 6)
			place("trapped_chest[facing=north]", 5, 6)
			place("copper_chest[facing=north]", -4, 6)
			place("red_shulker_box", -6, 8)
			place("ender_chest[facing=north]", -3, 10)
			for ((index, block) in listOf("hopper", "dropper", "dispenser", "crafter", "furnace", "smoker", "blast_furnace", "brewing_stand").withIndex()) place(block, index * 2 - 8, 14)
			for ((index, block) in listOf("decorated_pot", "oak_shelf", "chiseled_bookshelf").withIndex()) place(block, index * 2 + 2, 10)
			for ((index, block) in listOf("spawner", "trial_spawner", "vault").withIndex()) place(block, index * 2 + 8, 14)
			for ((index, block) in listOf("oak_sign", "beacon", "bell").withIndex()) place(block, index * 2 - 12, 10)
			place("stone", 1, 5)
			context.onClient {
				check(StorageEsp.targets == setOf(Target.CHESTS, Target.SHULKERS, Target.ENDER_CHESTS)) { "on at first: ${StorageEsp.targets}" }
				StorageEsp.enabled = true
			}
			context.waitTicks(20)
			// The double chest counts once.
			val expected = mapOf(
				Target.CHESTS to 4, Target.SHULKERS to 1, Target.ENDER_CHESTS to 1, Target.MACHINES to 8, Target.SHELVES to 3, Target.SPAWNERS to 3, Target.OTHER to 3,
			)
			for ((target, count) in expected) context.expect(count, "$target") { only(target) }

			context.onClient {
				StorageEsp.targets.addAll(Target.entries)
				StorageEsp.labels = true
			}
			context.expect(expected.values.sum(), "everything") {}
			context.liveScreenshot("wisp-storage")
			context.onClient { StorageEsp.labels = false }

			// --- broken and placed ------------------------------------------------------------------
			context.onClient { only(Target.CHESTS) }
			place("air", 3, 6)
			context.expect(3, "a broken barrel") {}
			// One half stays, as a single chest.
			place("air", 0, 6)
			context.expect(3, "half a chest") {}
			place("air", -1, 6)
			context.expect(2, "no double chest") {}
			place("barrel", 3, 6)
			context.expect(3, "a new barrel") {}

			// --- a piston only while it moves -------------------------------------------------------
			for (index in 0 until 8) place("air", index * 2 - 8, 14)
			context.expect(0, "no machines") { only(Target.MACHINES) }
			place("piston[facing=up]", 1, 8)
			context.expect(0, "a piston at rest") {}
			place("redstone_block", 2, 8)
			context.waitFor({ StorageEsp.lastDrawn > 0 }, 40)
			context.expect(0, "a piston that has moved") {}

			// --- range, tracers alone, and the master switch ----------------------------------------
			context.expect(3, "all chests") { only(Target.CHESTS) }
			context.expect(0, "out of range") { StorageEsp.range = 3 }
			context.expect(3, "only tracers") {
				StorageEsp.tracerTargets.add(Target.CHESTS)
				StorageEsp.targets.clear()
			}
			context.expect(0, "safe only") { MasterSwitch.mode = MasterSwitch.Mode.SAFE_ONLY }
			context.expect(3, "auto") { MasterSwitch.mode = MasterSwitch.Mode.AUTO }

			// --- never more than the nearest --------------------------------------------------------
			run("fill ${border - 12} ${y + 5} ${z + 20} ${border + 12} ${y + 9} ${z + 24} minecraft:barrel")
			context.expect(StorageEsp.MOST, "a storage room") {
				StorageEsp.range = 128
				only(Target.CHESTS)
			}

			// --- the menu, the command and the settings file ----------------------------------------
			context.onClient { it.player!!.connection.sendCommand("wisp storage target spawners true") }
			context.waitTicks(2)
			check(context.fromClient { Target.SPAWNERS in StorageEsp.targets }) { "the command did nothing" }
			context.onClient {
				SettingsFile.saveIfChanged()
				StorageEsp.enabled = false
				StorageEsp.targets.clear()
				SettingsFile.load()
				check(StorageEsp.enabled && StorageEsp.targets == setOf(Target.CHESTS, Target.SPAWNERS)) { "not saved: ${StorageEsp.targets}" }
			}
			context.setScreen { WispScreen(null) }
			context.waitTicks(2)
			context.click("Expand", index = 3)
			context.input.setCursorPos(740.0, 500.0) // over the list
			context.input.scroll(-9.0)
			context.waitTicks(2)
			context.click("Shulker boxes tracers")
			check(context.fromClient { Target.SHULKERS in StorageEsp.tracerTargets && Target.SHULKERS !in StorageEsp.targets }) { "the menu did not switch the tracers" }
			context.liveScreenshot("wisp-menu-storage")
			context.setScreen { null }
			context.onClient { StorageEsp.enabled = false }
		}
		Wisp.logger.info("Wisp storage gametest passed")
	}

	private fun only(target: Target) {
		StorageEsp.targets.clear()
		StorageEsp.targets.add(target)
		StorageEsp.tracers = false
	}

	/** After [change], and after the next search, which goes by the clock and not by ticks. */
	private fun ClientGameTestContext.expect(count: Int, what: String, change: () -> Unit) {
		onClient { change() }
		waitTicks(5)
		Thread.sleep(300)
		waitTicks(3)
		val drawn = fromClient { StorageEsp.lastDrawn }
		check(drawn == count) { "$what: $drawn drawn, expected $count" }
	}
}
