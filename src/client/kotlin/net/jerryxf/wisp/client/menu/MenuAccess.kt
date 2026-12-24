package net.jerryxf.wisp.client.menu

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.Screens
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.hud.LayoutScreen
import net.minecraft.client.KeyMapping
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.PauseScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/** The ways into [WispScreen]: a key, `/wisp menu` and a button on the pause screen. Mod Menu is in [ModMenuEntry]. */
object MenuAccess {
	val category: KeyMapping.Category = KeyMapping.Category.register(Wisp.id("main"))

	// Right Shift, the usual key for this, already opens Lunar's own menu.
	val key = KeyMapping("key.wisp.menu", InputConstants.KEY_J, category)

	private var requested: ((Screen?) -> Screen)? = null

	/** Opens the menu at the end of this tick. A command runs while the chat screen is still closing. */
	fun openSoon() {
		requested = ::WispScreen
	}

	/** The same for the screen where the parts of the display are moved. */
	fun openLayoutSoon() {
		requested = ::LayoutScreen
	}

	fun register() {
		KeyMappingHelper.registerKeyMapping(key)
		ClientTickEvents.END_CLIENT_TICK.register { client ->
			while (key.consumeClick()) openSoon()
			requested?.let { screen ->
				requested = null
				client.gui.setScreen(screen(client.gui.screen()))
			}
		}
		ScreenEvents.AFTER_INIT.register { client, screen, width, _ ->
			if (screen is PauseScreen && screen.showsPauseMenu()) {
				// In the corner, because other mods rearrange the buttons in the middle.
				Screens.getWidgets(screen).add(
					Button.builder(Component.literal("Wisp")) { client.gui.setScreen(WispScreen(screen)) }
						.bounds(width - 64, 4, 60, 20)
						.build()
				)
			}
		}
	}
}
