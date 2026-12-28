package net.jerryxf.wisp.client.settings

import net.minecraft.client.Minecraft
import net.minecraft.client.server.IntegratedServer
import net.minecraft.world.level.storage.LevelResource

/** Tells worlds and servers apart, for what is kept separately for each. Client thread only. */
object CurrentWorld {
	private var server: IntegratedServer? = null
	private var serverId = ""

	/** Null outside of a world. */
	val id: String? get() {
		val minecraft = Minecraft.getInstance()
		if (minecraft.level == null) return null
		val own = minecraft.singleplayerServer ?: return "server ${ServerAccess.address ?: minecraft.currentServer?.name ?: "unknown"}"
		if (own !== server) {
			server = own
			// With the seed, because a new world can get the folder of one that was deleted.
			serverId = "world ${own.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().fileName} ${own.overworld().seed}"
		}
		return serverId
	}
}
