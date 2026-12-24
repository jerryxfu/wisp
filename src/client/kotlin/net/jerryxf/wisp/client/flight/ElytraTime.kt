package net.jerryxf.wisp.client.flight

import net.minecraft.core.registries.Registries
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.enchantment.EnchantmentHelper
import net.minecraft.world.item.enchantment.Enchantments
import java.util.Locale

/** How long the elytra a player wears still carries them. */
class ElytraTime private constructor(val seconds: Int, private val exact: Boolean) {
	/** `7:11`, or `~28:44` when it depends on luck. */
	override fun toString(): String {
		val time = if (seconds >= 3600) "%d:%02d:%02d".format(Locale.ROOT, seconds / 3600, seconds / 60 % 60, seconds % 60)
		else "%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)
		return if (exact) time else "~$time"
	}

	companion object {
		/** Null when it never wears out. */
		fun of(player: Player): ElytraTime? {
			val stack = EquipmentSlot.VALUES.firstOrNull { LivingEntity.canGlideUsing(player.getItemBySlot(it), it) }
				?.let(player::getItemBySlot) ?: return null
			if (!stack.isDamageableItem) return null

			// Gliding costs 1 durability per second and stops at the last one, before the elytra breaks.
			val hits = stack.maxDamage - stack.damageValue - 1
			// Each level of Unbreaking makes it last once more as long, on average. An elytra does not count as armor here.
			val unbreaking = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.UNBREAKING)
				.map { EnchantmentHelper.getItemEnchantmentLevel(it, stack) }.orElse(0)
			return ElytraTime(hits * (unbreaking + 1), exact = unbreaking == 0)
		}
	}
}
