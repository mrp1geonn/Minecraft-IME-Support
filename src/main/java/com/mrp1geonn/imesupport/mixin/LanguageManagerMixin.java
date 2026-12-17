package com.mrp1geonn.imesupport.mixin;

import com.mrp1geonn.imesupport.IMESupportClient;
import net.minecraft.client.resources.language.LanguageManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps IME Support's auto-detected UI language and CJK font priority in sync
 * whenever the player changes Minecraft's language in Options -> Language.
 */
@Mixin(LanguageManager.class)
public final class LanguageManagerMixin {
	@Inject(method = "setSelected", at = @At("TAIL"))
	private void imesupport$onLanguageSelected(String code, CallbackInfo ci) {
		IMESupportClient.onMinecraftLanguageChanged(code);
	}
}
