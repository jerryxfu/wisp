package net.jerryxf.wisp.client.menu

import net.fabricmc.loader.api.FabricLoader
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.net.PacketDelay
import net.jerryxf.wisp.client.render.EntityEsp
import net.jerryxf.wisp.client.settings.Feature
import net.jerryxf.wisp.client.settings.Features
import net.jerryxf.wisp.client.settings.MasterSwitch
import net.jerryxf.wisp.client.settings.MasterSwitch.Mode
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
 * [MasterSwitch]. Below it are the pages on the left and the open page's rows on the right.
 *
 * The feature rows are made from [Features], so a new feature shows up here by itself.
 */
class WispScreen(private val parent: Screen?) : Screen(Component.literal("Wisp")), RowContext {
	private enum class Page(val label: String) { FEATURES("Features"), SERVERS("Servers") }

	// Kept in fields because resizing the window builds all widgets again.
	private var page = Page.FEATURES
	private val unfolded = HashSet<Feature>()
	private var search: EditBox? = null

	/** A search unfolds features by itself. This is what the player folded or unfolded since it was typed. */
	private val foldedInSearch = HashMap<Feature, Boolean>()

	override var words = SearchWords("")
		private set

	private class Section(val feature: Feature, val head: FeatureRow, val options: List<OptionRow>)

	private var sections = emptyList<Section>()
	private var foldButtons = emptyList<FlatButton>()
	private lateinit var list: RowList
	private lateinit var addServer: AddServerRow
	private lateinit var listServer: FlatButton

	/** The frame around the choices of the master switch. */
	private var modes = ScreenRectangle.empty()

	private var left = 0
	private var right = 0

	override fun init() {
		val content = min(width - 16, 520)
		left = (width - content) / 2
		right = left + content
		addBanner()

		Page.entries.forEachIndexed { index, entry ->
			val count = {
				when (entry) {
					Page.FEATURES -> "(${Features.all.count { it.enabled.get() }}/${Features.all.size})"
					Page.SERVERS -> "(${ServerAccess.servers.size})"
				}
			}
			val button = PageButton(entry.label, count, { page == entry }) {
				page = entry
				refresh()
			}
			button.setRectangle(SIDEBAR_WIDTH, 18, left, BODY_TOP + index * 20)
			addRenderableWidget(button)
		}

		val listLeft = left + SIDEBAR_WIDTH + 6
		foldButtons = listOf(
			FlatButton("Expand all", 66) { foldAll(unfold = true) },
			FlatButton("Collapse all", 74) { foldAll(unfold = false) },
		)
		foldButtons[0].setPosition(listLeft, BODY_TOP)
		foldButtons[1].setPosition(listLeft + 70, BODY_TOP)
		foldButtons.forEach(::addRenderableWidget)
		search = EditBox(font, right - 120, BODY_TOP, 120, CONTROL_HEIGHT, search, Component.literal("Search")).also {
			it.setHint(Component.literal("Search").withStyle(EditBox.SEARCH_HINT_STYLE))
			it.setResponder { typed ->
				words = SearchWords(typed)
				foldedInSearch.clear()
				refresh()
			}
			addRenderableWidget(it)
		}

		val listTop = BODY_TOP + CONTROL_HEIGHT + 6
		list = addRenderableWidget(RowList(minecraft, right - listLeft, height - listTop - 8, listLeft, listTop))
		sections = Features.all.map { feature ->
			Section(feature, FeatureRow(feature, list.rowWidth, this), feature.options.map { OptionRow(it, this) })
		}
		addServer = AddServerRow(list.rowWidth) {
			ServerAccess.allow(it)
			refresh()
		}

		addRenderableWidget(FlatButton("Done", SIDEBAR_WIDTH, 19) { onClose() }).setPosition(left, height - 27)
		refresh()
	}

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
	}

	override fun isUnfolded(feature: Feature): Boolean =
		foldedInSearch[feature] ?: (feature in unfolded || feature.options.any { words.touch(it.name) })

	override val anyUnfolded: Boolean get() = sections.any { isUnfolded(it.feature) }

	override fun fold(feature: Feature, unfold: Boolean) {
		remember(feature, unfold)
		refresh()
	}

	private fun foldAll(unfold: Boolean) {
		Features.all.filter { it.options.isNotEmpty() }.forEach { remember(it, unfold) }
		refresh()
	}

	private fun remember(feature: Feature, unfold: Boolean) {
		if (!words.isEmpty) foldedInSearch[feature] = unfold
		else if (unfold) unfolded.add(feature)
		else unfolded.remove(feature)
	}

	/** Puts the rows for the open page and the searched words in the list. */
	private fun refresh() {
		for (section in sections) section.head.updateFoldButton()
		list.show(
			when (page) {
				Page.FEATURES -> sections
					.filter { words.match(listOf(it.feature.name, it.feature.description) + it.feature.options.map { option -> option.name }) }
					.flatMap { if (isUnfolded(it.feature)) listOf(it.head) + it.options else listOf(it.head) }
					.ifEmpty { listOf(NoteRow("No match.", list.rowWidth)) }

				Page.SERVERS -> listOf(addServer) + serverRows()
			}
		)
		foldButtons.forEach { it.visible = page == Page.FEATURES }
		updateListServer()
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

	override fun tick() = updateListServer()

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
			MasterSwitch.mode == Mode.ALL_OFF -> "Nothing runs." to Colors.GRAY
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

	/** Also runs when something else replaces the screen, such as being disconnected. */
	override fun removed() {
		for (section in sections) section.options.forEach(OptionRow::apply)
		SettingsFile.saveIfChanged()
	}

	override fun onClose() = minecraft.gui.setScreen(parent)

	private companion object {
		const val BANNER_TOP = 28
		const val BANNER_BOTTOM = 76
		const val BODY_TOP = 84
		const val SIDEBAR_WIDTH = 90

		val VERSIONS: String = FabricLoader.getInstance().getModContainer(Wisp.MOD_ID).orElseThrow().metadata.version.friendlyString
			.let { "Minecraft ${SharedConstants.getCurrentVersion().name()}, Wisp $it" }
	}
}
