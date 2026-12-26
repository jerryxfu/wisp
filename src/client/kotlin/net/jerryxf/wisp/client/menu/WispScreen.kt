package net.jerryxf.wisp.client.menu

import net.fabricmc.loader.api.FabricLoader
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.baritone.Baritone
import net.jerryxf.wisp.client.baritone.SettingGroup
import net.jerryxf.wisp.client.health.ServerHealth
import net.jerryxf.wisp.client.health.ServerInfo
import net.jerryxf.wisp.client.hud.LayoutScreen
import net.jerryxf.wisp.client.net.OwnPackets
import net.jerryxf.wisp.client.net.PacketDelay
import net.jerryxf.wisp.client.net.PacketGroup
import net.jerryxf.wisp.client.net.PacketKind
import net.jerryxf.wisp.client.net.PacketKinds
import net.jerryxf.wisp.client.net.PacketTap
import net.jerryxf.wisp.client.net.SavedPacket
import net.jerryxf.wisp.client.protect.CrashProtection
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
	/** [title] is above its content, [label] on its button. */
	private enum class Page(val label: String, val title: String) {
		FEATURES("Features", "Features"),
		SERVER("Server", "Server info"),
		CLIENT("Client", "Client info"),
		PACKETS("Packets", "Packet control"),
		BARITONE("Baritone", "Baritone settings"),
	}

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

	/** For everything that goes one way, above the list with the packets. */
	private class AllDelay(val label: String, val option: Option.Slider) {
		var slider: OptionSlider? = null
	}

	private val allDelays = listOf(AllDelay("Delay sent", Features.delayAllSent), AllDelay("Delay received", Features.delayAllReceived))

	/** What the server page last showed as found. */
	private var plugins = emptyList<ServerInfo.Found>()
	private var place = ServerAccess.place

	/** To come back to the same place from the actions of a packet. */
	private var scroll = 0.0

	/** The ones in the list now. */
	private var shown = emptyList<Section>()
	/** Folds everything while anything is unfolded, and otherwise unfolds everything. */
	private lateinit var foldButton: FlatButton
	private lateinit var resetButton: ResetButton
	private lateinit var list: RowList
	private lateinit var addServer: AddServerRow
	private lateinit var listServer: FlatButton

	/** The frame around the choices of the master switch. */
	private var modes = ScreenRectangle.empty()

	private var left = 0
	private var right = 0

	private val hasBaritone = Baritone.groups.isNotEmpty()
	private val bodyTop = BANNER_BOTTOM + 8 + if (hasBaritone) STRIP_HEIGHT + 1 else 0

	/** Where the content starts, below the title of the page. A low window needs that room for the content. */
	private val hasTitle get() = height >= 300
	private val contentTop get() = bodyTop + if (hasTitle) TITLE_HEIGHT else 0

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
					Page.SERVER, Page.CLIENT -> ""
					Page.PACKETS -> "(${PacketKinds.all.count { it.isChanged } + allDelays.count { it.option.get() > 0 }})"
					Page.BARITONE -> "(${Baritone.groups.sumOf { it.changed }})"
				}
			}
			val button = PageButton(entry.label, count, { page == entry }) { openPage(entry) }
			// Closer together when they would otherwise reach the buttons at the bottom.
			val step = min(20, (height - 51 - bodyTop) / pages.size)
			button.setRectangle(SIDEBAR_WIDTH, min(18, step - 1), left, bodyTop + index * step)
			addRenderableWidget(button)
		}

		val listLeft = left + SIDEBAR_WIDTH + 6
		// Wide enough for both of its texts.
		foldButton = addRenderableWidget(FlatButton("", 74) { foldAll(unfold = !anyUnfolded) })
		foldButton.setPosition(listLeft, contentTop)
		resetButton = addRenderableWidget(ResetButton("Reset settings", "Resets everything on this page to its default.") { reset(::resetPage) })
		addRenderableWidget(ResetButton("Reset Wisp", "Resets all of Wisp to its defaults. Your safelist, your saved packets and Baritone's own settings stay.") { reset(SettingsFile::resetAll) })
			.setPosition(left + 46, 5)
		// In a small window there is less room beside the two buttons.
		val searchWidth = min(120, right - (foldButton.right + 4 + resetButton.width + 4))
		search = EditBox(font, right - searchWidth, contentTop, searchWidth, CONTROL_HEIGHT, search, Component.literal("Search")).also {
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
		PacketControls.place(tabs, listLeft + font.width(SHOW) + 6, contentTop + 2 * (CONTROL_HEIGHT + 4))
		val sliderWidth = min(CONTROL_WIDTH, (right - listLeft - allDelays.sumOf { font.width(it.label) + 6 } - 10) / 2)
		var delayLeft = listLeft
		for (delay in allDelays) {
			delay.slider = addRenderableWidget(OptionSlider(delay.option, sliderWidth)).also {
				it.setPosition(delayLeft + font.width(delay.label) + 6, contentTop + CONTROL_HEIGHT + 4)
				delayLeft = it.right + 10
			}
		}
		tabs.forEach(::addRenderableWidget)

		list = addRenderableWidget(RowList(minecraft, right - listLeft, 0, listLeft, bodyTop))
		features = Features.all.map { feature ->
			Section(feature, FeatureRow(feature, list.rowWidth, this, pageOf(feature)?.let { { openPage(it) } }), optionRows(feature))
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

	/** The options, with what the columns are for above the first that has several, and the note below them. */
	private fun optionRows(feature: Feature): List<Row> {
		val rows = feature.options.mapTo(ArrayList<Row>()) { OptionRow(it, list.rowWidth, this) }
		val columns = feature.options.indexOfFirst { it is Option.Switch && it.more.isNotEmpty() }
		if (columns >= 0) rows.add(columns, ColumnsRow(listOf("Boxes", "Tracers", "Labels"), this))
		feature.note?.let { rows += NoteRow(it, list.rowWidth, inFeature = true) }
		return rows
	}

	private fun openPage(opened: Page) {
		page = opened
		resetButton.cancel()
		refresh()
		list.setScrollAmount(0.0)
	}

	private fun reset(action: () -> Unit) {
		action()
		// Text boxes still show what was in them.
		scroll = list.scrollAmount()
		rebuildWidgets()
	}

	/** What can be changed on the open page. */
	private fun resetPage() = when (page) {
		// What belongs to a feature but is on a page of its own is not reset here.
		Page.FEATURES -> Features.all.forEach { Features.reset(it.options + it.enabled + if (pageOf(it) == null) it.elsewhere else emptyList()) }
		Page.SERVER -> {}
		Page.CLIENT -> Features.crashProtection.let { Features.reset(it.elsewhere + it.enabled) }
		Page.PACKETS -> {
			PacketKinds.all.forEach(PacketKind::reset)
			Features.packetControl.let { Features.reset(it.elsewhere + it.enabled) }
		}
		Page.BARITONE -> Baritone.groups.forEach { group -> group.settings.forEach { it.reset() } }
	}

	/** The page that belongs to a feature. */
	private fun pageOf(feature: Feature): Page? = when (feature) {
		Features.serverHealth -> Page.SERVER
		Features.packetControl -> Page.PACKETS
		Features.crashProtection -> Page.CLIENT
		else -> null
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
		listServer = addRenderableWidget(FlatButton("", 0) { toggleThisServer() })
		if (hasBaritone) {
			val switch = addRenderableWidget(SwitchButton(Option.Switch("baritone", "Baritone", Baritone::enabled)))
			switch.setPosition(right - 6 - switch.width, BANNER_BOTTOM + 1 + (STRIP_HEIGHT - switch.height) / 2)
		}
	}

	override fun isUnfolded(owner: Any): Boolean = foldedInSearch[owner] ?: (owner in unfolded || isUnfoldedBySearch(owner))

	private fun isUnfoldedBySearch(owner: Any): Boolean = when (owner) {
		is Feature -> owner.optionNames.any(words::touch)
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
			Page.SERVER, Page.CLIENT -> emptyList()
			Page.PACKETS -> when (tab) {
				Tab.SENT -> sentPackets.mapNotNull(::foundPackets)
				Tab.RECEIVED -> receivedPackets.mapNotNull(::foundPackets)
				Tab.SAVED -> savedSections()
			}
			Page.BARITONE -> groups.mapNotNull(::found)
		}
		val listTop = contentTop + (CONTROL_HEIGHT + 4) * (if (page == Page.PACKETS) 3 else 1) + 2
		list.updateSizeAndPosition(list.width, height - listTop - 8, list.x, listTop)
		tabs.forEach { it.visible = page == Page.PACKETS }
		allDelays.forEach { it.slider?.visible = page == Page.PACKETS }
		ServerHealth.onPage = page == Page.SERVER
		for (section in shown) section.head.updateFoldButton()
		list.show(
			when (page) {
				Page.SERVER -> serverPage()
				Page.CLIENT -> clientPage()
				Page.FEATURES -> Features.groups.flatMap { (name, group) ->
					val rows = shown.filter { it.owner in group }.flatMap(::rowsOf)
					if (rows.isEmpty()) rows else listOf(GroupTitleRow(name)) + rows
				}
				else -> shown.flatMap(::rowsOf)
			}.ifEmpty { listOf(NoteRow(noMatch(), list.rowWidth)) }
		)
		foldButton.visible = page != Page.SERVER && page != Page.CLIENT
		// The server page only has the safelist, and that is not a setting.
		resetButton.visible = page != Page.SERVER
		resetButton.setPosition(if (foldButton.visible) foldButton.right + 4 else foldButton.x, contentTop)
		foldButton.message = Component.literal(if (anyUnfolded) "Collapse all" else "Expand all")
		updateListServer()
	}

	private fun rowsOf(section: Section): List<Row> = if (isUnfolded(section.owner)) listOf(section.head) + section.rows else listOf(section.head)

	/** How the game is doing, and what protects it. */
	private fun clientPage(): List<Row> {
		val feature = Features.crashProtection
		val rows = (feature.elsewhere - Features.pinProtection).map { it.name to OptionRow(it, list.rowWidth, this) }.toMutableList<Pair<String, Row>>()
		fun fixed(name: String, value: () -> Int, why: String) = name to FixedRow(name, { CrashProtection.count(value()) }, why, list.rowWidth, words)
		// Behind the limit for entities, which the first one follows.
		rows.addAll(1, listOf(
			fixed(
				"Suspend entities above", { CrashProtection.maxEntities * CrashProtection.FREEZE_FACTOR },
				"Stops hidden entities from ticking, moving, or making sounds or particles.",
			),
			fixed(
				"Max new particles per tick", { CrashProtection.MAX_NEW_PARTICLES },
				"Minecraft already has a rendering cap of 16,384, but one packet can still ask for a billion particles, and the game would try to create them all. Anything over this limit gets skipped.",
			),
		))
		if (words.isEmpty) return listOf(clientCard(), SwitchRow(feature, Features.pinProtection, words)) + rows.map { it.second }
		val found = rows.filter { (name, _) -> words.match(listOf(feature.name, name)) }
		return if (found.isEmpty()) emptyList() else listOf(SwitchRow(feature, Features.pinProtection, words)) + found.map { it.second }
	}

	private fun noMatch(): String {
		val others = if (page == Page.PACKETS) Tab.entries.filter { it != tab && matching(it) > 0 } else emptyList()
		return if (others.isEmpty()) "No matches." else "No matches here, but ${others.joinToString(" and ") { "${matching(it)} under ${it.label}" }}."
	}

	private fun matches(feature: Feature): Boolean =
		words.match(listOf(feature.name, feature.description) + feature.optionNames)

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

	/** The server the player is on, what was found on it, and the safelist. A search is only for the last two. */
	private fun serverPage(): List<Row> {
		place = ServerAccess.place
		plugins = pluginsHere()
		val rows = ArrayList<Row>()
		if (words.isEmpty) rows += serverCard()
		val found = plugins.filter { words.match(listOf(it.name, it.from)) }
		if (found.isNotEmpty()) {
			rows += PluginsRow(this, found).also { it.updateFoldButton() }
			if (isUnfolded(PluginsRow)) found.mapTo(rows) { PluginRow(it, words) }
		} else if (words.isEmpty && place != Place.NOWHERE && place != Place.SINGLEPLAYER) {
			rows += NoteRow("No visible plugins or mods found (some may be hidden).", list.rowWidth)
		}
		rows += TitleRow("Safelist (${ServerAccess.servers.size})", "On Auto, all features can run on these servers.")
		rows += addServer
		return rows + serverRows()
	}

	/** Not in singleplayer, where those are the mods the player has. */
	private fun pluginsHere(): List<ServerInfo.Found> =
		if (ServerAccess.place == Place.NOWHERE || ServerAccess.place == Place.SINGLEPLAYER) emptyList() else ServerInfo.plugins()

	private fun serverRows(): List<Row> {
		if (ServerAccess.servers.isEmpty()) {
			return listOf(NoteRow("None. Join a server and press \"Add to safelist\", or type its address above.", list.rowWidth))
		}
		return ServerAccess.servers.filter { words.match(listOf(it)) }
			.map { server ->
				ServerRow(server, words) {
					ServerAccess.remove(server)
					refresh()
				}
			}
			.ifEmpty { listOf(NoteRow("No matches.", list.rowWidth)) }
	}

	private fun updateListServer() {
		listServer.visible = ServerAccess.place == Place.LISTED || ServerAccess.place == Place.UNLISTED
		listServer.message = Component.literal(if (ServerAccess.place == Place.LISTED) "Remove from safelist" else "Add to safelist")
		// Only as wide as its text, or it makes one big block with the choices above it.
		listServer.width = font.width(listServer.message) - 1 + 14
		listServer.setPosition(modes.right() - listServer.width, modes.bottom() + 3)
	}

	private fun toggleThisServer() {
		val server = ServerAccess.address ?: return
		if (ServerAccess.place == Place.LISTED) ServerAccess.remove(server) else ServerAccess.allow(server)
		refresh()
	}

	override fun tick() {
		updateListServer()
		Baritone.saveIfChanged()
		// The server may tell more while the page is open.
		if (page == Page.SERVER && (place != ServerAccess.place || plugins != pluginsHere())) refresh()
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
		if (hasTitle) {
			graphics.pose().pushMatrix()
			graphics.pose().translate(foldButton.x.toFloat(), bodyTop + 1f)
			graphics.pose().scale(1.5f, 1.5f)
			graphics.text(font, page.title, 0, 0, Colors.TEXT)
			graphics.pose().popMatrix()
		}
		if (page == Page.PACKETS) extractPacketState(graphics)
		super.extractRenderState(graphics, mouseX, mouseY, a)
	}

	private fun extractBanner(graphics: GuiGraphicsExtractor) {
		val server = ServerAccess.address
		val place = when (ServerAccess.place) {
			Place.NOWHERE -> "Not in a world"
			Place.SINGLEPLAYER -> "Singleplayer"
			Place.LISTED -> "$server is on your safelist"
			Place.UNLISTED -> "$server is not on your safelist"
			Place.UNKNOWN -> "Server without an address"
		}
		val restricted = Features.all.filter { it.needsPermission }.joinToString(", ") { it.shortName }
		val (detail, color) = when {
			MasterSwitch.mode == Mode.ALL_OFF -> "No features can run" to Colors.GRAY
			MasterSwitch.mode == Mode.ALL_ON && !ServerAccess.trusted -> "All features can run until you leave" to Colors.RED
			MasterSwitch.allowsRestricted -> "All features can run" to Colors.GREEN
			MasterSwitch.mode == Mode.AUTO && ServerAccess.place == Place.NOWHERE -> "Only in singleplayer and on your safelist: $restricted" to Colors.GRAY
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
		graphics.text(font, if (Baritone.enabled) "Can run on every server" else "Off until you switch it on", left + 14 + font.width(name), top + 6, Colors.TEXT_MUTED)
	}

	/** The texts in front of the sliders and the tabs. Behind the tabs: whether anything that is chosen on this page can happen. */
	private fun extractPacketState(graphics: GuiGraphicsExtractor) {
		for (delay in allDelays) delay.slider?.let { graphics.text(font, delay.label, it.x - 6 - font.width(delay.label), it.y + 5, Colors.TEXT) }
		graphics.text(font, SHOW, tabs.first().x - 6 - font.width(SHOW), tabs.first().y + 5, Colors.TEXT)
		val held = PacketDelay.onHold
		val (texts, color) = when {
			!PacketTap.control -> listOf("Packet control is off", "Off") to Colors.TEXT_MUTED
			!MasterSwitch.allowsRestricted && ServerAccess.place != Place.NOWHERE -> listOf("Off here") to Colors.ORANGE
			held > 0 -> listOf("$held held") to Colors.ORANGE
			else -> return
		}
		val start = tabs.last().right + 6
		val text = texts.firstOrNull { font.width(it) <= right - start } ?: texts.last()
		graphics.text(font, text, start, tabs.last().y + 5, color)
	}

	/** Also runs when something else replaces the screen, such as being disconnected. */
	override fun removed() {
		ServerHealth.onPage = false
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
		const val TITLE_HEIGHT = 18
		const val SHOW = "Show:"

		val VERSIONS: String = FabricLoader.getInstance().getModContainer(Wisp.MOD_ID).orElseThrow().metadata.version.friendlyString
			.let { "Minecraft ${SharedConstants.getCurrentVersion().name()}, Wisp $it" }
	}
}
