package net.jerryxf.wisp.client.render

import net.minecraft.core.BlockPos

/** Highlights a hand-picked set of block positions. Only touched from the client thread. */
object BlockMarks : FrameListener {
	private val marks = LinkedHashSet<BlockPos>()
	private val color = Draw.rgb(0xAA55FF)

	var throughWalls = true

	val count: Int get() = marks.size

	/** Adds the position, or removes it if it was already marked. Returns true when it is now marked. */
	fun toggle(pos: BlockPos): Boolean {
		val key = pos.immutable()
		return if (marks.remove(key)) false else marks.add(key)
	}

	fun clear(): Int = marks.size.also { marks.clear() }

	override fun onFrame(frame: FrameContext) {
		for (pos in marks) Draw.block(pos, color, fillAlpha = 0.2f, throughWalls = throughWalls)
	}
}
