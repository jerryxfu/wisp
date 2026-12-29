package net.jerryxf.wisp.client.speedrun

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.textures.FilterMode
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.menu.Colors
import net.jerryxf.wisp.client.menu.MenuAccess
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.minecraft.client.Camera
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.culling.Frustum
import org.joml.Matrix4f
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/**
 * While its key is held, the world is drawn in a picture that is very narrow and extremely tall, as speedrunners do with their window. The
 * angle from top to bottom stays the same, so every pixel is a tiny part of a degree, also sideways. The whole picture is squeezed into the
 * middle of the screen, and its center is enlarged beside it, with the pixels numbered from the crosshair.
 *
 * `GameRendererMixin` swaps the pictures. The window keeps its size, so nothing else notices.
 */
object EyeZoom {
	const val WIDTH = 384
	private const val TALLEST = 16384

	/** From top to bottom, in degrees. What speedrunners set their field of view to for this. */
	const val FOV = 30f

	/** How much of the center is enlarged, in pixels of the tall picture. */
	private const val PIXELS = 18
	private const val ROWS = 2080

	private const val NAME = "Eye zoom"

	/** In blocks. Further than the game draws. */
	private const val FURTHEST = 4096f

	val key = KeyMapping("key.wisp.eye_zoom", InputConstants.KEY_Z, MenuAccess.category)

	var enabled = true

	/** How fast the mouse turns the view meanwhile, in percent. */
	var mouseSpeed = 2

	/** Where the line is, in pixels to the right of the crosshair. The arrow keys move it to the middle of the eye. */
	var line = 0
		private set

	/** The tall picture, only there while it is used. */
	@JvmStatic
	var target: RenderTarget? = null
		private set

	@JvmStatic
	val isActive: Boolean get() = target != null

	/** How many degrees sideways one pixel in the middle is. */
	val degreesPerPixel: Double get() = Math.toDegrees(atan(tan(Math.toRadians(FOV / 2.0)) / ((target?.height ?: TALLEST) / 2.0)))

	private val leftKey = KeyMapping("key.wisp.eye_line_left", InputConstants.KEY_LEFT, MenuAccess.category)
	private val rightKey = KeyMapping("key.wisp.eye_line_right", InputConstants.KEY_RIGHT, MenuAccess.category)

	fun register() {
		for (one in listOf(key, leftKey, rightKey)) KeyMappingHelper.registerKeyMapping(one)
		ClientTickEvents.END_CLIENT_TICK.register {
			var moved = 0
			while (leftKey.consumeClick()) moved--
			while (rightKey.consumeClick()) moved++
			if (moved != 0 && isActive) {
				line = (line + moved).coerceIn(-PIXELS / 2, PIXELS / 2)
				EyeThrows.onCorrected(line)
			}
		}
		// Below the rest of the display, which stays readable.
		HudElementRegistry.addFirst(Wisp.id("eye_zoom"), GuardedElement(NAME) { graphics, _ -> draw(graphics) })
	}

	/** Before anything of a frame is made, so that all of it agrees on whether there is a zoom. */
	@JvmStatic
	fun beginFrame() {
		val minecraft = Minecraft.getInstance()
		val wanted = enabled && MasterSwitch.allowsSafe && key.isDown && minecraft.level != null && minecraft.gui.screen() == null &&
			minecraft.options.cameraType.isFirstPerson && !minecraft.gui.hud.isHidden && NAME !in GuardedElement.failures
		if (wanted == isActive) return
		if (wanted) {
			line = 0
			EyeThrows.onZoom()
			val height = min(TALLEST, RenderSystem.getDevice().deviceInfo.limits().maxTextureSize())
			target = TextureTarget("Wisp eye zoom", WIDTH, height, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT)
		} else {
			target?.destroyBuffers()
			target = null
		}
	}

	/**
	 * The strip of the world that is in the picture, and above and below it as far as without the zoom. Null when there is none. The game
	 * itself goes on with a normal view to choose which chunks it draws: it only looks again after a turn, and there would be holes.
	 */
	@JvmStatic
	fun strip(camera: Camera): Frustum? {
		val target = target ?: return null
		val height = Math.toRadians(max(FOV, Minecraft.getInstance().options.fov().get().toFloat()).toDouble()).toFloat()
		val shape = Matrix4f().perspective(height, target.width.toFloat() / target.height, 0.05f, FURTHEST, false)
		val position = camera.position()
		return Frustum(camera.getViewRotationMatrix(Matrix4f()), shape).also { it.prepare(position.x, position.y, position.z) }
	}

	private fun draw(graphics: GuiGraphicsExtractor) {
		val target = target ?: return
		val picture = target.colorTextureView ?: return
		val sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)
		val width = graphics.guiWidth()
		val height = graphics.guiHeight()
		// All of the screen, because what is under it is still the picture of an earlier frame.
		graphics.fill(0, 0, width, height, BACKGROUND)

		val half = width / 10
		graphics.blit(picture, sampler, width / 2 - half, 0, width / 2 + half, height, 0f, 1f, 1f, 0f)

		// Whole pixels of the screen for every pixel of the picture.
		val cell = (width * 3 / 10 / PIXELS).coerceAtLeast(4)
		val left = (width / 2 - half - cell * PIXELS) / 2
		val right = left + cell * PIXELS
		val middle = left + cell * PIXELS / 2
		val top = height / 8
		val bottom = height - top
		val u = PIXELS / 2f / target.width
		val v = ROWS / 2f / target.height
		graphics.blit(picture, sampler, left, top, right, bottom, 0.5f - u, 0.5f + u, 0.5f + v, 0.5f - v)
		graphics.outline(left - 1, top - 1, right - left + 2, bottom - top + 2, Colors.MAIN)

		PieDisplay.drawBeside(graphics, width / 2 + half, width)
		val font = Minecraft.getInstance().font
		for (index in 0 until PIXELS) {
			val number = if (index < PIXELS / 2) PIXELS / 2 - index else index - PIXELS / 2 + 1
			val x = left + index * cell
			graphics.fill(x, height / 2 - 5, x + cell, height / 2 + 5, if (abs(number) % 2 == 0) Colors.MAIN else Colors.RED)
			val text = number.toString()
			if (font.width(text) <= cell) graphics.text(font, text, x + (cell - font.width(text) + 1) / 2, height / 2 - 4, Colors.TEXT_ON_MAIN, false)
		}
		if (line != 0) graphics.verticalLine(middle, top - 1, bottom, Colors.GRAY)
		graphics.verticalLine(middle + line * cell, top - 1, bottom, Colors.TEXT)
		if (!EyeThrows.enabled) return
		val moved = if (line == 0) "" else ", line ${abs(line)} to the ${if (line < 0) "left" else "right"}"
		val status = if (EyeThrows.isMeasured) "Eye ${EyeThrows.count} measured$moved" else "F3 + C measures$moved"
		graphics.text(font, status, left, top - 12, if (EyeThrows.isMeasured) Colors.GREEN else Colors.TEXT)
	}

	private const val BACKGROUND = 0xFF1B2A3A.toInt()
}
