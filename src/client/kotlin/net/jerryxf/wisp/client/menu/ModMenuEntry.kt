package net.jerryxf.wisp.client.menu

import com.terraformersmc.modmenu.api.ConfigScreenFactory
import com.terraformersmc.modmenu.api.ModMenuApi

/** The settings button on Wisp's entry in Mod Menu. Only loaded by Mod Menu itself, which is optional. */
class ModMenuEntry : ModMenuApi {
	override fun getModConfigScreenFactory(): ConfigScreenFactory<*> = ConfigScreenFactory { parent -> WispScreen(parent) }
}
