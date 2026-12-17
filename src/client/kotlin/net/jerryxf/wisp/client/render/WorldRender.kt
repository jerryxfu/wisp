package net.jerryxf.wisp.client.render

import net.jerryxf.wisp.Wisp
import net.minecraft.client.Camera
import net.minecraft.client.multiplayer.ClientLevel
import java.util.concurrent.CopyOnWriteArrayList

/** What a feature needs to place geometry in the world for the frame being extracted. */
class FrameContext(val level: ClientLevel, val camera: Camera, val partialTick: Float)

fun interface FrameListener {
	fun onFrame(frame: FrameContext)
}

/**
 * Per-frame hook for world-space drawing.
 *
 * Since 1.21.9 a frame has two phases: "extract" copies what is needed out of the level into
 * render states, then "render" draws those states without touching the level again. Features
 * here run at the end of extraction, where reading entities is allowed and where gizmos added
 * with [Draw] are still picked up for the same frame.
 *
 * Fired from `LevelExtractorMixin`.
 */
object WorldRender {
	private val listeners = CopyOnWriteArrayList<FrameListener>()
	private var failures = 0

	/** Frames dispatched so far; shown by `/wisp` so a dead hook is easy to spot. */
	@Volatile
	var frames = 0L
		private set

	fun register(listener: FrameListener) {
		listeners += listener
	}

	@JvmStatic
	fun dispatch(level: ClientLevel, camera: Camera, partialTick: Float) {
		frames++
		val frame = FrameContext(level, camera, partialTick)
		for (listener in listeners) {
			try {
				listener.onFrame(frame)
			} catch (e: Exception) {
				// A bug in a feature should not take the whole game down every frame.
				if (failures++ < 5) Wisp.logger.error("Frame listener {} failed", listener.javaClass.simpleName, e)
			}
		}
	}
}
