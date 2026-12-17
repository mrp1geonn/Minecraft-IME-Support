package com.mrp1geonn.imesupport.mixin;

import com.mrp1geonn.imesupport.IMESupportClient;
import com.mrp1geonn.imesupport.util.KeyBindsSync;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Arrays;

/**
 * Registers IME Support's KeyMapping into Options.keyMappings right before Options.load()
 * and syncs auto-detected UI language from options.txt without Fabric API.
 */
@Mixin(Options.class)
public final class OptionsMixin {
	@Mutable
	@Shadow
	@Final
	public KeyMapping[] keyMappings;

	@Shadow
	public String languageCode;

	@Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;load()V"))
	private void imesupport$registerKeyMapping(CallbackInfo ci) {
		KeyMapping km = KeyBindsSync.getOrCreateKeyMapping();
		for (KeyMapping existing : this.keyMappings) {
			if (existing == km) {
				return;
			}
		}
		KeyMapping[] expanded = Arrays.copyOf(this.keyMappings, this.keyMappings.length + 1);
		expanded[this.keyMappings.length] = km;
		this.keyMappings = expanded;
	}

	@Inject(method = "load", at = @At("TAIL"))
	private void imesupport$afterOptionsLoad(CallbackInfo ci) {
		IMESupportClient.onMinecraftLanguageChanged(this.languageCode);
		KeyBindsSync.syncAfterOptionsLoad();
	}
}
