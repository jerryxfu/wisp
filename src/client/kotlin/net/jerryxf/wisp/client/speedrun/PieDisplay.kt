package net.jerryxf.wisp.client.speedrun

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.hud.HudLayout
import net.jerryxf.wisp.client.hud.HudPart
import net.jerryxf.wisp.client.menu.Colors
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.util.profiling.ProfileResults
import net.minecraft.util.profiling.ResultField
import java.util.Locale
import kotlin.math.exp

/**
 * The game's own pie chart of F3, opened at what it does to get the world ready to draw. Only what is in view counts, so when the part of the
 * block entities grows, there are some in that direction: the spawner of a stronghold, or chests. Beside it is how many entities are in view.
 */
object PieDisplay {
	var enabled = true

	/** Also without [EyeZoom]. */
	var always = false

	private const val ENTITIES = "entities"
	private const val BLOCK_ENTITIES = "blockEntities"

	private const val REST = "unspecified"

	/** Where that is in the game's list of what takes time. */
	private val PATH = listOf("root", "frame", "extract", "level").joinToString(ProfileResults.PATH_SEPARATOR.toString())

	/** The size of the game's chart, and how large it is here. */
	private const val CHART_WIDTH = 220
	private const val CHART_HEIGHT = 124
	private const val SCALE = 0.5f
	private const val LINE = 10
	private const val WIDTH = 118
	private const val HEIGHT = (CHART_HEIGHT * SCALE).toInt() + 3 * LINE + 6

	/** In percent, by name. Evened out a little, because they jump at every frame. */
	private val parts = LinkedHashMap<String, Double>()
	private var changedAt = 0L

	/** Whether the game should measure this frame. It costs a little, so only when it is shown. */
	@JvmStatic
	val isWanted: Boolean get() = enabled && MasterSwitch.allowsSafe && (always || EyeZoom.isActive) && Minecraft.getInstance().level != null

	/** How much of the time goes to block entities, in percent, or null when it is not measured. */
	val blockEntities: Double? get() = parts[BLOCK_ENTITIES]

	val part = HudPart(
		"pie", "Pie chart", isOn = { enabled && always },
		size = { WIDTH to HEIGHT },
		home = { screenWidth, screenHeight, width, height -> screenWidth - width - 4 to screenHeight - height - 30 },
		sample = { graphics, place -> draw(graphics, place, mapOf(ENTITIES to 39.0, BLOCK_ENTITIES to 4.0, REST to 57.0), 3, 54) },
	)

	fun register() = HudElementRegistry.addLast(Wisp.id("pie"), GuardedElement("Pie chart") { graphics, _ ->
		if (!always || !isWanted || EyeZoom.isActive || HudLayout.isOpen || Minecraft.getInstance().debugOverlay.showDebugScreen()) return@GuardedElement
		drawNow(graphics, part.place(graphics.guiWidth(), graphics.guiHeight()))
	})

	/** After every frame that was measured, and null after the others. */
	@JvmStatic
	fun onResults(results: ProfileResults?) {
		val fields = if (results == null || !isWanted) emptyList() else results.getTimes(PATH).drop(1)
		if (fields.isEmpty()) return parts.clear()
		val now = System.nanoTime()
		val share = if (parts.isEmpty()) 1.0 else 1 - exp(-(now - changedAt) / EVEN_NANOS)
		changedAt = now
		// All the rest is one part, or the two that matter get lost between a dozen others.
		val new = listOf(BLOCK_ENTITIES, ENTITIES).associateWith { name -> fields.firstOrNull { it.name == name }?.percentage ?: 0.0 }
		for ((name, percent) in new + (REST to 100 - new.values.sum())) parts[name] = (parts[name] ?: 0.0).let { it + (percent - it) * share }
	}

	/** In the middle of the room that [EyeZoom] leaves. */
	fun drawBeside(graphics: GuiGraphicsExtractor, left: Int, right: Int) {
		if (enabled) drawNow(graphics, ScreenRectangle((left + right - WIDTH) / 2, (graphics.guiHeight() - HEIGHT) / 2, WIDTH, HEIGHT))
	}

	private fun drawNow(graphics: GuiGraphicsExtractor, place: ScreenRectangle) {
		val extractor = Minecraft.getInstance().levelExtractor
		draw(graphics, place, parts, extractor.renderedEntityCount, extractor.totalEntityCount)
	}

	private fun draw(graphics: GuiGraphicsExtractor, place: ScreenRectangle, parts: Map<String, Double>, seen: Int, all: Int) {
		if (parts.isEmpty()) return
		val fields = parts.map { (name, percent) -> ResultField(name, percent, percent, 1) }.sorted()
		graphics.pose().pushMatrix()
		graphics.pose().translate(place.left() + (place.width() - CHART_WIDTH * SCALE) / 2, place.top().toFloat())
		graphics.pose().scale(SCALE, SCALE)
		graphics.profilerChart(fields, 0, 0, CHART_WIDTH, CHART_HEIGHT)
		graphics.pose().popMatrix()

		var top = place.top() + (CHART_HEIGHT * SCALE).toInt() + 6
		fun line(name: String, value: String, color: Int) {
			val font = Minecraft.getInstance().font
			graphics.text(font, name, place.left(), top, color)
			graphics.text(font, value, place.right() - font.width(value), top, color)
			top += LINE
		}
		// In the colors they have in the chart, which the game makes from the names.
		for ((name, label) in listOf(BLOCK_ENTITIES to "Block entities", ENTITIES to "Entities")) {
			line(label, String.format(Locale.ROOT, "%.1f%%", parts[name] ?: 0.0), OPAQUE or ResultField(name, 0.0, 0.0, 0).color)
		}
		line("In view", "$seen/$all", Colors.TEXT)
	}

	/** How fast the numbers follow. */
	private const val EVEN_NANOS = 250_000_000.0
	private const val OPAQUE = 0xFF000000.toInt()
}
