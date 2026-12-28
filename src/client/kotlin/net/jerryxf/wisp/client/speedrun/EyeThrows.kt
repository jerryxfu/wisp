package net.jerryxf.wisp.client.speedrun

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.jerryxf.wisp.client.chat.ChatLock
import net.jerryxf.wisp.client.chat.amount
import net.jerryxf.wisp.client.chat.link
import net.jerryxf.wisp.client.chat.tellPlayer
import net.jerryxf.wisp.client.menu.Colors
import net.jerryxf.wisp.client.notes.Notes
import net.jerryxf.wisp.client.render.BlockMarks
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.GlobalPos
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.util.Mth
import net.minecraft.world.entity.projectile.EyeOfEnder
import net.minecraft.world.level.Level
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * The eyes of ender the player measured, by looking at one and pressing F3 + C, and what [StrongholdFinder] makes of them. The game itself
 * only copies two decimals of the angle; this takes all of it. Everything goes through links in the player's own chat. Client thread only.
 */
object EyeThrows {
	/** How far off an angle usually is, in degrees: with [EyeZoom], by eye alone, and from the two decimals somebody else copied. */
	private const val ZOOMED = 0.008
	private const val BY_EYE = 0.1
	private const val COPIED = 0.05

	/** How long after an eye was there F3 + C still is about it, and how far from the crosshair it can be. */
	private const val SEEN_MS = 5000
	private const val SEEN_ANGLE = 10f

	private const val SHOWN = 3
	private const val KEPT = 30

	/** Strongholds are deep down, and their height is not in the angle. */
	private const val HEIGHT = 32

	/** [yaw] is where the player looked, [pixels] how far the eye was to the right of that in [EyeZoom]. */
	private class Throw(val x: Double, val z: Double, val yaw: Double, val deviation: Double, var pixels: Int = 0, val degreesPerPixel: Double = 0.0) {
		val angle: EyeAngle get() = EyeAngle(x, z, yaw + pixels * degreesPerPixel, deviation)
	}

	var enabled = true

	/** Without the click on `Calculate`. */
	var automatic = false

	private val throws = ArrayList<Throw>()
	val count: Int get() = throws.size

	/** The one measured in the zoom that is going on, which the arrow keys still correct. */
	private var current: Throw? = null

	/** What was calculated, by the number in the links. Older ones keep working, because they are still in the chat. */
	private val spots = LinkedHashMap<Int, Spot>()
	private var lastNumber = 0

	/** The likeliest of the last calculation, for the tests. */
	var best: Spot? = null
		private set

	/** Its number in the links. */
	var lastFirst = 0
		private set

	private var seenAt = 0L
	private var seenYaw = 0f

	fun register() = ClientTickEvents.END_CLIENT_TICK.register { minecraft ->
		val player = minecraft.player ?: return@register
		if (!enabled) return@register
		val eye = minecraft.level?.entitiesForRendering()?.filterIsInstance<EyeOfEnder>()?.minByOrNull { it.distanceToSqr(player) } ?: return@register
		seenAt = System.currentTimeMillis()
		seenYaw = Math.toDegrees(Mth.atan2(-(eye.x - player.x), eye.z - player.z)).toFloat()
	}

	/** What was thrown in one world says nothing in the next. */
	fun onLeaveWorld() {
		throws.clear()
		spots.clear()
		current = null
		best = null
		seenAt = 0
	}

	/** A new zoom is about a new eye. */
	fun onZoom() {
		current = null
	}

	/** An arrow key moved the line of the zoom, before or after F3 + C. */
	fun onCorrected(pixels: Int) {
		current?.pixels = pixels
	}

	/** Whether F3 + C was pressed in the zoom that is going on. */
	val isMeasured: Boolean get() = current != null

	/** The game copies where the player is and looks. Only near an eye, because F3 + C is for other things too. */
	@JvmStatic
	fun onCopyLocation() {
		val player = Minecraft.getInstance().player ?: return
		if (!enabled || !MasterSwitch.allowsSafe) return
		val sawEye = System.currentTimeMillis() - seenAt < SEEN_MS && abs(Mth.wrapDegrees(player.yRot - seenYaw)) < SEEN_ANGLE
		if (!EyeZoom.isActive && !sawEye) return
		if (player.level().dimension() != Level.OVERWORLD) return tellPlayer("Eyes only show the way in the Overworld.")
		val eye = if (EyeZoom.isActive) Throw(player.x, player.z, player.yRot.toDouble(), ZOOMED, EyeZoom.line, EyeZoom.degreesPerPixel)
		else Throw(player.x, player.z, player.yRot.toDouble(), BY_EYE)
		// Again in the same zoom is a better try at the same eye.
		current?.let(throws::remove)
		if (EyeZoom.isActive) current = eye
		add(eye)
	}

	private fun add(eye: Throw) {
		throws += eye
		if (automatic) calculate() else tellThrows("Eye ${throws.size} measured. ")
	}

	/** What there is, with what can be done with it. */
	fun tellThrows(start: String = "${amount(throws.size, "eye")} measured. ") {
		val text = Component.literal(start)
		if (throws.isNotEmpty()) text.append(link("Calculate", "eye calculate", "Shows where the stronghold is.")).append(" ")
		text.append(link("Add friend's throw", "eye paste", "Uses what a friend copied with F3 + C, from your clipboard."))
		if (throws.isNotEmpty()) text.append(" ").append(corrections())
		tellPlayer(text)
	}

	private fun corrections(): MutableComponent = link("Undo", "eye undo", "Forgets the last eye.").append(" ").append(link("Clear", "eye clear", "Forgets all eyes."))

	/** Reads what F3 + C copies, for example from a friend. Returns what went wrong, or null. */
	fun paste(text: String = Minecraft.getInstance().keyboardHandler.clipboard): String? {
		val match = COPIED_LOCATION.matchEntire(text.trim()) ?: return "There is no F3 + C text on your clipboard. Copy what your friend sent first."
		val (dimension, x, z, yaw) = match.destructured
		if (dimension != Level.OVERWORLD.identifier().toString()) return "That was not in the Overworld."
		current = null
		add(Throw(x.toDouble(), z.toDouble(), yaw.toDouble(), COPIED))
		return null
	}

	fun undo() {
		if (throws.removeLastOrNull() == null) return tellPlayer("No eyes are measured.")
		current = null
		tellThrows("Forgot the last one. ${amount(throws.size, "eye")} left. ")
	}

	fun clear() {
		throws.clear()
		current = null
		tellPlayer("Forgot all eyes.")
	}

	fun calculate() {
		if (throws.isEmpty()) return tellPlayer("No eyes are measured. Look at one and press F3 + C.")
		val found = StrongholdFinder.find(throws.map { it.angle })
		best = found.firstOrNull()
		if (found.isEmpty()) return tellPlayer(Component.literal("No place fits ${if (throws.size == 1) "this eye" else "these eyes together"}. ").append(corrections()))
		val player = Minecraft.getInstance().player ?: return
		// In the Nether everything is eight times closer.
		val scale = if (player.level().dimension() == Level.NETHER) 8 else 1
		tellPlayer("From ${amount(throws.size, "eye")}:")
		for (spot in found.take(SHOWN).filterIndexed { index, spot -> index == 0 || spot.chance >= 0.01 }) {
			val number = ++lastNumber
			spots[number] = spot
			if (spot === best) lastFirst = number
			if (spots.size > KEPT) spots.remove(spots.keys.first())
			val distance = hypot(spot.x - player.x * scale, spot.z - player.z * scale).roundToInt()
			tellPlayer(
				Component.literal(percent(spot.chance)).withColor(color(spot.chance) and 0xFFFFFF)
					.append(Component.literal(" ${place(spot)}, $distance blocks away ").withColor(Colors.TEXT and 0xFFFFFF))
					.append(link("Mark", "eye mark $number", "Shows it in the world for a while.")).append(" ")
					.append(link("Save", "eye save $number", "Adds it to your notes.")).append(" ")
					.append(link("Send", "eye send $number", "Sends it to everyone."))
			)
		}
		if (found[0].chance < SURE) {
			tellPlayer(Component.literal("Walk to the side and throw another to be more certain. ").append(corrections()))
		}
	}

	private fun percent(chance: Double): String = if (chance > 0.999) "99.9%" else String.format(Locale.ROOT, "%.1f%%", chance * 100)

	private fun color(chance: Double) = if (chance >= SURE) Colors.GREEN_VIVID else if (chance >= 0.4) Colors.YELLOW_VIVID else Colors.ORANGE_VIVID

	private fun place(spot: Spot) = "${spot.x} ${spot.z} (Nether ${Math.floorDiv(spot.x, 8)} ${Math.floorDiv(spot.z, 8)})"

	/** Something a link does with a result. Returns what went wrong, or null. */
	private fun with(number: Int, action: (Spot) -> String?): String? = action(spots[number] ?: return "That result is no longer there. Calculate it again.")

	/** In the Nether it marks where the portal should be. */
	fun mark(number: Int): String? = with(number) { spot ->
		val player = Minecraft.getInstance().player
		val dimension = player?.level()?.dimension()
		val pos = when (dimension) {
			Level.OVERWORLD -> BlockPos(spot.x, HEIGHT, spot.z)
			Level.NETHER -> BlockPos(Math.floorDiv(spot.x, 8), player.blockY, Math.floorDiv(spot.z, 8))
			else -> return@with "That is in another dimension."
		}
		val place = GlobalPos(dimension, pos)
		if (!BlockMarks.isMarked(place)) BlockMarks.toggle(place, "Stronghold")
		BlockMarks.enabled = true
		null
	}

	fun save(number: Int): String? = with(number) { spot ->
		val note = Notes.add("Stronghold ${percent(spot.chance)}", GlobalPos(Level.OVERWORLD, BlockPos(spot.x, HEIGHT, spot.z)))
		if (note != null) tellPlayer("Noted: ${note.line}")
		null
	}

	fun send(number: Int): String? = with(number) { spot ->
		ChatLock.sendNow("Stronghold: ${place(spot)}, ${percent(spot.chance)}")
		null
	}

	private const val SURE = 0.8

	private const val NUMBER = """(-?\d+(?:\.\d+)?)"""
	private val COPIED_LOCATION = Regex("""/execute in (\S+) run tp @s $NUMBER -?\d+(?:\.\d+)? $NUMBER $NUMBER -?\d+(?:\.\d+)?""")
}
