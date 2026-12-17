package net.jerryxf.wisp.client

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.command.WispCommand
import net.jerryxf.wisp.client.net.PacketDelay
import net.jerryxf.wisp.client.render.BlockMarks
import net.jerryxf.wisp.client.render.EntityEsp
import net.jerryxf.wisp.client.render.WorldRender
import org.spongepowered.asm.mixin.MixinEnvironment

object WispClient : ClientModInitializer {
	override fun onInitializeClient() {
		WorldRender.register(EntityEsp)
		WorldRender.register(BlockMarks)

		// Delayed packets are released every tick and, for finer timing, every rendered frame.
		ClientTickEvents.START_CLIENT_TICK.register { PacketDelay.pump() }
		WorldRender.register { PacketDelay.pump() }
		ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> PacketDelay.clear() }

		WispCommand.register()

		// Dev check, see README: `./gradlew runClient -Paudit` applies every mixin of every loaded
		// mod right away, so a broken injection fails here instead of when its class first loads.
		if (System.getProperty("wisp.audit") != null) {
			ClientLifecycleEvents.CLIENT_STARTED.register { client ->
				MixinEnvironment.getCurrentEnvironment().audit()
				Wisp.logger.info("Mixin audit passed")
				client.stop()
			}
		}

		Wisp.logger.info("Wisp ready: /wisp for status")
	}
}
