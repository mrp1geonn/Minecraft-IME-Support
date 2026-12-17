package com.mrp1geonn.imesupport.mixin;

import com.mrp1geonn.imesupport.IMESupportClient;
import com.mrp1geonn.imesupport.ui.I18n;
import com.mrp1geonn.imesupport.util.KeyBindsSync;
import net.minecraft.client.resources.language.ClientLanguage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Provides localized Controls -> Key Binds labels for IME Support even when Fabric API is absent.
 */
@Mixin(ClientLanguage.class)
public final class ClientLanguageMixin {
	private static final String MODMENU_SUMMARY_KEY = "modmenu.summaryTranslation." + IMESupportClient.MOD_ID;
	private static final String MODMENU_DESC_KEY = "modmenu.descriptionTranslation." + IMESupportClient.MOD_ID;

	@Inject(method = "getOrDefault", at = @At("HEAD"), cancellable = true)
	private void imesupport$getOrDefault(String key, String fallback, CallbackInfoReturnable<String> cir) {
		if (KeyBindsSync.CATEGORY_LANG_KEY.equals(key)) {
			cir.setReturnValue("IME Support");
		} else if (KeyBindsSync.KEY_OPEN_MENU_ID.equals(key)) {
			cir.setReturnValue(I18n.keyBindOpenMenu(IMESupportClient.getActiveLanguage()));
		} else if (MODMENU_SUMMARY_KEY.equals(key) || MODMENU_DESC_KEY.equals(key)) {
			cir.setReturnValue(I18n.modDescription(IMESupportClient.getActiveLanguage()));
		}
	}

	@Inject(method = "has", at = @At("HEAD"), cancellable = true)
	private void imesupport$has(String key, CallbackInfoReturnable<Boolean> cir) {
		if (KeyBindsSync.CATEGORY_LANG_KEY.equals(key)
				|| KeyBindsSync.KEY_OPEN_MENU_ID.equals(key)
				|| MODMENU_SUMMARY_KEY.equals(key)
				|| MODMENU_DESC_KEY.equals(key)) {
			cir.setReturnValue(true);
		}
	}
}
