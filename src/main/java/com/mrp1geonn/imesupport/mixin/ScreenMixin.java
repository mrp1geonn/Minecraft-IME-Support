package com.mrp1geonn.imesupport.mixin;

import com.mrp1geonn.imesupport.ime.ImeManager;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Renders the queued IME overlay (preedit pill, candidate popup, layout badge) on its own
 * top GuiGraphics stratum AFTER Screen.render() finishes — guaranteeing it always draws ABOVE
 * Chat CommandSuggestions (e.g. /advancement list), Anvil/Inventory slots, and Signs.
 */
@Mixin(Screen.class)
public final class ScreenMixin {
	@Inject(method = "renderWithTooltipAndSubtitles", at = @At("HEAD"))
	private void imesupport$clearPendingBeforeRender(GuiGraphics g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
		ImeManager.clearPendingOverlay();
	}

	@Inject(
			method = "renderWithTooltipAndSubtitles",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;renderDeferredElements()V")
	)
	private void imesupport$renderOverlayOnTopStratum(GuiGraphics g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
		if (ImeManager.hasPendingOverlay()) {
			g.nextStratum();
			ImeManager.renderPendingOverlay(g);
		}
	}
}
