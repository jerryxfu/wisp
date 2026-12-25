package net.jerryxf.wisp.test

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.hud.GuardedElement
import net.jerryxf.wisp.client.menu.PacketPanel
import net.jerryxf.wisp.client.menu.SavedPanel
import net.jerryxf.wisp.client.menu.WispScreen
import net.jerryxf.wisp.client.net.OwnPackets
import net.jerryxf.wisp.client.net.PacketAction
import net.jerryxf.wisp.client.net.PacketDelay
import net.jerryxf.wisp.client.net.PacketForm
import net.jerryxf.wisp.client.net.PacketKind
import net.jerryxf.wisp.client.net.PacketKinds
import net.jerryxf.wisp.client.net.PacketLog
import net.jerryxf.wisp.client.net.PacketTap
import net.jerryxf.wisp.client.net.Treatment
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.SettingsFile
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.ContainerScreen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.core.BlockPos
import net.minecraft.server.MinecraftServer
import net.minecraft.world.Container
import net.minecraft.world.inventory.InventoryMenu
import java.nio.file.Files

/** Chooses packets in the menu and on the panel in the inventory, and checks what reaches the server. */
class PacketsGameTest : FabricClientGameTest {
	private val click = PacketKinds.find("container_click")!!
	private val close = PacketKinds.find("sent.container_close")!!
	private lateinit var chest: BlockPos

	override fun runTest(context: ClientGameTestContext) {
		if (!isSelected("packets")) return
		check(PacketKinds.unknown.isEmpty() && PacketKinds.outdated.isEmpty()) {
			"PacketNames does not fit the game. Missing: ${PacketKinds.unknown.map { it.id }}, gone: ${PacketKinds.outdated}"
		}
		Wisp.logger.info("{} kinds sent, {} received", PacketKinds.sent.sumOf { it.kinds.size }, PacketKinds.received.sumOf { it.kinds.size })
		context.onClient {
			MasterSwitch.mode = MasterSwitch.Mode.AUTO
			PacketTap.control = true
			it.options.guiScale().set(2)
		}
		context.input.resizeWindow(1280, 800)
		context.worldBuilder().create().use { world ->
			world.connection.waitForChunksRender()
			world.server.runCommand("time set noon")
			chest = context.fromClient { it.player!!.blockPosition().offset(0, 0, 2) }
			world.server.runCommand("setblock ${chest.x} ${chest.y} ${chest.z} minecraft:chest")
			stand(world)

			holdAndRelease(context, world)
			cursor(context, world)
			delay(context, world)
			panel(context)
			moving(context)
			received(context, world)
			list(context)
			forms(context)
			own(context, world)
			stops(context, world)
			check(GuardedElement.failures.isEmpty()) { "could not be drawn: ${GuardedElement.failures}" }
		}
		context.onClient { it.options.guiScale().set(0) }
		context.input.resizeWindow(854, 480)
		Wisp.logger.info("Wisp packets gametest passed")
	}

	private fun holdAndRelease(context: ClientGameTestContext, world: TestSingleplayerContext) {
		fill(world)
		context.openChest()
		context.waitTicks(5)
		context.liveScreenshot("wisp-packets-panel")
		context.clickPanel("Hold")
		check(click.treatment == Treatment.HOLD && close.treatment == Treatment.NORMAL) { "the button chose ${click.treatment}" }
		for (slot in 0..2) context.swapSlot(slot)
		context.waitTicks(10)
		check(PacketDelay.onHold == 3) { "${PacketDelay.onHold} on hold instead of 3 clicks" }
		check(world.onServer { chestItems(it) } == 3) { "a held click reached the server" }
		context.liveScreenshot("wisp-packets-held")

		// Closing waits behind the clicks, or the server would ignore them.
		context.input.pressKey(InputConstants.KEY_ESCAPE)
		context.waitTicks(10)
		check(PacketDelay.onHold == 4 && world.onServer { isMenuOpen(it) }) { "closing overtook the clicks" }
		context.input.pressKey(PacketPanel.releaseKey)
		context.waitTicks(10)
		check(PacketDelay.onHold == 0 && world.onServer { chestItems(it) } == 0 && !world.onServer { isMenuOpen(it) }) {
			"after releasing: ${PacketDelay.onHold} on hold, ${world.onServer { chestItems(it) }} items left"
		}

		// Thrown away, the server never hears of them.
		fill(world)
		context.openChest()
		for (slot in 0..2) context.swapSlot(slot)
		context.clickPanel("Throw away")
		context.waitTicks(5)
		check(PacketDelay.onHold == 0 && world.onServer { chestItems(it) } == 3) { "throwing away did not work" }

		// Back to normal lets go of what was held.
		context.swapSlot(27)
		check(PacketDelay.onHold == 1) { "nothing on hold" }
		context.clickPanel("Normal")
		context.waitTicks(5)
		check(PacketDelay.onHold == 0) { "normal should release it" }

		// And drop forgets it.
		context.clickPanel("Hold")
		context.swapSlot(28)
		context.clickPanel("Drop")
		check(PacketDelay.onHold == 0 && click.treatment == Treatment.DROP) { "drop should forget what is held" }
		context.clickPanel("Normal")

		// The key also works with a menu open.
		context.clickPanel("Hold")
		context.swapSlot(29)
		context.input.pressKey(PacketPanel.releaseKey)
		context.waitTick()
		check(PacketDelay.onHold == 0) { "the key does nothing in a menu" }
		context.clickPanel("Normal")
		context.closeScreen()
	}

	/** Using the panel with an item on the cursor must not throw that item on the ground. */
	private fun cursor(context: ClientGameTestContext, world: TestSingleplayerContext) {
		fill(world)
		context.openChest()
		context.waitTicks(5)
		context.clickSlot(0)
		context.waitTicks(3)
		check(context.fromClient { !it.player!!.containerMenu.carried.isEmpty }) { "nothing on the cursor" }
		context.clickPanel("Collapse")
		check(!PacketPanel.unfolded) { "it did not fold" }
		context.liveScreenshot("wisp-packets-folded")
		context.clickPanel("Expand")
		context.clickPanel("Hold", index = 1)
		context.clickPanel("Normal", index = 1)
		context.waitTicks(5)
		check(context.fromClient { !it.player!!.containerMenu.carried.isEmpty } && world.onServer { !it.playerList.players[0].containerMenu.carried.isEmpty }) {
			"a click on the panel threw away the item on the cursor"
		}
		context.clickSlot(0)
		context.closeScreen()
	}

	private fun delay(context: ClientGameTestContext, world: TestSingleplayerContext) {
		fill(world)
		context.openChest()
		context.clickPanel("Delay")
		check(click.treatment == Treatment.DELAY && click.delayMs == 500) { "not delayed: ${click.treatment} ${click.delayMs}" }
		context.waitTick()
		context.clickPanel("Delay in ms", text = "500")
		context.input.pressKey(InputConstants.KEY_BACKSPACE)
		context.input.pressKey(InputConstants.KEY_BACKSPACE)
		context.input.pressKey(InputConstants.KEY_BACKSPACE)
		// The key that closes a menu is a letter like any other here.
		context.input.pressKey(InputConstants.KEY_E)
		check(context.fromClient { it.gui.screen() is ContainerScreen }) { "typing closed the menu" }
		context.input.typeChars("2000")
		context.waitTick()
		check(click.delayMs == 500) { "a half-typed time was applied" }
		context.liveScreenshot("wisp-packets-delay")
		context.input.pressKey(InputConstants.KEY_RETURN)
		context.waitTick()
		check(click.delayMs == 2000) { "typed time not applied: ${click.delayMs}" }
		context.swapSlot(0)
		context.waitTicks(5)
		check(PacketDelay.heldOutbound > 0 && world.onServer { chestItems(it) } == 3) { "not delayed" }
		context.waitFor({ PacketDelay.heldOutbound == 0 }, 200)
		context.waitTicks(3)
		check(world.onServer { chestItems(it) } == 2) { "the delayed click never arrived" }
		context.clickPanel("Normal")
		context.closeScreen()
	}

	private fun panel(context: ClientGameTestContext) {
		// More than fit, and names in both directions.
		context.onClient {
			PacketKinds.all.filter { it.name.startsWith("container") }.forEach { it.pinned = true }
			click.choose(Treatment.DELAY)
		}
		context.setScreen { InventoryScreen(Minecraft.getInstance().player!!) }
		context.liveScreenshot("wisp-packets-panel-many")

		// Dragged by its top.
		val before = context.fromClient { PacketPanel.part.place(it.window.guiScaledWidth, it.window.guiScaledHeight) }
		context.moveTo(before.left() + 20, before.top() + 10)
		context.input.holdMouse(InputConstants.MOUSE_BUTTON_LEFT)
		context.waitTick()
		context.moveTo(before.left() + 60, before.top() + 14)
		context.input.releaseMouse(InputConstants.MOUSE_BUTTON_LEFT)
		context.waitTick()
		val after = context.fromClient { PacketPanel.part.place(it.window.guiScaledWidth, it.window.guiScaledHeight) }
		check(after.left() == before.left() + 40 && PacketPanel.unfolded) { "it did not move: $before, $after" }
		context.onClient { PacketPanel.part.reset() }

		// Less room beside the inventory than the four buttons need.
		context.onClient {
			PacketKinds.all.forEach { kind -> kind.pinned = kind == click || kind == close }
			it.options.guiScale().set(3)
		}
		context.input.resizeWindow(1280, 800)
		context.waitTicks(2)
		context.liveScreenshot("wisp-packets-panel-narrow")
		context.onClient {
			click.choose(Treatment.NORMAL)
			it.options.guiScale().set(2)
		}
		context.input.resizeWindow(1280, 800)
		context.setScreen { null }
	}

	/** The end of every tick is held with the moves, or the server kicks for two positions in a tick. */
	private fun moving(context: ClientGameTestContext) {
		context.onClient { PacketKinds.find("move_player_pos")!!.choose(Treatment.HOLD) }
		context.input.holdKeyFor({ it.keyRight }, 20)
		context.waitTicks(5)
		check(PacketDelay.onHold > 20) { "only ${PacketDelay.onHold} on hold after walking" }
		context.onClient { PacketKinds.find("move_player_pos")!!.choose(Treatment.NORMAL) }
		context.waitTicks(20)
		check(PacketDelay.onHold == 0 && context.fromClient { it.connection?.connection?.isConnected == true && it.player != null }) { "kicked after releasing moves" }
	}

	/** Packets in a bundle can be dropped one by one. */
	private fun received(context: ClientGameTestContext, world: TestSingleplayerContext) {
		val data = PacketKinds.find("set_entity_data")!!
		context.onClient {
			PacketLog.enabled = true
			PacketLog.reset()
			data.choose(Treatment.DROP)
			PacketKinds.find("add_entity")!!.log = true
		}
		world.server.runCommand("execute as @p at @s run summon minecraft:cow ^2 ^ ^6 {NoAI:1b,CustomName:\"Bundled\"}")
		context.waitTicks(20)
		val entries = PacketLog.tail(PacketLog.CAPACITY)
		check(entries.any { it.id == data.id && it.bundled } && entries.filter { it.id == data.id }.all { it.action == PacketAction.DROPPED }) { "entity data in a bundle was not dropped" }
		check(entries.any { it.id.endsWith("add_entity") && it.action == PacketAction.PASSED }) { "the rest of the bundle was lost" }
		check(context.fromClient { client -> client.level!!.entitiesForRendering().any { it.type.toString().contains("cow") && it.customName == null } }) { "the cow should be there without its name" }
		context.liveScreenshot("wisp-packets-chat")
		context.onClient {
			data.choose(Treatment.NORMAL)
			PacketKinds.find("add_entity")!!.log = false
			PacketLog.enabled = false
		}
	}

	private fun list(context: ClientGameTestContext) {
		context.setScreen { WispScreen(null) }
		context.click("Packets")
		context.waitTick()
		context.liveScreenshot("wisp-packets-list")
		check(context.count("0 ms") == 2) { "the sliders for everything are not on the page" }
		context.click("0 ms")
		check(PacketDelay.outboundMs == 1000 && PacketDelay.inboundMs == 0) { "sent ${PacketDelay.outboundMs}, received ${PacketDelay.inboundMs}" }
		context.onClient {
			SettingsFile.saveIfChanged()
			PacketDelay.outboundMs = 0
			SettingsFile.load()
		}
		check(PacketDelay.outboundMs == 1000) { "the delay for everything did not load back" }
		context.onClient { PacketDelay.outboundMs = 0 }
		context.click("Expand", index = 1)
		context.liveScreenshot("wisp-packets-list-open")
		context.click("Hold")
		check(click.treatment == Treatment.HOLD) { "the first one should be container_click" }
		context.click("Delay", index = 1)
		check(close.treatment == Treatment.DELAY) { "not delayed" }
		context.click("Actions")
		context.click("Log")
		context.liveScreenshot("wisp-packets-popup")
		context.click("Close")
		check(click.log && context.fromClient { it.gui.screen() is WispScreen }) { "the popup did not go back, or did not turn on the log" }
		context.liveScreenshot("wisp-packets-list-chosen")

		context.click("Search")
		context.input.typeChars("kicked")
		context.waitTick()
		check(context.count("Received (0)") == 1) { "a warning is not searched" }
		context.input.typeChars("x")
		repeat(7) { context.input.pressKey(InputConstants.KEY_BACKSPACE) }
		context.input.typeChars("chunk")
		context.waitTick()
		context.click(context.fromClient { client -> client.gui.screen()!!.children().map { (it as? net.minecraft.client.gui.components.AbstractWidget)?.message?.string.orEmpty() }.first { it.startsWith("Received") } })
		context.liveScreenshot("wisp-packets-list-search")

		context.onClient { it.options.guiScale().set(0) }
		context.input.resizeWindow(854, 480)
		context.waitTicks(3)
		context.liveScreenshot("wisp-packets-list-small")
		context.onClient { it.options.guiScale().set(2) }
		context.input.resizeWindow(1280, 800)

		// Saved, except for what is on hold.
		context.onClient {
			close.choose(Treatment.DROP)
			close.pinned = false
			SettingsFile.saveIfChanged()
			close.choose(Treatment.NORMAL)
			close.pinned = true
			click.log = false
			SettingsFile.load()
		}
		check(close.treatment == Treatment.DROP && !close.pinned && click.log && click.treatment == Treatment.NORMAL) { "did not load back: ${Files.readString(SettingsFile.path)}" }
		context.onClient {
			close.choose(Treatment.NORMAL)
			close.pinned = true
			click.log = false
		}
		context.setScreen { null }

		context.onClient { it.player!!.connection.sendCommand("wisp packets delay container_click 250") }
		context.waitTicks(2)
		check(click.treatment == Treatment.DELAY && click.delayMs == 250) { "the command did not work" }
		context.onClient { it.player!!.connection.sendCommand("wisp packets reset") }
		context.waitTicks(2)
		check(PacketKinds.all.none { it.isChanged }) { "reset left something" }
	}

	/** Taking a packet apart and making it again gives the same packet. */
	private fun forms(context: ClientGameTestContext) = context.onClient {
		var remade = 0
		for (kind in PacketKinds.all) {
			val packet = kind.latest?.packet ?: continue
			val form = PacketForm.of(packet)
			form.values.forEach { value -> value.text }
			if (!kind.sent) continue
			form.values.filter { value -> value.canBeAuto }.forEach { value -> value.auto = false }
			val again = PacketForm.of(form.build())
			check(form.values.map { value -> value.name to value.text } == again.values.map { value -> value.name to value.text }) { "${kind.name} is not the same after making it again" }
			remade++
		}
		val cannot = PacketKinds.sent.flatMap { group -> group.kinds }.filter { kind -> PacketForm.empty(kind) == null }.map { kind -> kind.name }
		Wisp.logger.info("{} kinds remade, {} received looked at. Not without an example: {}", remade, PacketKinds.received.sumOf { group -> group.kinds.count { kind -> kind.latest != null } }, cannot)
		check(remade > 10) { "only $remade kinds were seen" }
	}

	/** Changes a packet in the popup, sends it, saves it, and sends it from the panel. */
	private fun own(context: ClientGameTestContext, world: TestSingleplayerContext) {
		stand(world)
		context.setScreen { WispScreen(null) }
		context.click("Packets")
		context.click("Search")
		context.input.typeChars("set_carried_item")
		context.waitTick()
		context.click("Actions")
		context.click("slot")
		context.input.pressKey(InputConstants.KEY_BACKSPACE)
		context.input.typeChars("x")
		context.click("Send")
		context.liveScreenshot("wisp-packets-popup-wrong")
		context.click("slot")
		repeat(3) { context.input.pressKey(InputConstants.KEY_BACKSPACE) }
		context.input.typeChars("6")
		context.click("Send")
		context.waitTicks(3)
		context.liveScreenshot("wisp-packets-popup-sent")
		check(world.onServer { it.playerList.players[0].inventory.selectedSlot } == 6) { "the server did not get slot 6" }
		context.click("Close")
		check(context.count("Actions") == 1) { "the search is gone after closing the popup" }

		// Without a name it gets one, with the first number that is free.
		repeat(2) {
			context.click("Actions")
			context.click("Save")
			context.click("Close")
		}
		check(OwnPackets.saved.map { it.name } == listOf("set_carried_item 1", "set_carried_item 2")) { "wrong names: ${OwnPackets.saved.map { it.name }}" }
		context.setScreen { null }
		context.openChest()
		context.liveScreenshot("wisp-packets-numbered")
		context.closeScreen()
		context.onClient { OwnPackets.delete(OwnPackets.saved.first()) }
		check(OwnPackets.freeName(PacketKinds.find("set_carried_item")!!) == "set_carried_item 1") { "a number that is free again should be used" }
		context.onClient { OwnPackets.delete(OwnPackets.saved.first()) }

		// A click in a menu, for the menu that is open when it is sent.
		context.setScreen { WispScreen(null) }
		context.click("Packets")
		context.click("Search")
		context.input.typeChars("container_click")
		context.waitTick()
		context.click("Actions")
		check(context.count("Open menu") == 4) { "the numbers of the menu should be filled in" }
		for ((name, typed) in listOf("slotNum" to "0", "buttonNum" to "0")) {
			context.click(name)
			repeat(4) { context.input.pressKey(InputConstants.KEY_BACKSPACE) }
			context.input.typeChars(typed)
		}
		context.click("QUICK_MOVE")
		context.click("Name")
		context.input.typeChars("Take first")
		context.click("Save")
		context.liveScreenshot("wisp-packets-popup-saved")
		context.input.resizeWindow(854, 480)
		context.waitTicks(3)
		context.liveScreenshot("wisp-packets-popup-small")
		context.input.resizeWindow(1280, 800)
		context.waitTicks(3)
		check(OwnPackets.saved.map { it.name } == listOf("Take first")) { "not saved: ${OwnPackets.saved.map { it.name }}" }
		context.click("Close")
		context.setScreen { WispScreen(null) }
		context.click("Packets")
		context.click("Saved (3)")
		context.liveScreenshot("wisp-packets-saved")
		context.onClient {
			SettingsFile.saveIfChanged()
			OwnPackets.delete(OwnPackets.saved.single())
			SettingsFile.load()
		}
		check(OwnPackets.saved.size == 1) { "a saved packet did not load back" }
		context.setScreen { null }

		stand(world)
		fill(world)
		context.openChest()
		context.liveScreenshot("wisp-packets-two-panels")
		context.press(context.fromClient { SavedPanel.find("Send") } ?: error("no saved packet on the panel"))
		context.waitTicks(5)
		context.liveScreenshot("wisp-packets-two-panels-sent")
		check(world.onServer { chestItems(it) } == 2) { "the saved click did nothing: ${world.onServer { chestItems(it) }}" }
		check(context.fromClient { it.player!!.containerMenu.slots[0].item.isEmpty }) { "the screen still shows what the server moved" }
		context.closeScreen()
		context.onClient { OwnPackets.delete(OwnPackets.saved.single()) }
	}

	/** Once it may not run here anymore, nothing stays behind. */
	private fun stops(context: ClientGameTestContext, world: TestSingleplayerContext) {
		stand(world)
		fill(world)
		context.onClient { click.choose(Treatment.HOLD) }
		context.openChest()
		context.swapSlot(0)
		check(PacketDelay.onHold == 1) { "nothing on hold" }
		context.onClient { MasterSwitch.mode = MasterSwitch.Mode.SAFE_ONLY }
		context.waitTicks(5)
		check(PacketDelay.onHold == 0 && world.onServer { chestItems(it) } == 2) { "still on hold with packet control off" }
		context.liveScreenshot("wisp-packets-panel-off")
		context.onClient {
			MasterSwitch.mode = MasterSwitch.Mode.AUTO
			click.choose(Treatment.NORMAL)
		}
		context.closeScreen()
	}

	// ---- helpers -----------------------------------------------------------------------------

	/** In front of the chest, looking at it. */
	private fun stand(world: TestSingleplayerContext) = world.server.runCommand("tp @p ${chest.x + 0.5} ${chest.y} ${chest.z - 1.5} 0 35")

	private fun fill(world: TestSingleplayerContext) {
		world.server.runCommand("clear @a")
		for ((slot, item) in listOf("diamond", "emerald", "gold_ingot").withIndex()) {
			world.server.runCommand("item replace block ${chest.x} ${chest.y} ${chest.z} container.$slot with minecraft:$item")
		}
	}

	private fun <T> TestSingleplayerContext.onServer(function: (MinecraftServer) -> T): T = server.computeOnServer<T, RuntimeException> { function(it) }

	private fun chestItems(server: MinecraftServer): Int = (server.overworld().getBlockEntity(chest) as Container).let { box -> (0 until box.containerSize).count { !box.getItem(it).isEmpty } }

	private fun isMenuOpen(server: MinecraftServer): Boolean = server.playerList.players[0].containerMenu !is InventoryMenu

	private fun ClientGameTestContext.openChest() {
		waitTicks(2)
		input.pressKey { it.keyUse }
		waitForScreen(ContainerScreen::class.java)
		waitTicks(3)
	}

	private fun ClientGameTestContext.closeScreen() {
		input.pressKey(InputConstants.KEY_ESCAPE)
		waitTicks(5)
		check(fromClient { it.gui.screen() == null }) { "the menu is still open" }
	}

	private fun ClientGameTestContext.moveTo(x: Int, y: Int) {
		val scale = fromClient { it.window.screenWidth.toDouble() / it.window.guiScaledWidth }
		input.setCursorPos(x * scale, y * scale)
		waitTick()
	}

	private fun ClientGameTestContext.press(place: ScreenRectangle) {
		moveTo(place.left() + place.width() / 2, place.top() + place.height() / 2)
		input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT)
		waitTicks(2)
	}

	private fun ClientGameTestContext.clickPanel(label: String, index: Int = 0, text: String = label) =
		press(fromClient { PacketPanel.find(label, index) } ?: error("no \"$text\" #$index on the panel"))

	private fun ClientGameTestContext.clickSlot(slot: Int) = press(slotPlace(slot))

	/** With a number key, because the test cannot hold Shift for the mouse. */
	private fun ClientGameTestContext.swapSlot(slot: Int) {
		slotPlace(slot).let { moveTo(it.left() + 8, it.top() + 8) }
		input.pressKey { it.keyHotbarSlots[slot % 9] }
		waitTicks(2)
	}

	private fun ClientGameTestContext.slotPlace(slot: Int): ScreenRectangle = fromClient { client ->
		// The place of the slots is not public.
		val screen = client.gui.screen() as AbstractContainerScreen<*>
		fun number(name: String) = AbstractContainerScreen::class.java.getDeclaredField(name).also { it.isAccessible = true }.getInt(screen)
		val at = screen.menu.slots[slot]
		ScreenRectangle(number("leftPos") + at.x, number("topPos") + at.y, 16, 16)
	}
}
