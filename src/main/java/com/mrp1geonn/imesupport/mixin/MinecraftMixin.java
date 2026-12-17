package com.mrp1geonn.imesupport.mixin;

import com.mrp1geonn.imesupport.ime.ImeManager;
import com.mrp1geonn.imesupport.ui.gpu.FastBackdropBlur;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * - Resets IME text-input focus right before switching screens so gameplay always has WASD unblocked.
 * - Cleanly shuts down native OS IME hooks on client close.
 */
@Mixin(Minecraft.class)
public final class MinecraftMixin {
	@Inject(method = "setScreen", at = @At("HEAD"))
	private void imesupport$onBeforeSetScreen(Screen screen, CallbackInfo ci) {
		ImeManager.onScreenChanged((Minecraft) (Object) this, false);
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void imesupport$onClose(CallbackInfo ci) {
		FastBackdropBlur.close();
		ImeManager.shutdown();
	}
}
