package net.jerryxf.wisp.client

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.baritone.Baritone
import net.jerryxf.wisp.client.chat.ChatLock
import net.jerryxf.wisp.client.command.WispCommand
import net.jerryxf.wisp.client.flight.ElytraHud
import net.jerryxf.wisp.client.health.ServerHealth
import net.jerryxf.wisp.client.health.ServerInfo
import net.jerryxf.wisp.client.hud.Alerts
import net.jerryxf.wisp.client.menu.MenuAccess
import net.jerryxf.wisp.client.menu.NotesPanel
import net.jerryxf.wisp.client.menu.PacketPanel
import net.jerryxf.wisp.client.menu.ProtectionPanel
import net.jerryxf.wisp.client.menu.SavedPanel
import net.jerryxf.wisp.client.net.PacketDelay
import net.jerryxf.wisp.client.net.PacketKinds
import net.jerryxf.wisp.client.net.PacketLog
import net.jerryxf.wisp.client.notes.Notes
import net.jerryxf.wisp.client.notes.PinnedNotes
import net.jerryxf.wisp.client.protect.CrashProtection
import net.jerryxf.wisp.client.render.BlockMarks
import net.jerryxf.wisp.client.render.EntityEsp
import net.jerryxf.wisp.client.render.StorageEsp
import net.jerryxf.wisp.client.render.WorldRender
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.ServerAccess
import net.jerryxf.wisp.client.settings.SettingsFile
import net.jerryxf.wisp.client.speedrun.EyeThrows
import net.jerryxf.wisp.client.speedrun.EyeZoom
import net.jerryxf.wisp.client.speedrun.PieDisplay
import net.jerryxf.wisp.client.speedrun.RunTimer
import net.jerryxf.wisp.client.speedrun.TimerDisplay
import org.spongepowered.asm.mixin.MixinEnvironment

object WispClient : ClientModInitializer {
	private var ticks = 0

	override fun onInitializeClient() {
		SettingsFile.load()
		Notes.load()
		RunTimer.load()
		ClientTickEvents.END_CLIENT_TICK.register { if (++ticks % 20 == 0) SettingsFile.saveIfChanged() }
		ClientLifecycleEvents.CLIENT_STOPPING.register { SettingsFile.saveIfChanged() }

		ClientPlayConnectionEvents.INIT.register { listener, _ ->
			ServerAccess.onEnterWorld(listener.connection, isRealm = listener.serverData?.isRealm == true)
		}

		WorldRender.register(EntityEsp)
		WorldRender.register(StorageEsp)
		WorldRender.register(BlockMarks)

		// Delayed packets are released every tick and, for finer timing, every rendered frame.
		ClientTickEvents.START_CLIENT_TICK.register { PacketDelay.pump() }
		WorldRender.register { PacketDelay.pump() }
		ClientTickEvents.END_CLIENT_TICK.register(PacketLog::tick)
		ClientPlayConnectionEvents.DISCONNECT.register { listener, _ ->
			PacketDelay.clear()
			PacketKinds.onLeaveWorld()
			ServerAccess.onLeaveWorld(listener.connection)
			ServerInfo.onLeaveWorld(listener.connection)
			ChatLock.onLeaveWorld()
			BlockMarks.clear()
			StorageEsp.onLeaveWorld()
			EyeThrows.onLeaveWorld()
			RunTimer.onLeaveWorld()
			MasterSwitch.onLeaveWorld()
		}

		WispCommand.register()
		MenuAccess.register()
		PacketPanel.register()
		SavedPanel.register()
		ProtectionPanel.register()
		NotesPanel.register()
		PinnedNotes.register()
		EyeZoom.register()
		EyeThrows.register()
		RunTimer.register()
		TimerDisplay.register()
		PieDisplay.register()
		ElytraHud.register()
		ServerHealth.register()
		CrashProtection.register()
		ChatLock.register()
		Alerts.register()
		Baritone.register()

		// Dev check, see README: `./gradlew runClient -Paudit` applies every mixin of every loaded
		// mod right away, so a broken injection fails here instead of when its class first loads.
		if (System.getProperty("wisp.audit") != null) {
			ClientLifecycleEvents.CLIENT_STARTED.register { client ->
				MixinEnvironment.getCurrentEnvironment().audit()
				Wisp.logger.info("Mixin audit passed")
				client.stop()
			}
		}

		Wisp.logger.info("Wisp ready: /wisp menu, or /wisp for status")
	}
}
