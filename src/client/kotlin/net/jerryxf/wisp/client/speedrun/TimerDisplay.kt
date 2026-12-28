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

/** The times of [RunTimer] on the screen: the one in the game large, the real one under it, and the splits with how they compare. */
object TimerDisplay {
	private const val WIDTH = 140
	private const val LINE = 10
	private const val HEAD = 14
	private const val PAD = 3

	val part = HudPart(
		"timer", "Speedrun timer", isOn = { RunTimer.enabled },
		size = { WIDTH to 2 * PAD + HEAD + (if (RunTimer.showReal) LINE else 0) + (if (RunTimer.showSplits) Split.entries.size * LINE + 2 else 0) - 2 },
		// Below the icons of potions.
		home = { screenWidth, _, width, _ -> screenWidth - width - 4 to 56 },
		sample = { graphics, place -> draw(graphics, place, sample, sampleBest, sample.realMs) },
	)

	private val sampleBest = Run().apply {
		for ((index, split) in Split.entries.withIndex()) splits[split] = RunTime(3000L + index * 3600, 0)
	}
	private val sample = Run().apply {
		ticks = 9_724
		realMs = 512_300
		for ((index, split) in Split.entries.take(3).withIndex()) splits[split] = RunTime(2_890L + index * 3400, 0)
	}

	fun register() = HudElementRegistry.addLast(Wisp.id("timer"), GuardedElement("Speedrun timer") { graphics, _ ->
		if (!RunTimer.enabled || !MasterSwitch.allowsSafe || HudLayout.isOpen || Minecraft.getInstance().debugOverlay.showDebugScreen()) return@GuardedElement
		val run = RunTimer.run ?: return@GuardedElement
		draw(graphics, part.place(graphics.guiWidth(), graphics.guiHeight()), run, RunTimer.compared(run), RunTimer.realMs(run))
	})

	private fun draw(graphics: GuiGraphicsExtractor, place: ScreenRectangle, run: Run, best: Run?, realMs: Long) {
		val font = Minecraft.getInstance().font
		val left = place.left() + PAD
		val right = place.right() - PAD
		graphics.fill(place.left(), place.top(), place.right(), place.bottom(), BACKGROUND)
		fun atRight(text: String, x: Int, y: Int, color: Int) = graphics.text(font, text, x - font.width(text), y, color)

		var top = place.top() + PAD
		val color = when (run.state) {
			Run.State.RUNNING -> Colors.TEXT
			Run.State.STOPPED -> Colors.YELLOW_VIVID
			Run.State.FINISHED -> Colors.GREEN_VIVID
		}
		graphics.text(font, if (run.state == Run.State.STOPPED) "Stopped" else "In game", left, top + 2, Colors.TEXT_MUTED)
		val main = timeText(run.ticks * TICK_MS)
		graphics.pose().pushMatrix()
		graphics.pose().translate(right - font.width(main) * SCALE, top.toFloat())
		graphics.pose().scale(SCALE, SCALE)
		graphics.text(font, main, 0, 0, color)
		graphics.pose().popMatrix()
		top += HEAD
		if (RunTimer.showReal) {
			graphics.text(font, "Real", left, top, Colors.TEXT_MUTED)
			atRight(timeText(realMs), right, top, Colors.TEXT_MUTED)
			top += LINE
		}
		if (!RunTimer.showSplits) return
		graphics.horizontalLine(left, right - 1, top, Colors.LINE)
		top += 3
		for (split in Split.entries) {
			val time = run.splits[split]
			val then = best?.splits?.get(split)
			graphics.text(font, split.label, left, top, if (time != null) Colors.TEXT else Colors.TEXT_MUTED)
			// Of what is still to come, when the best run was there.
			val text = (time ?: then)?.let { timeText(it.ticks * TICK_MS, tenths = false) } ?: "-"
			atRight(text, right, top, if (time != null) Colors.TEXT else Colors.TEXT_MUTED)
			if (time != null && then != null) {
				val difference = (time.ticks - then.ticks) * TICK_MS
				atRight(differenceText(difference), right - TIME_WIDTH, top, if (difference <= 0) Colors.GREEN_VIVID else Colors.RED_VIVID)
			}
			top += LINE
		}
	}

	private const val SCALE = 1.5f

	/** Room for `1:23:45`. */
	private const val TIME_WIDTH = 42
	private const val BACKGROUND = 0x90121212.toInt()
}
