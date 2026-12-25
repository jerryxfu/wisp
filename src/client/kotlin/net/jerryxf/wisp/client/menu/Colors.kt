package net.jerryxf.wisp.client.menu

/** From the palette at jerryxf.net/style, made around #abcdef. Some are see-through to sit on the game's own backgrounds. */
internal object Colors {
	const val MAIN = 0xFFABCDEF.toInt()
	const val MAIN_DARK = 0xFF3A6089.toInt()
	const val GREEN = 0xFFA2D2AB.toInt()
	const val GREEN_DARK = 0xFF426F4C.toInt()
	const val ORANGE = 0xFFF0B68F.toInt()
	const val ORANGE_DARK = 0xFF955B3A.toInt()
	const val YELLOW_VIVID = 0xFFF0CF4C.toInt()
	const val ORANGE_VIVID = 0xFFED8641.toInt()
	const val RED = 0xFFEA9794.toInt()
	const val RED_DARK = 0xFF8D4443.toInt()
	const val RED_VIVID = 0xFFE15957.toInt()
	const val GREEN_VIVID = 0xFF4EB068.toInt()
	const val PURPLE_VIVID = 0xFF886ACF.toInt()
	const val PINK_VIVID = 0xFFD863A0.toInt()
	const val BLUE_VIVID = 0xFF6290E7.toInt()
	const val TEAL_VIVID = 0xFF21ADAD.toInt()

	const val TEXT = 0xFFFCFCFC.toInt()
	const val TEXT_MUTED = 0xC0D1D1D1.toInt()
	const val TEXT_ON_MAIN = 0xFF121212.toInt()
	const val GRAY = 0xFF8C8C8C.toInt()
	const val GRAY_LIGHT = 0xFFD1D1D1.toInt()
	const val GRAY_DARK = 0xFF484848.toInt()
	const val BLACK = 0xFF090909.toInt()

	/** Buttons and switches. */
	const val CONTROL = 0xE01D1D1D.toInt()
	const val CONTROL_BORDER = 0xFF6A6A6A.toInt()

	const val LINE = 0x30D1D1D1
	const val PANEL = 0x70121212
	const val SELECTED = 0x50ABCDEF
	const val HOVER = 0x28ABCDEF

	/** Behind an unfolded feature, and over the ones that are not while another is. */
	const val UNFOLDED = 0x1CABCDEF
	const val DIMMED = 0xA0090909.toInt()

	/**
	 * One per searched word, from the vivid row: yellow, pink, blue, orange, teal, purple. In this order
	 * neighbours stay easy to tell apart, also for colour-blind eyes. After the last comes the first again.
	 */
	val WORDS = intArrayOf(0xF0CF4C, 0xD863A0, 0x6290E7, 0xED8641, 0x21ADAD, 0x886ACF)
}
