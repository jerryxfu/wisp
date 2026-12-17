package net.jerryxf.wisp

import net.minecraft.resources.Identifier
import org.slf4j.Logger
import org.slf4j.LoggerFactory

/** Constants shared by every source set. Wisp is client-only, so there is no common initializer. */
object Wisp {
	const val MOD_ID: String = "wisp"

	val logger: Logger = LoggerFactory.getLogger(MOD_ID)

	fun id(path: String): Identifier = Identifier.fromNamespaceAndPath(MOD_ID, path)
}
