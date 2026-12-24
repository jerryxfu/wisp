package net.jerryxf.wisp.client.menu

import net.fabricmc.loader.api.FabricLoader
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.baritone.Baritone
import net.jerryxf.wisp.client.baritone.SettingGroup
import net.jerryxf.wisp.client.hud.LayoutScreen
import net.jerryxf.wisp.client.net.OwnPackets
import net.jerryxf.wisp.client.net.PacketDelay
import net.jerryxf.wisp.client.net.PacketGroup
import net.jerryxf.wisp.client.net.PacketKind
import net.jerryxf.wisp.client.net.PacketKinds
import net.jerryxf.wisp.client.net.PacketTap
import net.jerryxf.wisp.client.net.SavedPacket
import net.jerryxf.wisp.client.render.EntityEsp
import net.jerryxf.wisp.client.settings.Feature
import net.jerryxf.wisp.client.settings.Features
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.MasterSwitch.Mode
import net.jerryxf.wisp.client.settings.Option
import net.jerryxf.wisp.client.settings.ServerAccess
import net.jerryxf.wisp.client.settings.ServerAccess.Place
import net.jerryxf.wisp.client.settings.SettingsFile
import net.minecraft.SharedConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import kotlin.math.min

/**
 * Wisp's menu. The banner on top holds what counts for the whole mod: where the player is and the
 * [MasterSwitch], and when Baritone is there, a strip with its switch. Below it are the pages on the left and the open page's rows on the right.
 *
 * The feature rows are made from [Features], so a new feature shows up here by itself. The page with
 * Baritone's settings is only there when Baritone is.
 */
class WispScreen(private val parent: Screen?) : Screen(Component.literal("Wisp")), RowContext {
	private enum class Page(val label: String) { FEATURES("Features"), SERVERS("Servers"), PACKETS("Packets"), BARITONE("Baritone") }

	// Kept in fields because resizing the window builds all widgets again.
	private var page = Page.FEATURES
	private val unfolded = HashSet<Any>(Kept.entries).also { set -> Baritone.groups.firstOrNull()?.let(set::add) }
	private var search: EditBox? = null

	/** A search unfolds by itself. This is what the player folded or unfolded since it was typed. */
	private val foldedInSearch = HashMap<Any, Boolean>()

	override var words = SearchWords("")
		private set

	/** What unfolds, with its rows. */
	private class Section(val owner: Any, val head: HeadRow, val rows: List<Row>)

	private var features = emptyList<Section>()
	private var groups = emptyList<Section>()
	private var sentPackets = emptyList<Section>()
	private var receivedPackets = emptyList<Section>()

	/** What the packets page shows. */
	private enum class Tab(val label: String) { SENT("Sent"), RECEIVED("Received"), SAVED("Saved") }

	private var tab = Tab.SENT
	private var tabs = emptyList<SegmentButton>()

	/** To come back to the same place from the actions of a packet. */
	private var scroll = 0.0

	/** The ones in the list now. */
	private var shown = emptyList<Section>()
	private var foldButtons = emptyList<FlatButton>()
	private lateinit var list: RowList
	private lateinit var addServer: AddServerRow
	private lateinit var listServer: FlatButton

	/** The frame around the choices of the master switch. */
	private var modes = ScreenRectangle.empty()

	private var left = 0
	private var right = 0

	private val hasBaritone = Baritone.groups.isNotEmpty()
	private val bodyTop = BANNER_BOTTOM + 8 + if (hasBaritone) STRIP_HEIGHT + 1 else 0

	override fun init() {
		val content = min(width - 16, 520)
		left = (width - content) / 2
		right = left + content
		addBanner()

		val pages = Page.entries.filter { it != Page.BARITONE || hasBaritone }
		pages.forEachIndexed { index, entry ->
			val count = {
				when (entry) {
					Page.FEATURES -> "(${Features.all.count { it.enabled.get() }}/${Features.all.size})"
					Page.SERVERS -> "(${ServerAccess.servers.size})"
					Page.PACKETS -> "(${PacketKinds.all.count { it.isChanged }})"
					Page.BARITONE -> "(${Baritone.groups.sumOf { it.changed }})"
				}
			}
			val button = PageButton(entry.label, count, { page == entry }) {
				page = entry
				refresh()
				list.setScrollAmount(0.0)
			}
			button.setRectangle(SIDEBAR_WIDTH, 18, left, bodyTop + index * 20)
			addRenderableWidget(button)
		}

		val listLeft = left + SIDEBAR_WIDTH + 6
		foldButtons = listOf(
			FlatButton("Expand all", 66) { foldAll(unfold = true) },
			FlatButton("Collapse all", 74) { foldAll(unfold = false) },
		)
		foldButtons[0].setPosition(listLeft, bodyTop)
		foldButtons[1].setPosition(listLeft + 70, bodyTop)
		foldButtons.forEach(::addRenderableWidget)
		search = EditBox(font, right - 120, bodyTop, 120, CONTROL_HEIGHT, search, Component.literal("Search")).also {
			it.setHint(Component.literal("Search").withStyle(EditBox.SEARCH_HINT_STYLE))
			it.setResponder { typed ->
				words = SearchWords(typed)
				foldedInSearch.clear()
				refresh()
			}
			addRenderableWidget(it)
		}

		tabs = Tab.entries.map { entry ->
			// Wide enough for the most there can be, so that it does not move while searching.
			val width = SegmentButton.widthFor("${entry.label} (${if (entry == Tab.RECEIVED) "000" else "00"})", 5)
			SegmentButton({ "${entry.label} (${matching(entry)})" }, width, CONTROL_HEIGHT, chosen = { tab == entry }) {
				tab = entry
				refresh()
				list.setScrollAmount(0.0)
			}
		}
		PacketControls.place(tabs, listLeft, bodyTop + CONTROL_HEIGHT + 4)
		tabs.forEach(::addRenderableWidget)

		list = addRenderableWidget(RowList(minecraft, right - listLeft, 0, listLeft, bodyTop))
		features = Features.all.map { feature ->
			Section(feature, FeatureRow(feature, list.rowWidth, this), feature.options.map { OptionRow(it, this) })
		}
		groups = Baritone.groups.map { group ->
			Section(group, GroupRow(group, this), group.settings.map { SettingRow(it, list.rowWidth, this) })
		}
		sentPackets = PacketKinds.sent.map(::packetSection)
		receivedPackets = PacketKinds.received.map(::packetSection)
		addServer = AddServerRow(list.rowWidth) {
			ServerAccess.allow(it)
			refresh()
		}

		addRenderableWidget(FlatButton("Edit layout", SIDEBAR_WIDTH, 19) { minecraft.gui.setScreen(LayoutScreen(this)) }).setPosition(left, height - 50)
		addRenderableWidget(FlatButton("Done", SIDEBAR_WIDTH, 19) { onClose() }).setPosition(left, height - 27)
		refresh()
		list.setScrollAmount(scroll)
	}

	private fun packetSection(group: PacketGroup) =
		Section(group, PacketGroupRow(group, this), group.kinds.map { PacketRow(it, list.rowWidth, this, changed = ::refresh, open = ::openPacket) })

	private fun openPacket(kind: PacketKind) = minecraft.gui.setScreen(PacketScreen(this, kind))

	/** What is pinned and saved. Made again each time, because that changes. */
	private fun savedSections(): List<Section> {
		val pinned = (sentPackets + receivedPackets).flatMap { section ->
			val group = section.owner as PacketGroup
			section.rows.filterIndexed { index, _ -> group.kinds[index].pinned && matches(group, group.kinds[index]) }
		}
		val saved = OwnPackets.saved.filter(::matches).map { SavedRow(it, this) { minecraft.gui.setScreen(PacketScreen(this, it.kind, it)) } }
		return listOf(Kept.PINNED to pinned, Kept.SAVED to saved).filter { (_, rows) -> words.isEmpty || rows.isNotEmpty() }.map { (kept, rows) ->
			Section(kept, KeptRow(kept, this) { rows.size }, rows.ifEmpty { listOf(NoteRow(kept.empty, list.rowWidth)) })
		}
	}

	private fun matches(packet: SavedPacket): Boolean = words.match(listOf(packet.name, packet.kind.name, Kept.SAVED.label))

	/** The choices of the master switch in a row, and under them the button for the server list. */
	private fun addBanner() {
		// Without the empty column after the last letter, so that both sides are equal.
		val widths = Mode.entries.map { font.width(it.label) - 1 + 14 }
		val start = right - 6 - (widths.sum() + widths.size - 1)
		var x = start
		Mode.entries.forEachIndexed { index, mode ->
			addRenderableWidget(ModeButton(mode, widths[index])).setPosition(x, BANNER_TOP + 6)
			x += widths[index] + 1
		}
		modes = ScreenRectangle(start - 1, BANNER_TOP + 5, right - 6 - start + 2, CONTROL_HEIGHT + 2)
		listServer = addRenderableWidget(FlatButton("", modes.width()) { toggleThisServer() })
		listServer.setPosition(modes.left(), modes.bottom() + 3)
		if (hasBaritone) {
			val switch = addRenderableWidget(SwitchButton(Option.Switch("baritone", "Baritone may run", Baritone::enabled)))
			switch.setPosition(right - 6 - switch.width, BANNER_BOTTOM + 1 + (STRIP_HEIGHT - switch.height) / 2)
		}
	}

	override fun isUnfolded(owner: Any): Boolean = foldedInSearch[owner] ?: (owner in unfolded || isUnfoldedBySearch(owner))

	private fun isUnfoldedBySearch(owner: Any): Boolean = when (owner) {
		is Feature -> owner.options.any { words.touch(it.name) }
		// A group is only in the list with what was found in it.
		else -> !words.isEmpty
	}

	override val anyUnfolded: Boolean get() = shown.any { isUnfolded(it.owner) }

	override fun fold(owner: Any, unfold: Boolean) {
		remember(owner, unfold)
		refresh()
	}

	private fun foldAll(unfold: Boolean) {
		val sections = when (page) {
			Page.BARITONE -> groups
			Page.PACKETS -> sentPackets + receivedPackets + savedSections()
			else -> features
		}
		sections.filter { it.rows.isNotEmpty() }.forEach { remember(it.owner, unfold) }
		refresh()
	}

	private fun remember(owner: Any, unfold: Boolean) {
		if (!words.isEmpty) foldedInSearch[owner] = unfold
		else if (unfold) unfolded.add(owner)
		else unfolded.remove(owner)
	}

	/** Puts the rows for the open page and the searched words in the list. */
	private fun refresh() {
		shown = when (page) {
			Page.FEATURES -> features.filter { matches(it.owner as Feature) }
			Page.SERVERS -> emptyList()
			Page.PACKETS -> when (tab) {
				Tab.SENT -> sentPackets.mapNotNull(::foundPackets)
				Tab.RECEIVED -> receivedPackets.mapNotNull(::foundPackets)
				Tab.SAVED -> savedSections()
			}
			Page.BARITONE -> groups.mapNotNull(::found)
		}
		val listTop = bodyTop + (CONTROL_HEIGHT + 4) * (if (page == Page.PACKETS) 2 else 1) + 2
		list.updateSizeAndPosition(list.width, height - listTop - 8, list.x, listTop)
		tabs.forEach { it.visible = page == Page.PACKETS }
		for (section in shown) section.head.updateFoldButton()
		list.show(
			if (page == Page.SERVERS) listOf(addServer) + serverRows()
			else shown.flatMap { if (isUnfolded(it.owner)) listOf(it.head) + it.rows else listOf(it.head) }
				.ifEmpty { listOf(NoteRow(noMatch(), list.rowWidth)) }
		)
		foldButtons.forEach { it.visible = page != Page.SERVERS }
		updateListServer()
	}

	private fun noMatch(): String {
		val others = if (page == Page.PACKETS) Tab.entries.filter { it != tab && matching(it) > 0 } else emptyList()
		return if (others.isEmpty()) "No match." else "No match here, but ${others.joinToString(" and ") { "${matching(it)} under ${it.label}" }}."
	}

	private fun matches(feature: Feature): Boolean =
		words.match(listOf(feature.name, feature.description) + feature.options.map { it.name })

	/** The group with only the settings that match. Unlike a feature it can be too long to show whole. */
	private fun found(section: Section): Section? {
		val group = section.owner as SettingGroup
		val rows = section.rows.filterIndexed { index, _ ->
			val option = group.settings[index].option
			words.match(listOf(group.name, option.name, option.key))
		}
		return if (rows.isEmpty()) null else Section(group, section.head, rows)
	}

	/** The group with only the packets that match. */
	private fun foundPackets(section: Section): Section? {
		val group = section.owner as PacketGroup
		val rows = section.rows.filterIndexed { index, _ -> matches(group, group.kinds[index]) }
		return if (rows.isEmpty()) null else Section(group, section.head, rows)
	}

	private fun matches(group: PacketGroup, kind: PacketKind): Boolean = words.match(listOf(group.name, kind.words, kind.name))

	private fun matching(tab: Tab): Int = when (tab) {
		Tab.SENT -> matching(sentPackets) { true }
		Tab.RECEIVED -> matching(receivedPackets) { true }
		Tab.SAVED -> matching(sentPackets + receivedPackets) { it.pinned } + OwnPackets.saved.count(::matches)
	}

	private fun matching(sections: List<Section>, which: (PacketKind) -> Boolean): Int = sections.sumOf { section ->
		val group = section.owner as PacketGroup
		group.kinds.count { which(it) && matches(group, it) }
	}

	private fun serverRows(): List<Row> {
		if (ServerAccess.servers.isEmpty()) {
			return listOf(NoteRow("No servers yet. Join one and press \"Allow on this server\", or type its address above.", list.rowWidth))
		}
		return ServerAccess.servers.filter { words.match(listOf(it)) }
			.map { server ->
				ServerRow(server, words) {
					ServerAccess.remove(server)
					refresh()
				}
			}
			.ifEmpty { listOf(NoteRow("No match.", list.rowWidth)) }
	}

	private fun updateListServer() {
		listServer.visible = ServerAccess.place == Place.LISTED || ServerAccess.place == Place.UNLISTED
		listServer.message = Component.literal(if (ServerAccess.place == Place.LISTED) "Remove from list" else "Allow on this server")
	}

	private fun toggleThisServer() {
		val server = ServerAccess.address ?: return
		if (ServerAccess.place == Place.LISTED) ServerAccess.remove(server) else ServerAccess.allow(server)
		refresh()
	}

	override fun tick() {
		updateListServer()
		Baritone.saveIfChanged()
	}

	override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
		graphics.pose().pushMatrix()
		graphics.pose().translate(left.toFloat(), 7f)
		graphics.pose().scale(1.5f, 1.5f)
		graphics.text(font, title, 0, 0, Colors.MAIN)
		graphics.pose().popMatrix()

		val now = "Boxes drawn: ${EntityEsp.lastDrawn}, packets held: ${PacketDelay.heldOutbound + PacketDelay.heldInbound}"
		graphics.text(font, VERSIONS, right - font.width(VERSIONS), 5, Colors.TEXT_MUTED)
		graphics.text(font, now, right - font.width(now), 15, Colors.TEXT_MUTED)

		extractBanner(graphics)
		if (hasBaritone) extractStrip(graphics)
		if (page == Page.PACKETS) extractPacketState(graphics)
		super.extractRenderState(graphics, mouseX, mouseY, a)
	}

	private fun extractBanner(graphics: GuiGraphicsExtractor) {
		val server = ServerAccess.address
		val place = when (ServerAccess.place) {
			Place.NOWHERE -> "Not in a world"
			Place.SINGLEPLAYER -> "Singleplayer"
			Place.LISTED -> "$server is on your list"
			Place.UNLISTED -> "$server is not on your list"
			Place.UNKNOWN -> "This server has no address to list"
		}
		val restricted = Features.all.filter { it.needsPermission }.joinToString(", ") { it.name }
		val (detail, color) = when {
			MasterSwitch.mode == Mode.ALL_OFF -> "No feature runs." to Colors.GRAY
			MasterSwitch.mode == Mode.ALL_ON && !ServerAccess.trusted -> "Everything may run, until you leave." to Colors.RED
			MasterSwitch.allowsRestricted -> "Everything may run." to Colors.GREEN
			MasterSwitch.mode == Mode.AUTO && ServerAccess.place == Place.NOWHERE -> "Only in singleplayer and on listed servers: $restricted" to Colors.GRAY
			MasterSwitch.mode == Mode.AUTO -> "Off here: $restricted" to Colors.ORANGE
			else -> "Off: $restricted" to Colors.ORANGE
		}

		graphics.fill(left, BANNER_TOP, right, BANNER_BOTTOM, Colors.PANEL)
		graphics.fill(left, BANNER_TOP, left + 2, BANNER_BOTTOM, color)
		// Shows around and between the choices, as a border.
		graphics.fill(modes.left(), modes.top(), modes.right(), modes.bottom(), Colors.CONTROL_BORDER)
		val room = modes.left() - left - 16
		graphics.text(font, font.plainSubstrByWidth(place, room), left + 8, BANNER_TOP + 8, Colors.TEXT)
		font.splitter.splitLines(detail, room, Style.EMPTY).take(2).forEachIndexed { index, line ->
			graphics.text(font, line.string, left + 8, BANNER_TOP + 21 + index * 10, Colors.TEXT_MUTED)
		}
	}

	/** Baritone's own switch, apart from the banner because neither the master switch nor the server list counts for it. */
	private fun extractStrip(graphics: GuiGraphicsExtractor) {
		val top = BANNER_BOTTOM + 1
		graphics.fill(left, top, right, top + STRIP_HEIGHT, Colors.PANEL)
		graphics.fill(left, top, left + 2, top + STRIP_HEIGHT, if (Baritone.enabled) Colors.MAIN else Colors.GRAY)
		val name = "Baritone"
		graphics.text(font, name, left + 8, top + 6, Colors.TEXT)
		graphics.text(font, if (Baritone.enabled) "May run on every server." else "Stopped until you switch it on.", left + 14 + font.width(name), top + 6, Colors.TEXT_MUTED)
	}

	/** Next to the tabs: whether anything that is chosen on this page can happen. */
	private fun extractPacketState(graphics: GuiGraphicsExtractor) {
		val held = PacketDelay.onHold
		val (text, color) = when {
			!PacketTap.control -> "Packet control is off" to Colors.TEXT_MUTED
			!MasterSwitch.allowsRestricted && ServerAccess.place != Place.NOWHERE -> "Off here" to Colors.ORANGE
			held > 0 -> "$held on hold" to Colors.ORANGE
			else -> return
		}
		val start = tabs.last().right + 8
		graphics.text(font, font.plainSubstrByWidth(text, right - start), start, tabs.last().y + 5, color)
	}

	/** Also runs when something else replaces the screen, such as being disconnected. */
	override fun removed() {
		scroll = list.scrollAmount()
		for (section in features + groups + sentPackets + receivedPackets) section.rows.forEach(Row::apply)
		SettingsFile.saveIfChanged()
		Baritone.saveIfChanged()
	}

	override fun onClose() = minecraft.gui.setScreen(parent)

	private companion object {
		const val BANNER_TOP = 28
		const val BANNER_BOTTOM = 76
		const val STRIP_HEIGHT = 20
		const val SIDEBAR_WIDTH = 90

		val VERSIONS: String = FabricLoader.getInstance().getModContainer(Wisp.MOD_ID).orElseThrow().metadata.version.friendlyString
			.let { "Minecraft ${SharedConstants.getCurrentVersion().name()}, Wisp $it" }
	}
}
