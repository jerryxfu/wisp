package net.jerryxf.wisp.client.mixin;

import net.jerryxf.wisp.client.speedrun.PieDisplay;
import net.minecraft.client.gui.components.debugchart.ProfilerPieChart;
import net.minecraft.util.profiling.ProfileResults;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Gives {@link PieDisplay} what the game measured for its own pie chart. */
@Mixin(ProfilerPieChart.class)
public abstract class ProfilerPieChartMixin {
	@Inject(method = "setPieChartResults", at = @At("HEAD"))
	private void wisp$onResults(@Nullable ProfileResults results, CallbackInfo ci) {
		PieDisplay.onResults(results);
	}
}
