package com.mrp1geonn.imesupport.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import com.mrp1geonn.imesupport.util.KeyBindsSync;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps our mod config synchronized whenever the user rebinds IME Support inside vanilla Controls.
 */
@Mixin(KeyMapping.class)
public final class KeyMappingMixin {
	@Inject(method = "setKey", at = @At("TAIL"))
	private void imesupport$onSetKey(InputConstants.Key key, CallbackInfo ci) {
		if ((Object) this == KeyBindsSync.getKeyMapping()) {
			KeyBindsSync.onVanillaKeyChanged(key);
		}
	}
}
