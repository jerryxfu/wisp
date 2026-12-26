package net.jerryxf.wisp.client.flight

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.flight.ElytraGuide.Instruction
import net.jerryxf.wisp.client.hud.Alerts
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.hud.HudLayout
import net.jerryxf.wisp.client.hud.HudPart
import net.jerryxf.wisp.client.hud.SHADOW
import net.jerryxf.wisp.client.hud.faded
import net.jerryxf.wisp.client.hud.lineUp
import net.jerryxf.wisp.client.hud.shaded
import net.jerryxf.wisp.client.hud.sign
import net.jerryxf.wisp.client.hud.triangle
import net.jerryxf.wisp.client.menu.Colors
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.Direction
import net.minecraft.tags.FluidTags
import net.minecraft.util.Mth
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * What is shown around the crosshair while gliding: speed and heights on the left, and on the right
 * the angle the player looks at, beside a ribbon with the range to aim for.
 *
 * It only shows. Nothing here moves the camera or sends anything.
 */
object ElytraHud {
	/** The colors are ones that mean nothing else here: green is on target, yellow and orange are a turn, red is trouble. */
	enum class Mode(val label: String, val color: Int) {
		/** Up and down, to gain height or to go fast: [pace] says how much of each. See [ElytraGuide]. */
		SPEED("Speed", Colors.PINK_VIVID),

		/** One flat range, to go far without doing much. */
		GLIDE("Glide", Colors.TEAL_VIVID),

		/** No ribbon and no advice, only the numbers. */
		OFF("Off", Colors.GRAY_LIGHT),
	}

	var enabled = true
	var mode = Mode.SPEED
		set(value) {
			field = value
			slider.show()
		}

	/** Where the slider of [Mode.SPEED] is: from 0, the most height, to the last of [ElytraGuide.PACES], the most speed. */
	var pace = 3
		set(value) {
			field = value.coerceIn(0, ElytraGuide.PACES - 1)
			slider.show()
		}

	/** All the way to the left it is about height, and has that name. */
	val paceName: String get() = if (pace == 0) "Height" else Mode.SPEED.label
	val paceColor: Int get() = PaceSlider.color(pace.toFloat())

	private val slider = PaceSlider()

	/** Whether sneaking in the air goes to the next [mode]. Sneaking does nothing else while gliding. */
	var sneakSwitches = true
	var numbers = true

	/** Whether to warn when the elytra is almost worn out. */
	var wearSign = true

	/** Whether to warn before the player flies into something. */
	var terrainSign = true

	/** Whether to warn when the player looks up without the speed for it. */
	var stallSign = true

	private val guide = ElytraGuide()
	private val stall = StallWarning()
	private val terrain = TerrainWarning(::hit)

	/** What to do right now not to crash, or null while there is nothing in the way. */
	val warning: TerrainWarning.Kind? get() = terrain.kind

	private var gliding = false
	private var sneaking = false

	/** Whether letting go of the sneak key goes to the next mode. Not after scrolling, then it was for that. */
	private var switchOnRelease = false
	private var speed = 0.0

	/** Blocks above the ground right below, or null over the void. */
	private var height: Int? = null

	/**
	 * Whether this is really a flight. Not for the short glide of someone who opened the elytra by accident, while running and
	 * jumping. Once it is there it stays until the landing.
	 */
	var isShown = false
		private set
	private var glidingTicks = 0

	/**
	 * How clear the instruction is, with everything around it, from 0 to 1. Someone who is about to land wants to see the ground, so
	 * low and slow it fades. It only comes back when they are fast again, or every tree would make it blink.
	 */
	var clarity = 1.0
		private set
	private var lastClarity = 1.0

	/** Where [clarity] goes: only down during a landing. */
	private var clearest = 1.0

	private val tops = Tops()

	/** What the elytra has left, or null when it cannot wear out. */
	var time: ElytraTime? = null
		private set

	/** The range as drawn. It slides to where it should be, so that the eye can follow. */
	private var from = 0f
	private var to = 0f
	private var lastFrom = 0f
	private var lastTo = 0f

	/** Of the ribbon, in this frame. */
	private var radius = WHEEL_RADIUS

	/** What to do, or null in [Mode.OFF]. Holding an angle first takes getting there. */
	fun instruction(pitch: Float): Instruction? {
		val range = range ?: return null
		val instruction = if (mode == Mode.GLIDE) Instruction.HOLD else guide.instruction
		return when {
			warning != null -> Instruction.CLIMB
			instruction != Instruction.HOLD -> instruction
			pitch < range.start - NEAR -> Instruction.DESCEND
			pitch > range.endInclusive + NEAR -> Instruction.CLIMB
			else -> Instruction.HOLD
		}
	}

	/** The angles to look at, positive down, or null in [Mode.OFF]. */
	val range: ClosedFloatingPointRange<Float>?
		get() = when (mode) {
			Mode.OFF -> null
			else if warning != null -> TerrainWarning.CLIMB_RANGE
			Mode.SPEED -> guide.from..guide.to
			Mode.GLIDE -> ElytraGuide.FLAT
		}

	/** Why the mode cannot do its thing right now, or null when it can. */
	val alert: ElytraGuide.Alert? get() = if (hasTurns) guide.alert else null

	/** The red sign under the instruction, only the most urgent one. A crash that is coming is above all of these, and takes the place of the instruction. */
	val sign: String?
		get() = if (warning != null) null else if (stall.isStalling) "STALL" else alert?.text

	/** The name of the mode, in parentheses while it cannot do its thing: an [alert], or gaining height before going fast. */
	val modeName: String
		get() {
			val name = if (mode == Mode.SPEED) paceName else mode.label
			return if (alert != null || mode == Mode.SPEED && pace > 0 && !guide.isFast) "($name)" else name
		}

	/** How close the next turn is, from 0 to 1. Null in modes without turns and while holding. */
	val nextTurn: Float? get() = if (hasTurns) guide.turn else null

	/** Whether a firework could give height. It goes by how the player flies, not by whether they have any. */
	val canBoost: Boolean
		get() = if (hasTurns) guide.canBoost else speed <= ElytraGuide.FIREWORK_SPEED

	private val hasTurns: Boolean get() = mode == Mode.SPEED

	val numbersPart = HudPart(
		"elytra_numbers", "Elytra numbers", isOn = { enabled },
		// As wide as it gets, which is with the mode in parentheses.
		size = { Minecraft.getInstance().font.let { it.width("(Height)") + COLUMN_GAP + it.width("00 m/s") } to 2 * LINE + 7 },
		// As far left of the crosshair as the angle is right of it, and halfway the instruction.
		home = { screenWidth, screenHeight, width, height ->
			screenWidth / 2 - (screenHeight * ANGLE_PART).roundToInt() - width to
				instructionPart.home(screenWidth, screenHeight).let { it.top() + ((20 * plateSize()).roundToInt() - height) / 2 }
		},
		sample = { graphics, part ->
			drawNumbers(graphics, Minecraft.getInstance().font, part, if (mode == Mode.SPEED) paceName else mode.label, modeColor, Numbers(30.0, 98, 159, 126, Tops.Trend.HIGHER, ElytraTime(378, exact = true)), 0f)
		},
	)

	val anglePart = HudPart(
		"elytra_angle", "Elytra angle", isOn = { enabled },
		size = { screenHeight -> POINTER + BAND + 6 + Minecraft.getInstance().font.width("-90.00°") to 2 * radius(screenHeight) },
		home = { screenWidth, screenHeight, _, height -> screenWidth / 2 + (screenHeight * ANGLE_PART).roundToInt() to screenHeight / 2 - height / 2 },
		sample = { graphics, part ->
			val font = Minecraft.getInstance().font
			drawPitch(graphics, font, part, 40f)
			drawRibbon(graphics, font, part.left() + POINTER, part.top() + radius, 40f, 34f..46f, inside = true)
		},
	)

	val instructionPart = HudPart(
		"elytra_instruction", "Elytra instruction", isOn = { enabled },
		size = {
			val plate = (Minecraft.getInstance().font.width("DESCEND") + 11 + BoostIcon.ROOM) * plateSize()
			// Also in the modes without the slider, or the instruction would move when the mode changes.
			max(plate.roundToInt(), PaceSlider.WIDTH) to (20 * plateSize()).roundToInt() + SLIDER_GAP + PaceSlider.HEIGHT
		},
		home = { screenWidth, screenHeight, width, height ->
			screenWidth / 2 - width / 2 to min(screenHeight / 2 + (screenHeight * BELOW_PART).roundToInt(), screenHeight - HOTBAR - height)
		},
		sample = { graphics, part ->
			val below = plate(graphics, Minecraft.getInstance().font, "DESCEND", middle(part), part.top(), Colors.GREEN_DARK, Colors.GREEN, turn = 0.4f, canBoost = false)
			PaceSlider.draw(graphics, middle(part), below + SLIDER_GAP, pace.toFloat(), visible = 1.0)
		},
	)

	val wearPart = HudPart(
		"elytra_wear", "Elytra low alert", isOn = { enabled && wearSign },
		size = { Minecraft.getInstance().font.width("ELYTRA LOW ~0:59") + 11 to 15 },
		// Under the alerts, with room for one.
		home = { screenWidth, _, width, _ -> screenWidth / 2 - width / 2 to Alerts.TOP + Alerts.STEP * max(1, Alerts.count) },
		sample = { graphics, part -> drawWear(graphics, Minecraft.getInstance().font, part, ElytraTime(45, exact = true)) },
	)

	fun register() {
		ClientTickEvents.END_CLIENT_TICK.register(::tick)
		HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, Wisp.id("elytra"), GuardedElement("Elytra flight directors") { graphics, delta ->
			val minecraft = Minecraft.getInstance()
			val player = minecraft.player
			if (gliding && isShown && player != null && !HudLayout.isOpen) draw(graphics, minecraft.font, player, delta.getGameTimeDeltaPartialTick(true))
		})
	}

	private fun tick(minecraft: Minecraft) {
		val player = minecraft.player
		val starting = !gliding
		gliding = enabled && MasterSwitch.allowsSafe && player != null && player.isFallFlying
		if (!gliding || player == null || minecraft.isPaused) return

		val sneak = minecraft.options.keyShift.isDown
		if (starting) {
			guide.start()
			tops.start(player.y)
			terrain.reset()
			stall.reset()
			switchOnRelease = false
			isShown = false
			glidingTicks = 0
			clarity = 0.0
			clearest = 1.0
		} else if (sneakSwitches && isShown) {
			// With sneaking set to toggle, every press changes the key's state and none is a release.
			val toggles = minecraft.options.toggleCrouch().get()
			if (sneak != sneaking && (sneak || toggles)) switchOnRelease = true
			// Only on letting go, because until then it can still be for scrolling.
			if (switchOnRelease && (if (toggles) !minecraft.hasShiftDown() else !sneak)) {
				switchOnRelease = false
				mode = Mode.entries[(mode.ordinal + 1) % Mode.entries.size]
			}
		}
		sneaking = sneak

		speed = player.deltaMovement.length() * TICKS_PER_SECOND
		if (!isShown && (++glidingTicks >= SHORT_GLIDE || speed > SLOW_GLIDE)) {
			isShown = true
			slider.show()
		}
		tops.update(player.y, player.deltaMovement.y)
		time = ElytraTime.of(player)
		PathMarker.tick(player.deltaMovement, starting)
		val ground = groundBelow(player)
		height = ground?.let { (player.y - it).roundToInt() }

		lastClarity = clarity
		val near = ground?.let { ((CLEAR_ABOVE - (player.y - it)) / (CLEAR_ABOVE - GONE_BELOW)).coerceIn(0.0, 1.0) } ?: 0.0
		val slow = ((CLEAR_SPEED - speed) / (CLEAR_SPEED - FAINT_SPEED)).coerceIn(0.0, 1.0)
		clearest = if (speed > CLEAR_SPEED) 1.0 else min(clearest, 1 - near * slow)
		if (isShown) clarity += (clearest - clarity).coerceIn(-CLARITY_STEP, CLARITY_STEP)

		// Also in the other modes, so that it knows where the player is when it is switched on.
		val room = player.y - max(ground ?: player.level().minY.toDouble(), groundAhead(player))
		guide.update(speed, player.deltaMovement.y * TICKS_PER_SECOND, room, pace)
		if (terrainSign) terrain.update(flight(player)) else terrain.reset()
		if (warning != null) guide.pullUp()
		if (stallSign) stall.update(player.xRot, player.deltaMovement.horizontalDistance() * TICKS_PER_SECOND, player.deltaMovement.y * TICKS_PER_SECOND, height)
		else stall.reset()
		val wanted = range ?: return
		lastFrom = from
		lastTo = to
		from = if (starting) wanted.start else Mth.approach(from, wanted.start, SLIDE)
		to = if (starting) wanted.endInclusive else Mth.approach(to, wanted.endInclusive, SLIDE)
	}

	/** The mouse wheel, [up] or down. With Shift in the air it moves the slider, and true keeps it from changing the hotbar slot. */
	@JvmStatic
	fun onScroll(up: Boolean): Boolean {
		if (!gliding || !isShown || mode != Mode.SPEED || !Minecraft.getInstance().hasShiftDown()) return false
		switchOnRelease = false
		pace += if (up) 1 else -1
		slider.onMove()
		return true
	}

	private val modeColor: Int get() = if (mode == Mode.SPEED) paceColor else mode.color

	private fun flight(player: LocalPlayer): TerrainWarning.Flight {
		val at = player.position()
		val movement = player.deltaMovement
		// Slow Falling, as the game does it.
		val gravity = if (movement.y <= 0 && player.hasEffect(MobEffects.SLOW_FALLING)) min(player.gravity, 0.01) else player.gravity
		return TerrainWarning.Flight(at.x, at.y, at.z, movement.x, movement.y, movement.z, player.xRot, player.yRot, gravity)
	}

	/** What is on a straight line, for [TerrainWarning]. Where the world is not loaded there is nothing. */
	private fun hit(x: Double, y: Double, z: Double, toX: Double, toY: Double, toZ: Double): TerrainWarning.Surface? {
		val player = Minecraft.getInstance().player ?: return null
		val hit = player.level().clip(ClipContext(Vec3(x, y, z), Vec3(toX, toY, toZ), ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, player))
		if (hit.type == HitResult.Type.MISS) return null
		val fluid = player.level().getFluidState(hit.blockPos)
		return when {
			fluid.`is`(FluidTags.LAVA) -> TerrainWarning.Surface.LAVA
			!fluid.isEmpty -> TerrainWarning.Surface.WATER
			hit.direction == Direction.UP -> TerrainWarning.Surface.TOP
			hit.direction == Direction.DOWN -> TerrainWarning.Surface.BOTTOM
			else -> TerrainWarning.Surface.SIDE
		}
	}

	private fun groundBelow(player: LocalPlayer): Double? {
		val level = player.level()
		val end = player.position().with(Direction.Axis.Y, level.minY.toDouble())
		val hit = level.clip(ClipContext(player.position(), end, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, player))
		return if (hit.type == HitResult.Type.MISS) null else hit.location.y
	}

	/** The highest ground on the way of the next dive. Under a roof, as in the Nether, there is no quick way to tell. */
	private fun groundAhead(player: LocalPlayer): Double {
		val level = player.level()
		val nothing = level.minY.toDouble()
		fun surface(x: Double, z: Double) = level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z)).toDouble()
		if (surface(player.x, player.z) > player.y) return nothing

		val movement = player.deltaMovement
		val horizontal = movement.horizontalDistance()
		if (horizontal < 0.05) return nothing
		return (STEP..LOOK_AHEAD step STEP).maxOf { distance ->
			surface(player.x + movement.x / horizontal * distance, player.z + movement.z / horizontal * distance)
		}
	}

	private fun draw(graphics: GuiGraphicsExtractor, font: Font, player: LocalPlayer, partialTick: Float) {
		val screenWidth = graphics.guiWidth()
		val screenHeight = graphics.guiHeight()
		val pitch = player.getViewXRot(partialTick)

		val values = Numbers(speed, Mth.floor(player.y), height, Mth.floor(tops.height), tops.trend, time)
		drawNumbers(graphics, font, numbersPart.place(screenWidth, screenHeight), modeName, modeColor, values, nextTurn ?: 0f)

		val angles = anglePart.place(screenWidth, screenHeight)
		drawPitch(graphics, font, angles, pitch)

		val plate = instructionPart.place(screenWidth, screenHeight)
		var below = plate.top()
		val warning = warning
		val clear = Mth.lerp(partialTick.toDouble(), lastClarity, clarity)
		// Fainter than this the game draws text as if it were solid.
		val instruction = if (clear < FAINTEST) null else instruction(pitch)
		if (warning != null) {
			// In every mode, also the one without instructions.
			below = plate(graphics, font, warning.text, middle(plate), plate.top(), Colors.RED_DARK, Colors.RED) + 4
			range?.let { drawRibbon(graphics, font, angles.left() + POINTER, angles.top() + radius, pitch, Mth.lerp(partialTick, lastFrom, from)..Mth.lerp(partialTick, lastTo, to), pitch in it) }
		} else if (instruction != null) {
			val shown = Mth.lerp(partialTick, lastFrom, from)..Mth.lerp(partialTick, lastTo, to)
			val inside = pitch in shown
			// Gliding is only holding one angle, and the ribbon says that by itself.
			if (mode != Mode.GLIDE) below = plate(
				graphics, font, instruction.name, middle(plate), plate.top(),
				if (inside) Colors.GREEN_DARK else Colors.MAIN_DARK, if (inside) Colors.GREEN else Colors.MAIN, nextTurn, canBoost, clear,
			) + 4
			drawRibbon(graphics, font, angles.left() + POINTER, angles.top() + radius, pitch, shown, inside, clear)
			drawNext(graphics, font, angles.left() + POINTER, angles.top() + radius, pitch, shown, clear)
		}
		val sign = if (clear < FAINTEST) null else sign
		var alertFits = true
		if (mode == Mode.SPEED) {
			// In a small window the name of the held item is right under it, and this is when one reaches for a firework. Then
			// the alert takes the place of the slider, but not while that is being used.
			val fits = below + PaceSlider.HEIGHT + SLIDER_GAP + 15 <= screenHeight - HOTBAR
			val isHeld = Minecraft.getInstance().hasShiftDown()
			if (sign == null || fits || isHeld || slider.wasMoved) {
				// To scroll, it has to be there at any height.
				slider.draw(graphics, middle(plate), below, isHeld, if (isHeld || slider.wasMoved) 1.0 else clear)
				below += PaceSlider.HEIGHT + SLIDER_GAP
				alertFits = fits
			}
		}
		if (alertFits) sign?.let { sign(graphics, font, it, middle(plate), below, Colors.RED_DARK, Colors.RED, visible = clear) }
		time?.takeIf { wearSign && it.seconds < LOW_TIME }?.let { drawWear(graphics, font, wearPart.place(screenWidth, screenHeight), it) }
		PathMarker.draw(graphics, partialTick)
	}

	/** Says that the elytra is almost worn out, and how long it still lasts. */
	private fun drawWear(graphics: GuiGraphicsExtractor, font: Font, part: ScreenRectangle, time: ElytraTime) {
		val urgent = time.seconds < URGENT_TIME
		sign(graphics, font, "ELYTRA LOW $time", middle(part), part.top(), if (urgent) Colors.RED_DARK else Colors.ORANGE_DARK, if (urgent) Colors.RED else Colors.ORANGE)
	}

	/** What the numbers beside the crosshair say. */
	private class Numbers(val speed: Double, val y: Int, val height: Int?, val top: Int, val trend: Tops.Trend, val time: ElytraTime?)

	/** The mode and the numbers in two columns: speed, heights, and under those what the elytra has left. [turn] is how close the next turn is. */
	private fun drawNumbers(graphics: GuiGraphicsExtractor, font: Font, part: ScreenRectangle, mode: String, modeColor: Int, values: Numbers, turn: Float) {
		if (!numbers) {
			graphics.text(font, mode, part.lineUp(font.width(mode), graphics.guiWidth()), part.top(), modeColor)
			return
		}
		// The second column stays where it is, and the first is as close to it as its widest text allows.
		val y = "Y ${values.y}"
		val time = values.time?.toString().orEmpty()
		val right = part.right() - font.width("00 m/s")
		val left = right - COLUMN_GAP - listOf(mode, y, time).maxOf(font::width)
		val top = part.top()
		graphics.text(font, mode, left, top, modeColor)
		graphics.text(font, "${values.speed.roundToInt()} m/s", right, top, turnColor(turn))

		graphics.text(font, y, left, top + LINE, Colors.TEXT)
		graphics.text(font, values.height?.toString() ?: "-", right + SYMBOL, top + LINE, Colors.TEXT)
		shaded(graphics) { color -> triangle(graphics, right + 3, top + LINE + 2, 1, color) }

		values.time?.let { graphics.text(font, time, left, top + 2 * LINE, timeColor(it.seconds)) }
		val trend = when (values.trend) {
			Tops.Trend.NONE -> Colors.TEXT
			Tops.Trend.HIGHER -> Colors.GREEN_VIVID
			Tops.Trend.LOWER -> Colors.RED_VIVID
		}
		graphics.text(font, "${values.top}", right + SYMBOL, top + 2 * LINE, trend)
		shaded(graphics, trend) { color ->
			graphics.fill(right, top + 2 * LINE, right + 7, top + 2 * LINE + 1, color)
			triangle(graphics, right + 3, top + 2 * LINE + 2, 1, color)
		}
	}

	/** The exact angle, where the ribbon has its pointer. It stays there when the ribbon is gone. */
	private fun drawPitch(graphics: GuiGraphicsExtractor, font: Font, part: ScreenRectangle, pitch: Float) {
		// The game counts down as positive, a graph would not.
		val text = degrees(-pitch, decimals = 2)
		radius = radius(graphics.guiHeight())
		graphics.text(font, text, part.left() + POINTER + BAND + 6, part.top() + radius - 3, Colors.TEXT)
	}

	/** Never as minus zero. */
	private fun degrees(angle: Float, decimals: Int): String =
		String.format(Locale.ROOT, "%.${decimals}f°", angle).let { if (it.any { digit -> digit in '1'..'9' }) it else it.removePrefix("-") }

	private fun middle(part: ScreenRectangle): Int = part.left() + part.width() / 2

	// A small GUI scale or a large window has room to spare.
	private fun radius(screenHeight: Int): Int = max(WHEEL_RADIUS, (screenHeight * WHEEL_PART).roundToInt())

	/** One and a half times as large, or the nearest size at which the letters stay sharp. */
	private fun plateSize(): Float = Minecraft.getInstance().window.guiScale.let { (it * 1.5).roundToInt().toFloat() / it }

	/** The instruction and whether to use a firework, larger, with a bar under it that fills up until the next turn. Returns where it ends. */
	private fun plate(graphics: GuiGraphicsExtractor, font: Font, text: String, x: Int, top: Int, fill: Int, edge: Int, turn: Float? = null, canBoost: Boolean? = null, visible: Double = 1.0): Int {
		val size = plateSize()
		graphics.pose().pushMatrix()
		graphics.pose().translate(x.toFloat(), top.toFloat())
		graphics.pose().scale(size, size)
		val width = sign(graphics, font, text, 0, 0, fill, edge, room = if (canBoost == null) 0 else BoostIcon.ROOM, visible = visible)
		if (canBoost != null) BoostIcon.draw(graphics, width - width / 2 - 1, 1, canBoost, visible)
		if (turn != null) {
			val left = -width / 2
			graphics.fill(left, 17, left + width, 20, faded(SHADOW, visible))
			graphics.fill(left + 1, 18, left + 1 + ((width - 2) * turn).roundToInt(), 19, faded(turnColor(turn), visible))
		}
		graphics.pose().popMatrix()
		return top + ((if (turn == null) 15 else 20) * size).roundToInt()
	}

	private fun timeColor(seconds: Int): Int = when {
		seconds < URGENT_TIME -> Colors.RED_VIVID
		seconds < LOW_TIME -> Colors.ORANGE_VIVID
		seconds < 120 -> Colors.YELLOW_VIVID
		else -> Colors.TEXT
	}

	/** White, then yellow, then orange as the next turn gets closer. */
	private fun turnColor(turn: Float): Int = when {
		turn >= NOW -> Colors.ORANGE_VIVID
		turn >= SOON -> Colors.YELLOW_VIVID
		else -> Colors.TEXT
	}

	/** Height of an angle on the ribbon, from its middle. It is a wheel seen from the side, so the ends turn away. */
	private fun row(angle: Float, pitch: Float): Double =
		radius * sin(((angle - pitch) * TURN_PER_DEGREE).coerceIn(-PI / 2, PI / 2))

	/** Where an angle lies: 0 on the ribbon, -1 above it and 1 below it. */
	private fun side(range: ClosedFloatingPointRange<Float>, pitch: Float): Int = when {
		range.endInclusive < pitch - REACH -> -1
		range.start > pitch + REACH -> 1
		else -> 0
	}

	/** The range and a few faint ticks, fading out at the top and bottom, and the middle of the range as a number. */
	private fun drawRibbon(graphics: GuiGraphicsExtractor, font: Font, x: Int, y: Int, pitch: Float, range: ClosedFloatingPointRange<Float>, inside: Boolean, clear: Double = 1.0) {
		val fill = if (inside) Colors.GREEN_DARK else Colors.MAIN_DARK
		val edge = if (inside) Colors.GREEN else Colors.MAIN
		val marked = (-radius until radius).associateWith { asin((it + 0.5) / radius) }
			.filter { (_, turn) -> (pitch + turn / TURN_PER_DEGREE).toFloat() in range }
		for ((row, turn) in marked) {
			val visible = 0.9 * cos(turn) * clear
			val end = row - 1 !in marked || row + 1 !in marked
			graphics.fill(x, y + row, x + BAND, y + row + 1, faded(edge, visible))
			if (!end) graphics.fill(x + 1, y + row, x + BAND - 1, y + row + 1, faded(fill, visible))
		}

		// Only there to show the ribbon moving, so they stay faint and off the range.
		for (mark in -90..90 step 10) {
			val turn = (mark - pitch) * TURN_PER_DEGREE
			if (turn <= -PI / 2 || turn >= PI / 2 || mark.toFloat() in range.start - 1..range.endInclusive + 1) continue
			val visible = 0.6 * cos(turn) * clear
			// Moved by parts of a pixel, or the ribbon would shake at every small turn.
			graphics.pose().pushMatrix()
			graphics.pose().translate(x.toFloat(), (y + radius * sin(turn)).toFloat())
			graphics.fill(1, 1, TICK + 1, 2, faded(SHADOW, visible))
			graphics.fill(0, 0, TICK, 1, faded(Colors.TEXT, visible))
			graphics.pose().popMatrix()
		}

		val side = side(range, pitch)
		if (side == 0) {
			angle(graphics, font, range, x, y + row(middle(range), pitch), y, faded(Colors.TEXT, clear))
		} else {
			// Too far away to be on the ribbon: which way to look.
			val tip = y + side * (radius + 11)
			shaded(graphics, Colors.ORANGE_VIVID, clear) { color -> triangle(graphics, x + BAND / 2, tip, -side, color, 6) }
			angle(graphics, font, range, x, (tip - side * 3).toDouble(), y, faded(Colors.ORANGE_VIVID, clear))
		}

		// The pointer, on the side of the crosshair.
		shaded(graphics, visible = clear) { color -> for (column in 0..3) graphics.fill(x - 3 - column, y - column, x - 2 - column, y + column + 1, color) }
	}

	private fun middle(range: ClosedFloatingPointRange<Float>) = (range.start + range.endInclusive) / 2

	/** The middle of a range as a number beside it, unless the player's own angle in the middle of the ribbon is in the way. */
	private fun angle(graphics: GuiGraphicsExtractor, font: Font, range: ClosedFloatingPointRange<Float>, x: Int, at: Double, y: Int, color: Int) {
		if (abs(at - y) < 10) return
		graphics.pose().pushMatrix()
		graphics.pose().translate((x + BAND + 6).toFloat(), (at - 3).toFloat())
		graphics.text(font, degrees(-middle(range), decimals = 1), 0, 0, color)
		graphics.pose().popMatrix()
	}

	/**
	 * Where the range goes at the next turn, coming up as the turn gets closer: a white outline, or a
	 * white arrow when it is not on the ribbon yet.
	 */
	private fun drawNext(graphics: GuiGraphicsExtractor, font: Font, x: Int, y: Int, pitch: Float, range: ClosedFloatingPointRange<Float>, clear: Double) {
		val turn = nextTurn ?: return
		val next = guide.next ?: return
		val strength = 0.9 * ((turn - 0.5) / 0.3).coerceIn(0.0, 1.0) * clear
		if (strength < FAINTEST) return

		val top = row(next.start, pitch).roundToInt()
		val bottom = row(next.endInclusive, pitch).roundToInt()
		if (bottom - top >= SMALLEST_OUTLINE) {
			shaded(graphics, Colors.TEXT, strength) { color -> graphics.outline(x, y + top, BAND, bottom - top, color) }
			val at = row(middle(next), pitch)
			if (abs(at - row(middle(range), pitch)) >= 10) angle(graphics, font, next, x, y + at, y, faded(Colors.TEXT, strength))
			return
		}
		// The orange arrow is about now, so it goes first.
		if (side(range, pitch) != 0) return
		val side = if (next.start > pitch) 1 else -1
		val tip = y + side * (radius + 10)
		shaded(graphics, Colors.TEXT, strength) { color -> triangle(graphics, x + BAND / 2, tip, -side, color, 5) }
		angle(graphics, font, next, x, (tip - side * 2).toDouble(), y, faded(Colors.TEXT, strength))
	}

	private const val TICKS_PER_SECOND = 20

	/** Seconds the elytra still lasts when it is time to land, and when it is almost too late. */
	private const val LOW_TIME = 60
	private const val URGENT_TIME = 30

	/** Degrees per tick. */
	private const val SLIDE = 12f

	/** In pixels. A flatter outline at the edge of the wheel says nothing. */
	private const val SMALLEST_OUTLINE = 8

	/** From these parts of the way on, the turn is getting close, and about to come. */
	private const val SOON = 0.7f
	private const val NOW = 0.85f

	/** Degrees beside the range that still count as holding it. */
	private const val NEAR = 5f

	/** In blocks. At full speed that is less than 4 seconds away. */
	private const val LOOK_AHEAD = 200
	private const val STEP = 8

	/** Half the size of the ribbon: this part of the height of the screen, but never smaller than [WHEEL_RADIUS]. */
	private const val WHEEL_PART = 0.13
	private const val WHEEL_RADIUS = 48

	/** From the middle of the screen to the ribbon, as a part of its height. */
	private const val ANGLE_PART = 0.223

	/** From the middle of the screen down to the instruction, as a part of its height. That is where the ribbon beside it ends. */
	private const val BELOW_PART = 0.16

	/** From the bottom of the screen up to the name of the held item, with everything under it. */
	const val HOTBAR = 60

	/** From one number to the next. */
	private const val LINE = 11

	/** A glide shorter than this, in ticks, and slower than this, in blocks per second, is not a flight yet. */
	private const val SHORT_GLIDE = 40
	private const val SLOW_GLIDE = 15.0

	/** In blocks above the ground: from where to where the instruction fades until it is gone. Then how much that changes in one tick at most. */
	private const val CLEAR_ABOVE = 10.0
	private const val GONE_BELOW = 5.0
	private const val CLARITY_STEP = 0.1

	/** In blocks per second: up to the first it fades fully close to the ground, and from the second on not at all. Well below the 34 of a firework, or it would come and go when flying over trees with those. */
	private const val FAINT_SPEED = 20.0
	private const val CLEAR_SPEED = 25.0
	private const val FAINTEST = 0.05

	/** Between the two columns of numbers. */
	private const val COLUMN_GAP = 7

	/** Room for the symbol before a height, and for the pointer beside the ribbon. */
	private const val SYMBOL = 10
	private const val POINTER = 6

	/** Width of the marked range. */
	private const val BAND = 12
	private const val TICK = 5

	/** How much of the wheel a degree takes, in radians. In the middle it comes to 2 pixels or more. */
	private const val TURN_PER_DEGREE = 2.0 / WHEEL_RADIUS

	/** From the instruction to the slider. */
	private const val SLIDER_GAP = 4

	/** How many degrees up and down the ribbon shows. The last few are too faint to count. */
	private const val REACH = PI / 2 / TURN_PER_DEGREE - 4
}
