package com.mrp1geonn.imesupport.mixin;

import com.mrp1geonn.imesupport.IMESupportClient;
import com.mrp1geonn.imesupport.util.KeyNames;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.KeyEvent;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Event-driven keyboard menu hotkey hook (supports Numpad and ignores NumLock/CapsLock flags).
 */
@Mixin(KeyboardHandler.class)
public final class KeyboardHandlerMixin {
	@Shadow @Final private Minecraft minecraft;

	@Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
	private void imesupport$onKeyPress(long window, int action, KeyEvent event, CallbackInfo ci) {
		int menuKey = IMESupportClient.getMenuKey();
		if (menuKey < 0 || IMESupportClient.isMenuKeyMouse() || action != GLFW.GLFW_PRESS) {
			return;
		}
		if ((event.modifiers() & KeyNames.ACTIVE_MODIFIER_MASK) != 0 || event.key() != menuKey) {
			return;
		}
		if (window != this.minecraft.getWindow().handle() || this.minecraft.getOverlay() != null) {
			return;
		}
		Screen current = this.minecraft.screen;
		if (current == null || current instanceof TitleScreen || current instanceof PauseScreen) {
			IMESupportClient.openMenu(this.minecraft, current);
			ci.cancel();
		}
	}
}
