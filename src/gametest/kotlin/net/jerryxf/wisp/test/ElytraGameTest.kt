package net.jerryxf.wisp.test

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.flight.ElytraGuide.Alert
import net.jerryxf.wisp.client.flight.ElytraGuide.Instruction
import net.jerryxf.wisp.client.flight.ElytraHud
import net.jerryxf.wisp.client.flight.ElytraHud.Mode
import net.jerryxf.wisp.client.flight.PathMarker
import net.jerryxf.wisp.client.flight.Tops
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.Minecraft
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
		if (!isSelected("elytra")) return
		try {
			flights(context)
		} finally {
			Files.writeString(context.fromClient { it.gameDirectory.toPath() }.resolve("elytra-flight.csv"), record)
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
				ElytraHud.mode = Mode.HEIGHT
			}
			server.runCommand("gamemode survival @p")
			server.runCommand("time set noon")
			server.runCommand("item replace entity @p armor.chest with minecraft:elytra")

			// --- plenty of room: every round ends higher than it began ----------------------------
			val ground = context.fromClient { it.player!!.y }
			context.takeOff(server, height = 150)
			context.flyUntil("diving") { instruction() == Instruction.DESCEND && it > 22 }
			context.liveScreenshot("wisp-elytra-descend")
			context.flyUntil("nearing the turn") { (ElytraHud.nextTurn ?: 0f) > 0.72f }
			context.liveScreenshot("wisp-elytra-yellow")
			context.flyUntil("close to pulling up") { (ElytraHud.nextTurn ?: 0f) > 0.87f }
			context.liveScreenshot("wisp-elytra-turn-up")
			context.flyUntil("climbing") { instruction() == Instruction.CLIMB && it in 20.0..34.0 }
			context.liveScreenshot("wisp-elytra-climb")
			context.flyUntil("close to the top") { (ElytraHud.nextTurn ?: 0f) > 0.87f }
			context.liveScreenshot("wisp-elytra-turn-down")
			val tops = ArrayList<Double>()
			repeat(2) { tops += context.flyToTop() }
			val rounds = tops.zipWithNext { a, b -> b - a }
			Wisp.logger.info("Elytra: {} blocks gained per round", rounds.map { "%.1f".format(it) })
			check(rounds.average() > 8) { "the guide should gain height, got $rounds" }

			// --- sneaking goes to speed: farther in the same time, at about the same height ---------
			context.sneak()
			check(ElytraHud.mode == Mode.SPEED) { "sneaking did not switch to speed" }
			context.flyToTop()
			val start = context.fromClient { it.player!!.position() }
			val startTick = tick
			val startRecord = record.length
			context.flyUntil("diving fast") { instruction() == Instruction.DESCEND && it > 40 }
			context.liveScreenshot("wisp-elytra-speed")
			context.flyToTop()
			val way = context.fromClient { it.player!!.position() }.subtract(start)
			val forward = way.horizontalDistance() / (tick - startTick) * 20
			Wisp.logger.info("Elytra: {} blocks per second in speed mode, {} blocks higher", "%.1f".format(forward), "%.1f".format(way.y))
			check(forward > 25 && way.y > -10) { "speed mode should be fast without losing height, got $forward and ${way.y}" }
			val turns = record.substring(startRecord).trim().lines().map { it.split(',')[1] }.zipWithNext().count { (a, b) -> a != b }
			check(turns <= 3) { "the instruction changed $turns times in one round" }
			context.sneak(3)
			check(ElytraHud.mode == Mode.HEIGHT) { "sneaking did not come back to height" }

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
			context.sneak(2)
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
			check(ElytraHud.mode == Mode.HEIGHT) { "sneaking did not come back to height" }
			context.land(server, ground)

			// --- too low and slow for a dive: hold, until there is speed to climb with --------------
			server.runCommand("item replace entity @p weapon.mainhand with minecraft:firework_rocket 16")
			context.takeOff(server, height = 38)
			context.flyUntil("holding") { instruction() == Instruction.HOLD }
			check(ElytraHud.alert == Alert.TOO_SLOW && ElytraHud.modeName == "(Height)") { "expected too slow, got ${ElytraHud.alert}" }
			context.liveScreenshot("wisp-elytra-too-slow")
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
				if (expected.startsWith("0:")) context.liveScreenshot("wisp-elytra-wear-${expected.substring(2)}")
				if (expected == "1:31") context.liveScreenshot("wisp-elytra-time")
				context.land(server, ground)
			}

			// --- lower still, where a firework's speed would not be enough --------------------------
			context.takeOff(server, height = 20)
			context.flyUntil("holding") { instruction() == Instruction.HOLD }
			check(ElytraHud.alert == Alert.TOO_LOW) { "expected too low, got ${ElytraHud.alert}" }
			context.liveScreenshot("wisp-elytra-too-low")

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

	/** One tick of flying: the pilot turns towards where the guide pointed five ticks ago. */
	private fun ClientGameTestContext.fly() {
		onClient {
			val player = it.player!!
			check(player.isFallFlying) { "landed, after $tick ticks" }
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
