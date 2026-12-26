package net.jerryxf.wisp.test

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.events.ContainerEventHandler
import net.minecraft.client.gui.components.events.GuiEventListener
import java.nio.file.Files
import java.nio.file.Path

/** `./gradlew runClientGameTest -Ponly=elytra` runs one test instead of all. */
internal fun isSelected(name: String): Boolean = System.getProperty("wisp.only").let { it == null || it == name }

/** Moves the mouse to the widget with this text and clicks it. [index] picks one when several share the text. */
internal fun ClientGameTestContext.click(text: String, index: Int = 0) {
	val (x, y) = fromClient { client ->
		val widget = client.gui.screen()!!.children().flatMap(::widgets).filter { it.isVisible && it.message.string == text }.getOrNull(index)
			?: error("no widget \"$text\" #$index on ${client.gui.screen()}")
		val scale = client.window.screenWidth.toDouble() / client.window.guiScaledWidth
		(widget.x + widget.width / 2) * scale to (widget.y + widget.height / 2) * scale
	}
	input.setCursorPos(x, y)
	input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT)
	waitTicks(2)
}

/** How many visible widgets have this text. */
internal fun ClientGameTestContext.count(text: String): Int =
	fromClient { client -> client.gui.screen()!!.children().flatMap(::widgets).count { it.isVisible && it.message.string == text } }

private fun widgets(element: GuiEventListener): List<AbstractWidget> =
	listOfNotNull(element as? AbstractWidget) + (element as? ContainerEventHandler)?.children().orEmpty().flatMap(::widgets)

// The Java signatures are generic over the exception type, which Kotlin cannot infer from a lambda.
internal fun ClientGameTestContext.onClient(action: (Minecraft) -> Unit) =
	runOnClient<RuntimeException> { action(it) }

internal fun <T> ClientGameTestContext.fromClient(function: (Minecraft) -> T): T =
	computeOnClient<T, RuntimeException> { function(it) }

/**
 * Saves the last frame the game drew on its own.
 *
 * `takeScreenshot` from the gametest API renders an extra frame by calling the renderer directly,
 * outside the scope in which vanilla collects per-frame gizmos, so nothing drawn with gizmos
 * (Wisp's shapes, vanilla's F3 debug renderers) shows up in it.
 */
internal fun ClientGameTestContext.liveScreenshot(name: String, keepCursor: Boolean = false): Path {
	// Out of the way, to show how the menu looks at rest. In the world this would turn the camera.
	if (!keepCursor && fromClient { it.gui.screen() != null }) input.setCursorPos(2.0, 2.0)
	// Notifications would cover the menu.
	onClient { it.gui.toastManager().clear() }
	waitTick()
	val file = fromClient { client ->
		val file = client.gameDirectory.toPath().resolve("screenshots").resolve("$name.png")
		Files.createDirectories(file.parent)
		Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget()) { image -> image.use { it.writeToFile(file) } }
		file
	}
	// The pixels are read back from the GPU asynchronously.
	waitFor({ Files.exists(file) }, 100)
	return file
}
