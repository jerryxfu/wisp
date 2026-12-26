package net.jerryxf.wisp.test

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.flight.ElytraGuide.Alert
import net.jerryxf.wisp.client.flight.ElytraGuide.Instruction
import net.jerryxf.wisp.client.flight.ElytraHud
import net.jerryxf.wisp.client.flight.ElytraHud.Mode
import net.jerryxf.wisp.client.flight.PathMarker
import net.jerryxf.wisp.client.flight.TerrainWarning.Kind
import net.jerryxf.wisp.client.flight.Tops
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.Minecraft
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4f
import org.joml.Quaternionf
import java.nio.file.Files
import java.util.Random
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.tan

/**
 * Flies an elytra by the guide alone, with a pilot who reacts a quarter of a second late, turns at
 * most 8 degrees per tick and is a few degrees off. If an update changes how gliding works, the
 * guide's numbers have to be found again, and this is where it shows.
 */
class ElytraGameTest : FabricClientGameTest {
	private val random = Random(1)
	private val aims = ArrayDeque<Float>()
	private var pitch = 0f
	private var wobble = 0f
	private val record = StringBuilder("tick,instruction,pitch,from,to,speed,rise,y\n")
	private var tick = 0

	override fun runTest(context: ClientGameTestContext) {
		try {
			if (isSelected("elytra")) flights(context)
			if (isSelected("speed")) steps(context)
		} finally {
			if (record.lines().size > 2) Files.writeString(context.fromClient { it.gameDirectory.toPath() }.resolve("elytra-flight.csv"), record)
		}
	}

	private fun flights(context: ClientGameTestContext) {
		// The top of a climb against the one before, on heights made up for it.
		val tops = Tops()
		tops.start(100.0)
		fun go(vararg heights: Double) = heights.toList().zipWithNext { a, b -> tops.update(b, b - a) }
		go(100.0, 60.0, 90.0, 89.0)
		check(tops.trend == Tops.Trend.LOWER && tops.height == 90.0) { "90 is lower than 100: ${tops.trend}" }
		go(89.0, 50.0, 95.0)
		check(tops.trend == Tops.Trend.HIGHER && tops.height == 95.0) { "95 is past 90 already: ${tops.trend}" }

		markerPlaces()

		context.worldBuilder().create().use { world ->
			world.connection.waitForChunksRender()
			val server = world.server
			context.onClient {
				MasterSwitch.mode = MasterSwitch.Mode.AUTO
				ElytraHud.enabled = true
				ElytraHud.mode = Mode.SPEED
				ElytraHud.pace = 0
			}
			server.runCommand("gamemode survival @p")
			server.runCommand("time set noon")
			server.runCommand("item replace entity @p armor.chest with minecraft:elytra")

			// --- plenty of room: every round ends higher than it began ----------------------------
			val ground = context.fromClient { it.player!!.y }
			context.takeOff(server, height = 150)
			context.flyUntil("diving") { instruction() == Instruction.DESCEND && it > 22 }
			check(!ElytraHud.canBoost) { "a firework in a dive should be crossed out" }
			context.liveScreenshot("wisp-elytra-descend")
			context.flyUntil("nearing the turn") { (ElytraHud.nextTurn ?: 0f) > 0.72f }
			context.liveScreenshot("wisp-elytra-yellow")
			context.flyUntil("close to pulling up") { (ElytraHud.nextTurn ?: 0f) > 0.87f }
			context.liveScreenshot("wisp-elytra-turn-up")
			context.flyUntil("climbing") { instruction() == Instruction.CLIMB && it in 20.0..34.0 }
			context.liveScreenshot("wisp-elytra-climb")
			context.flyUntil("close to the top") { (ElytraHud.nextTurn ?: 0f) > 0.87f }
			check(ElytraHud.canBoost) { "a slow climb is where a firework does no harm" }
			context.liveScreenshot("wisp-elytra-turn-down")
			val tops = ArrayList<Double>()
			repeat(2) { tops += context.flyToTop() }
			val rounds = tops.zipWithNext { a, b -> b - a }
			Wisp.logger.info("Elytra: {} blocks gained per round", rounds.map { "%.1f".format(it) })
			check(rounds.average() > 8) { "the guide should gain height, got $rounds" }

			// --- Shift and the mouse wheel move the slider, and nothing else ------------------------
			val slot = context.fromClient { it.player!!.inventory.selectedSlot }
			context.shiftScroll(1.0)
			check(ElytraHud.pace == 1 && ElytraHud.mode == Mode.SPEED && ElytraHud.paceName == "Speed") { "scrolling up should go one step to speed: ${ElytraHud.mode}, ${ElytraHud.pace}" }
			context.shiftScroll(-1.0, -1.0)
			check(ElytraHud.pace == 0 && ElytraHud.modeName == "Height") { "it should stop at the left end: ${ElytraHud.pace}, ${ElytraHud.modeName}" }
			check(context.fromClient { it.player!!.inventory.selectedSlot } == slot) { "scrolling with Shift changed the hotbar slot" }
			context.input.scroll(1.0)
			context.waitTick()
			check(ElytraHud.pace == 0 && context.fromClient { it.player!!.inventory.selectedSlot } != slot) { "without Shift the wheel is for the hotbar" }
			context.input.scroll(-1.0)
			// With sneaking set to toggle, the key counts as held after one press.
			context.onClient { it.options.toggleCrouch().set(true) }
			context.sneak()
			check(ElytraHud.mode == Mode.GLIDE) { "sneaking with toggle should go to the next mode: ${ElytraHud.mode}" }
			context.sneak(2)
			context.shiftScroll(1.0)
			check(ElytraHud.mode == Mode.SPEED && ElytraHud.pace == 1) { "scrolling with toggle: ${ElytraHud.mode}, ${ElytraHud.pace}" }
			context.onClient {
				it.options.toggleCrouch().set(false)
				it.options.keyShift.isDown = false
			}
			context.waitTicks(2)
			context.onClient { ElytraHud.mode = Mode.SPEED }
			context.land(server, ground)

			context.takeOff(server, height = 150)
			context.onClient { ElytraHud.pace = 0 }

			// --- the marker sits where the player really goes, in a window as large as people play in ------
			context.window(1600, 1000, guiScale = 2)
			context.flyUntil("diving fast") { instruction() == Instruction.DESCEND && it > 30 }
			context.liveScreenshot("wisp-elytra-large-descend")
			context.checkMarker("in a dive")
			context.flyUntil("climbing") { instruction() == Instruction.CLIMB && it in 24.0..34.0 }
			context.liveScreenshot("wisp-elytra-large-climb")
			context.checkMarker("in a climb")
			context.flyUntil("close to the top") { (ElytraHud.nextTurn ?: 0f) > 0.87f }
			context.liveScreenshot("wisp-elytra-large-top")
			context.window(854, 480, guiScale = 0)

			// --- looking the other way: an arrow says where the range is ---------------------------
			context.flyUntil("diving") { instruction() == Instruction.DESCEND }
			context.onClient { it.player!!.xRot = -35f }
			context.liveScreenshot("wisp-elytra-away")

			// --- gliding: far, without turning ----------------------------------------------------
			context.sneak()
			check(ElytraHud.mode == Mode.GLIDE) { "sneaking did not switch to glide" }
			context.liveScreenshot("wisp-elytra-glide")
			repeat(60) { context.fly() }
			check(context.fromClient { instruction() } == Instruction.HOLD) { "in the range it should say hold" }
			context.liveScreenshot("wisp-elytra-hold")
			val sinks = context.fromClient { -it.player!!.deltaMovement.y * 20 }
			check(sinks < 3.5) { "gliding should not lose height this fast: $sinks per second" }

			// --- then to off: only the numbers, and around to height again -------------------------
			context.sneak()
			check(ElytraHud.mode == Mode.OFF && ElytraHud.range == null) { "sneaking did not switch it off" }
			context.liveScreenshot("wisp-elytra-off")
			context.sneak()
			check(ElytraHud.mode == Mode.SPEED && ElytraHud.pace == 0) { "sneaking did not come back to height" }
			context.land(server, ground)

			// --- too low and slow for a dive: hold, until there is speed to climb with --------------
			server.runCommand("item replace entity @p weapon.mainhand with minecraft:firework_rocket 16")
			context.takeOff(server, height = 46)
			context.flyUntil("holding") { instruction() == Instruction.HOLD }
			check(ElytraHud.alert == Alert.TOO_SLOW && ElytraHud.modeName == "(Height)") { "expected too slow, got ${ElytraHud.alert}" }
			context.flyUntil("on the screen") { ElytraHud.clarity == 1.0 }
			check(ElytraHud.canBoost) { "this is when to use a firework" }
			context.liveScreenshot("wisp-elytra-too-slow")
			context.input.holdKey(InputConstants.KEY_LSHIFT)
			context.waitTicks(6)
			context.liveScreenshot("wisp-elytra-shift")
			context.input.releaseKey(InputConstants.KEY_LSHIFT)
			context.waitTicks(2)
			context.sneak(2)
			check(ElytraHud.mode == Mode.SPEED) { "three times sneaking is all the way around: ${ElytraHud.mode}" }
			context.onClient { it.player!!.xRot = 0f }
			context.input.holdKeyFor({ it.keyUse }, 2)
			// Still level, so it is the speed that makes the difference.
			context.waitFor({ ElytraHud.alert == null && instruction() == Instruction.CLIMB }, 40)
			context.flyToTop()
			context.flyUntil("diving again") { instruction() == Instruction.DESCEND }
			context.land(server, ground)

			// --- the time left: 4 times as long with Unbreaking III, and none when it cannot break --------
			val used = 431 - (context.fromClient { ElytraHud.time }?.seconds ?: error("no time for a plain elytra"))
			Wisp.logger.info("Elytra: {} seconds of wear after {} ticks of flying", used, tick)
			check(used in tick / 20 - 5..tick / 20 + 25) { "the elytra lost $used seconds in $tick ticks" }
			for ((elytra, expected) in listOf(
				"[damage=380,enchantments={unbreaking:3}]" to "~3:24", "[damage=380]" to "0:51", "[damage=410]" to "0:21", "[unbreakable={}]" to "null", "[damage=340]" to "1:31",
			)) {
				server.runCommand("item replace entity @p armor.chest with minecraft:elytra$elytra")
				context.takeOff(server, height = 60)
				context.waitTicks(3)
				val shown = context.fromClient { ElytraHud.time.toString() }
				// A second may already have passed.
				check(shown == expected || expected == "1:31" && shown == "1:30" || expected == "0:51" && shown == "0:50" || expected == "0:21" && shown == "0:20") { "elytra$elytra: $shown, expected $expected" }
				context.waitFor({ ElytraHud.isShown }, 45)
				context.waitTicks(10)
				if (expected.startsWith("0:")) context.liveScreenshot("wisp-elytra-wear-${expected.substring(2)}")
				if (expected == "1:31") context.liveScreenshot("wisp-elytra-time")
				context.land(server, ground)
			}

			// --- lower still, where a firework's speed would not be enough --------------------------
			context.takeOff(server, height = 30)
			context.flyUntil("holding") { instruction() == Instruction.HOLD }
			context.flyUntil("on the screen") { ElytraHud.clarity == 1.0 }
			check(ElytraHud.alert == Alert.TOO_LOW) { "expected too low, got ${ElytraHud.alert}" }
			context.liveScreenshot("wisp-elytra-too-low")
			context.waitFor({ it.player!!.y - ground < 7 }, 200)
			// As fast as someone who only passes by.
			repeat(12) {
				context.onClient { client -> client.player!!.let { it.deltaMovement = it.lookAngle.multiply(1.0, 0.0, 1.0).normalize().scale(1.8) } }
				context.waitTick()
			}
			context.onClient { check(ElytraHud.clarity == 1.0) { "flying past fast it should stay clear: ${ElytraHud.clarity}" } }
			// As slow as someone who is about to land.
			repeat(12) {
				context.onClient { client -> client.player!!.let { it.deltaMovement = it.lookAngle.multiply(1.0, 0.0, 1.0).normalize().scale(0.3) } }
				context.waitTick()
			}
			context.onClient { check(it.player!!.isFallFlying && ElytraHud.clarity < 0.6) { "slow and low it should fade: ${ElytraHud.clarity}" } }
			context.liveScreenshot("wisp-elytra-landing")
			repeat(26) {
				context.onClient { client -> client.player!!.let { it.deltaMovement = it.lookAngle.multiply(1.0, 0.0, 1.0).normalize().scale(0.3).add(0.0, -0.1, 0.0) } }
				context.waitTick()
			}
			context.onClient { check(it.player!!.isFallFlying && it.player!!.y - ground < 4 && ElytraHud.clarity < 0.05) { "it should be gone at ${it.player!!.y - ground}: ${ElytraHud.clarity}" } }
			// Fast again, it comes back right away.
			repeat(15) {
				context.onClient { client -> client.player!!.let { it.deltaMovement = it.lookAngle.multiply(1.0, 0.0, 1.0).normalize().scale(1.8) } }
				context.waitTick()
			}
			context.onClient { check(it.player!!.isFallFlying && ElytraHud.clarity == 1.0) { "it should be back: ${ElytraHud.clarity}" } }

			// --- a hop with the elytra open by accident shows nothing ------------------------------
			context.land(server, ground)
			context.takeOff(server, height = 3)
			val mode = ElytraHud.mode
			context.input.holdKey(InputConstants.KEY_LSHIFT)
			context.waitTicks(2)
			context.input.releaseKey(InputConstants.KEY_LSHIFT)
			while (context.fromClient { it.player!!.isFallFlying }) {
				check(!ElytraHud.isShown) { "a short hop showed the display" }
				context.waitTick()
			}
			check(ElytraHud.mode == mode) { "sneaking in a short hop changed the mode" }

			// --- looking up for too long, and not just quickly -------------------------------------
			context.land(server, ground)
			context.onClient { ElytraHud.mode = Mode.SPEED }
			context.takeOff(server, height = 150)
			context.look(45f)
			context.waitFor({ it.player!!.deltaMovement.length() > 1.7 }, 200)
			context.look(-65f)
			context.waitTicks(20)
			check(ElytraHud.warning == null) { "pulling up fast is not a stall yet: ${ElytraHud.warning}" }
			context.waitFor({ ElytraHud.warning == Kind.STALL }, 100)
			check(context.fromClient { it.player!!.deltaMovement.y } > -0.1) { "the stall alert came after the fall began" }
			context.liveScreenshot("wisp-elytra-stall")
			context.followToSafety(from = -65f)
			// Then on with what the display says, which should not end in the next one. See fly.
			context.fromClient { pitch = it.player!!.xRot }
			repeat(400) { context.fly() }

			// --- falling while looking up: nearly level is the way out, not up ----------------------
			for ((pitch, early) in listOf(-90f to false, -60f to false, -90f to true, -60f to true)) {
				context.land(server, ground)
				// Without the early warning it is only for the ground that is coming.
				context.onClient { ElytraHud.stallSign = early }
				context.takeOff(server, height = 100)
				context.look(pitch)
				context.waitFor({ ElytraHud.warning != null }, 200)
				check(ElytraHud.warning == Kind.STALL) { "looking $pitch and falling, it says ${ElytraHud.warning}" }
				if (pitch == -90f && !early) context.liveScreenshot("wisp-elytra-stall-low")
				context.waitTicks(8)
				check(context.followToSafety(from = pitch) == setOf(Kind.STALL)) { "the sign changed on the way" }
			}
			context.onClient { ElytraHud.stallSign = true }
			// Someone who does nothing sees it until the ground, and someone who lands softly with the nose up never does.
			context.land(server, ground)
			context.takeOff(server, height = 60)
			context.look(-75f)
			context.waitFor({ ElytraHud.warning != null }, 200)
			while (context.fromClient { it.player!!.isFallFlying && it.player!!.y - ground > 2 }) {
				check(ElytraHud.warning == Kind.STALL) { "the sign went away before the ground: ${ElytraHud.warning}" }
				context.waitTick()
			}
			context.land(server, ground)
			for ((from, up) in listOf(3 to -50f, 12 to -25f)) {
				context.land(server, ground)
				context.takeOff(server, height = 20)
				context.look(5f)
				context.waitFor({ it.player!!.y - ground < from }, 400)
				context.look(up)
				while (context.fromClient { it.player!!.isFallFlying }) {
					check(ElytraHud.warning == null) { "a soft landing set off ${ElytraHud.warning}" }
					context.waitTick()
				}
			}

			// --- a crash that is coming: into the ground, and into a wall too high to get over ------
			context.land(server, ground)
			server.runCommand("item replace entity @p armor.chest with minecraft:elytra[unbreakable={}]")
			context.takeOff(server, height = 90)
			context.look(75f)
			context.waitFor({ ElytraHud.warning != null }, 200)
			check(ElytraHud.warning == Kind.PULL_UP) { "expected to pull up, got ${ElytraHud.warning}" }
			val low = context.fromClient { it.player!!.y - ground }
			check(low > 8) { "the warning came $low blocks above the ground" }
			context.liveScreenshot("wisp-elytra-pull-up")
			context.waitTicks(8)
			for (step in 1..12) {
				context.look(75f - 10 * step)
				context.waitTick()
			}
			context.waitTicks(10)
			check(context.fromClient { it.player!!.isFallFlying && it.player!!.deltaMovement.y > 0 }) { "pulling up after the warning was too late" }
			context.waitFor({ ElytraHud.warning == null }, 40)
			context.land(server, ground)

			// Much too late, and then too steep. It stays for as long as the fall goes on, whatever the angle.
			context.takeOff(server, height = 90)
			context.look(75f)
			context.waitFor({ ElytraHud.warning != null }, 200)
			context.waitTicks(14)
			for (step in 1..14) {
				context.look(75f - 10 * step)
				context.waitTick()
				val (falling, low) = context.fromClient { (it.player!!.isFallFlying && it.player!!.deltaMovement.y < -0.8) to (it.player!!.y - ground < 4) }
				if (falling && low) check(ElytraHud.warning == Kind.PULL_UP) { "still falling at ${75 - 10 * step} degrees, it says ${ElytraHud.warning}" }
			}
			context.land(server, ground)

			server.runCommand("execute as @p at @s run fill ~-30 ~ ~75 ~30 ~180 ~75 minecraft:stone")
			// Until the client has it too.
			context.waitFor({ it.level!!.getBlockState(it.player!!.blockPosition().offset(0, 100, 75)).`is`(Blocks.STONE) }, 200)
			context.onClient { ElytraHud.mode = Mode.OFF }
			context.takeOff(server, height = 60)
			context.look(20f)
			context.waitFor({ ElytraHud.warning != null }, 200)
			check(ElytraHud.warning == Kind.TURN_AWAY) { "expected to turn away, got ${ElytraHud.warning}" }
			context.waitTicks(5)
			context.liveScreenshot("wisp-elytra-turn-away")
			for (step in 1..18) {
				context.onClient { it.player!!.yRot = 10f * step }
				context.waitTick()
			}
			context.waitFor({ ElytraHud.warning == null }, 60)
			context.onClient { ElytraHud.mode = Mode.SPEED }

			// --- landing while looking straight down, which once closed the game -------------------
			context.land(server, ground)
			for (yaw in listOf(0f, 37f, 90f, 180f)) {
				context.takeOff(server, height = 12)
				context.onClient { it.player!!.yRot = yaw }
				repeat(200) {
					val low = context.fromClient { it.player!!.y - ground < 3 }
					context.onClient { it.player!!.xRot = if (low) 90f else 10f }
					if (context.fromClient { it.player!!.isFallFlying }) context.waitTick()
				}
				check(context.fromClient { !it.player!!.isFallFlying }) { "it never landed" }
			}
			check(GuardedElement.failures.isEmpty()) { "could not be drawn: ${GuardedElement.failures}" }

			Wisp.logger.info("Wisp elytra gametest passed")
		}
	}

	/** Apart from the rest, because it takes minutes. */
	private fun steps(context: ClientGameTestContext) {
		context.worldBuilder().create().use { world ->
			world.connection.waitForChunksRender()
			val server = world.server
			context.onClient {
				MasterSwitch.mode = MasterSwitch.Mode.AUTO
				ElytraHud.enabled = true
				ElytraHud.mode = Mode.SPEED
			}
			server.runCommand("gamemode survival @p")
			server.runCommand("time set noon")
			server.runCommand("item replace entity @p armor.chest with minecraft:elytra[unbreakable={}]")
			val ground = context.fromClient { it.player!!.y }

			// --- every step: faster than the one before, for more height ----------------------------
			context.window(1600, 1000, guiScale = 2)
			// Forward per second, and the most height it may lose per 1000 blocks. In the simulation: 30, 36, 44 and 63, and 0, 45, 100 and 197.
			for ((step, expected) in listOf(1 to (28.0 to 25.0), 2 to (33.0 to 75.0), 3 to (40.0 to 125.0), 4 to (59.0 to 225.0))) {
				context.takeOff(server, height = 700)
				context.onClient { ElytraHud.pace = step }
				if (step == 4) repeat(400) { context.fly() } else {
					context.flyUntil("diving fast") { instruction() == Instruction.DESCEND && it > 45 }
					if (step == 3) context.liveScreenshot("wisp-elytra-speed")
					context.flyToTop()
				}
				val start = context.fromClient { it.player!!.position() }
				val startTick = tick
				val startRecord = record.length
				if (step == 4) repeat(400) { context.fly() } else context.flyToTop()
				val way = context.fromClient { it.player!!.position() }.subtract(start)
				val forward = way.horizontalDistance() / (tick - startTick) * 20
				val lost = -way.y / way.horizontalDistance() * 1000
				Wisp.logger.info("Elytra: step {}: {} blocks per second forward, {} blocks lost per 1000", step + 1, "%.1f".format(forward), "%.0f".format(lost))
				check(forward > expected.first && lost < expected.second) { "step ${step + 1} should be fast without losing too much height, got $forward and $lost" }
				val lines = record.substring(startRecord).trim().lines().map { it.split(',') }
				if (step < 4) {
					val turns = lines.map { it[1] }.zipWithNext().count { (a, b) -> a != b }
					check(turns <= 3) { "the instruction changed $turns times in one round" }
				} else {
					// Not the instruction: that also says so when the pilot is far off.
					check(lines.map { it[3] to it[4] }.distinct().size == 1 && context.fromClient { ElytraHud.nextTurn } == null) { "a steady dive has no turns" }
					context.liveScreenshot("wisp-elytra-steady")
				}
				context.land(server, ground)
			}
			// Low above the ground it pulls up in time, and stays in the air.
			context.takeOff(server, height = 130)
			repeat(1200) { step ->
				context.fly()
				context.onClient { check(ElytraHud.clarity > 0.85 || step < 60) { "the instruction fades while following it: ${ElytraHud.clarity}" } }
				context.onClient { check(ElytraHud.warning == null) { "a normal flight near the ground set off the terrain warning" } }
			}
			context.shiftScroll(-1.0, -1.0, -1.0, -1.0)
			context.liveScreenshot("wisp-elytra-slider")
			context.waitTicks(1)
			context.land(server, ground)
			context.window(854, 480, guiScale = 0)
			check(GuardedElement.failures.isEmpty()) { "could not be drawn: ${GuardedElement.failures}" }
			Wisp.logger.info("Wisp elytra speed gametest passed")
		}
	}

	/** Every way of moving against every way of looking, including exactly sideways and backwards. */
	private fun markerPlaces() {
		val width = 800
		val height = 500
		var edges = 0
		for (pitch in -90..90 step 5) for (yaw in 0 until 360 step 15) {
			val turn = Quaternionf().rotationYXZ(Math.toRadians(180.0 - yaw).toFloat(), Math.toRadians(-pitch.toDouble()).toFloat(), 0f)
			val view = Matrix4f().perspective(Math.toRadians(70.0).toFloat(), 1.6f, 0.05f, 1000f).rotate(turn.conjugate())
			for (path in -90..90 step 15) for (heading in 0 until 360 step 15) {
				val place = PathMarker.find(Vec3.directionFromRotation(path.toFloat(), heading.toFloat()), view, width, height)
					?: error("no place for a movement of 1")
				if (place.atEdge) edges++
				// Also false when it is not a number.
				check(abs(place.x) <= width / 2 && abs(place.y) <= height / 2 && place.visible in 0.2..0.8) {
					"looking $pitch, $yaw and moving $path, $heading: ${place.x}, ${place.y}, visible ${place.visible}"
				}
				if (pitch == path && (yaw == heading || abs(pitch) == 90)) check(!place.atEdge && abs(place.x) < 0.1 && abs(place.y) < 0.1) { "straight ahead is in the middle" }
			}
		}
		check(edges > 0) { "the arrow at the edge was never tried" }
		check(PathMarker.find(Vec3.ZERO, Matrix4f(), width, height) == null) { "standing still goes nowhere" }
	}

	private fun ClientGameTestContext.takeOff(server: TestServerContext, height: Int) {
		server.runCommand("execute as @p at @s run tp @s ~ ~$height ~ 0 0")
		waitTicks(5)
		pitch = 0f
		aims.clear()
		input.holdKeyFor({ it.keyJump }, 2)
		waitFor { it.player!!.isFallFlying }
	}

	private fun ClientGameTestContext.land(server: TestServerContext, ground: Double) {
		server.runCommand("execute as @p at @s run tp @s ~ $ground ~")
		waitFor { !it.player!!.isFallFlying }
		waitTicks(5)
	}

	private fun ClientGameTestContext.window(width: Int, height: Int, guiScale: Int) {
		onClient { it.options.guiScale().set(guiScale) }
		input.resizeWindow(width, height)
		waitTick()
	}

	/** Compares the marker with the angles between looking and moving, then looks along the path and away from it. */
	private fun ClientGameTestContext.checkMarker(what: String) {
		fun look(pitch: Float, turn: Float = 0f) {
			onClient {
				val player = it.player!!
				player.xRot = pitch
				player.xRotO = pitch
				player.yRot += turn
				player.yRotO = player.yRot
			}
			waitTicks(2)
		}
		fun path(client: Minecraft) = client.player!!.deltaMovement.let { Math.toDegrees(atan2(-it.y, it.horizontalDistance())) }
		val start = fromClient { it.player!!.xRot }
		look(start)
		val (expected, shown) = fromClient {
			val half = Math.toRadians(it.gameRenderer.mainCamera().fov / 2.0)
			tan(Math.toRadians(path(it) - start)) / tan(half) * it.window.guiScaledHeight / 2 to PathMarker.place!!
		}
		Wisp.logger.info("Elytra: marker {} at {}, {} (edge {}, visible {}), expected {}", what, "%.1f".format(shown.x), "%.1f".format(shown.y), shown.atEdge, "%.2f".format(shown.visible), "%.1f".format(expected))
		check(if (shown.atEdge) expected < shown.y + 5 else abs(shown.y - expected) < 12) { "marker $what at ${shown.y}, expected $expected" }

		look(fromClient { path(it) }.toFloat())
		val ahead = fromClient { PathMarker.place!! }
		// Not exactly in the middle: turning bends the path a little.
		check(abs(ahead.x) < 5 && abs(ahead.y) < 40 && ahead.visible > 0.65) { "looking along the path, the marker is at ${ahead.x}, ${ahead.y}" }
		look(start, turn = 180f)
		val behind = fromClient { PathMarker.place!! }
		check(behind.atEdge && behind.visible < 0.3) { "looking back, the marker is at ${behind.x}, ${behind.y}" }
		look(start, turn = 180f)
	}

	private fun instruction(): Instruction? = ElytraHud.instruction(Minecraft.getInstance().player!!.xRot)

	private fun ClientGameTestContext.sneak(times: Int = 1) = repeat(times) {
		input.holdKeyFor({ it.keyShift }, 2)
		waitTicks(2)
	}

	private fun ClientGameTestContext.look(pitch: Float) = onClient {
		it.player!!.xRot = pitch
		it.player!!.xRotO = pitch
	}

	/** Looks where the sign says until it is gone, and returns what it said. Nothing may hurt on the way. */
	private fun ClientGameTestContext.followToSafety(from: Float): Set<Kind> {
		val said = HashSet<Kind>()
		var pitch = from
		repeat(200) {
			val kind = ElytraHud.warning ?: return said
			said += kind
			pitch += ((kind.range.start + kind.range.endInclusive) / 2 - pitch).coerceIn(-7f, 7f)
			look(pitch)
			waitTick()
			check(fromClient { it.player!!.isFallFlying }) { "it hit the ground while doing what $kind says" }
		}
		error("still ${ElytraHud.warning} after 10 seconds")
	}

	/** Scrolls with Shift held, all in one go. */
	private fun ClientGameTestContext.shiftScroll(vararg amounts: Double) {
		input.holdKey(InputConstants.KEY_LSHIFT)
		waitTicks(2)
		for (amount in amounts) {
			input.scroll(amount)
			waitTick()
		}
		input.releaseKey(InputConstants.KEY_LSHIFT)
		waitTicks(2)
	}

	/** One tick of flying: the pilot turns towards where the guide pointed five ticks ago. */
	private fun ClientGameTestContext.fly() {
		onClient {
			val player = it.player!!
			check(player.isFallFlying) { "landed, after $tick ticks" }
			check(ElytraHud.warning != Kind.STALL) { "following the display ends in a stall, looking ${player.xRot}" }
			val range = ElytraHud.range!!
			aims.addLast((range.start + range.endInclusive) / 2)
			val goal = if (aims.size > 5) aims.removeFirst() else aims.first()
			pitch += (goal - pitch).coerceIn(-8f, 8f)
			wobble = wobble * 0.95f + random.nextGaussian().toFloat() * 3 * 0.312f
			player.xRot = (pitch + wobble).coerceIn(-90f, 90f)
			player.xRotO = player.xRot
			val movement = player.deltaMovement
			record.append("${tick++},${instruction()},${player.xRot},${range.start},${range.endInclusive},${movement.length() * 20},${movement.y},${player.y}\n")
		}
		waitTick()
	}

	private fun ClientGameTestContext.flyUntil(what: String, reached: (speed: Double) -> Boolean) {
		repeat(600) {
			fly()
			if (fromClient { reached(it.player!!.deltaMovement.length() * 20) }) return
		}
		error("not $what after 30 seconds")
	}

	/** Flies on until the next highest point and returns its height. */
	private fun ClientGameTestContext.flyToTop(): Double {
		flyUntil("rising") { fromClient { it.player!!.deltaMovement.y > 0.3 } }
		flyUntil("at the top") { fromClient { it.player!!.deltaMovement.y <= 0 } }
		return fromClient { it.player!!.y }
	}
}
