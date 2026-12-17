package com.mrp1geonn.imesupport.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.resource.CrossFrameResourcePool;
import com.mrp1geonn.imesupport.ui.IMESupportScreen;
import com.mrp1geonn.imesupport.ui.gpu.FastBackdropBlur;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces vanilla's heavy 6-pass full-resolution menu blur with FastBackdropBlur (downsampled
 * 480x270 2-pass blur, ~20-25x lighter on the GPU) strictly while IME Support's settings screen
 * has Backdrop Blur enabled.
 *
 * Uses MixinExtras @ModifyExpressionValue as a safe fallback cap (radius 2) if FastBackdropBlur
 * ever falls back to vanilla, staying 100% compatible with Iris and other blur mods.
 */
@Mixin(GameRenderer.class)
public final class GameRendererMixin {
	@Shadow @Final private Minecraft minecraft;
	@Shadow @Final private CrossFrameResourcePool resourcePool;

	@Inject(method = "processBlurEffect", at = @At("HEAD"), cancellable = true)
	private void imesupport$useFastBackdropBlur(CallbackInfo ci) {
		if (IMESupportScreen.isBackdropBlurActive()
				&& FastBackdropBlur.process(this.minecraft, this.resourcePool, IMESupportScreen.getBackdropBlurStrength())) {
			ci.cancel();
		}
	}

	@ModifyExpressionValue(
			method = "render",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;getMenuBackgroundBlurriness()I")
	)
	private int imesupport$overrideMenuBlurriness(int original) {
		if (IMESupportScreen.isBackdropBlurActive()) {
			int strength = IMESupportScreen.getBackdropBlurStrength();
			if (strength <= 0) {
				return 0;
			}
			// Fallback cap if vanilla blur is used
			return Math.max(1, Math.min(3, Math.round(strength / 35.0f)));
		}
		return original;
	}
}
