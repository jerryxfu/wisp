package net.jerryxf.wisp.client.menu

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import java.text.Normalizer

/**
 * What is typed in the search box, cut into words. Works as the search in Shelf does: every word has
 * to be found, anywhere and in any order, case and accents do not count, and each word is marked in
 * a colour of its own.
 */
class SearchWords(typed: String) {
	private val words = Normalizer.normalize(typed.lowercase(), Normalizer.Form.NFD)
		.replace(Regex("[\\u0300-\\u036f]"), "")
		.split(' ').filter { it.isNotEmpty() }

	val isEmpty: Boolean get() = words.isEmpty()

	/** Whether every word is in at least one of the texts. */
	fun match(texts: List<String>): Boolean = words.all { word -> texts.any { it.contains(word, ignoreCase = true) } }

	/** Whether at least one word is in the text. */
	fun touch(text: String): Boolean = words.any { text.contains(it, ignoreCase = true) }

	/** Draws a line of text with the words in it marked. */
	fun draw(graphics: GuiGraphicsExtractor, font: Font, text: String, x: Int, y: Int, color: Int) {
		for ((range, word) in marks(text)) {
			val from = x + font.width(text.substring(0, range.first))
			val to = x + font.width(text.substring(0, range.last + 1))
			val mark = Colors.WORDS[word % Colors.WORDS.size]
			graphics.fill(from - 1, y - 1, to, y + 9, 0x70000000 or mark)
			graphics.outline(from - 1, y - 1, to - from + 1, 10, 0xD0000000.toInt() or mark)
		}
		graphics.text(font, text, x, y, color)
	}

	/** Every place a word is found at, with the word's number. Letters two words share are the earlier word's. */
	fun marks(text: String): List<Pair<IntRange, Int>> {
		if (isEmpty) return emptyList()
		val owner = IntArray(text.length) { -1 }
		words.forEachIndexed { number, word ->
			var at = text.indexOf(word, ignoreCase = true)
			while (at >= 0) {
				for (i in at until at + word.length) if (owner[i] < 0) owner[i] = number
				at = text.indexOf(word, at + word.length, ignoreCase = true)
			}
		}
		return buildList {
			var start = 0
			for (i in 1..text.length) {
				if (i < text.length && owner[i] == owner[start]) continue
				if (owner[start] >= 0) add(start until i to owner[start])
				start = i
			}
		}
	}
}
