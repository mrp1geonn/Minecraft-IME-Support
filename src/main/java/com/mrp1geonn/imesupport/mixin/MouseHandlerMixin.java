package com.mrp1geonn.imesupport.mixin;

import com.mrp1geonn.imesupport.IMESupportClient;
import com.mrp1geonn.imesupport.ime.ImeManager;
import com.mrp1geonn.imesupport.ui.IMESupportScreen;
import com.mrp1geonn.imesupport.util.KeyNames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonInfo;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Event-driven mouse hook for:
 * 1. Left-clicking an IME candidate item in-game to select/commit it without losing EditBox focus.
 * 2. Opening/closing IME Support via extra mouse buttons (Mouse 3..8).
 */
@Mixin(MouseHandler.class)
public final class MouseHandlerMixin {
	@Shadow @Final private Minecraft minecraft;

	@Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
	private void imesupport$onMouseButton(long window, MouseButtonInfo buttonInfo, int action, CallbackInfo ci) {
		if (action != GLFW.GLFW_PRESS || window != this.minecraft.getWindow().handle() || this.minecraft.getOverlay() != null) {
			return;
		}

		// 1. Left-click candidate selection when composing in Chat / Anvil / Book / Sign
		if (buttonInfo.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT && this.minecraft.screen != null
				&& !(this.minecraft.screen instanceof IMESupportScreen)) {
			MouseHandler self = (MouseHandler) (Object) this;
			double guiX = self.getScaledXPos(this.minecraft.getWindow());
			double guiY = self.getScaledYPos(this.minecraft.getWindow());
			if (ImeManager.handleCandidateClick(guiX, guiY)) {
				ci.cancel();
				return;
			}
		}

		// 2. Extra mouse button hotkey (Mouse 3..8)
		int menuKey = IMESupportClient.getMenuKey();
		if (menuKey < 0 || !IMESupportClient.isMenuKeyMouse()) {
			return;
		}
		if ((buttonInfo.modifiers() & KeyNames.ACTIVE_MODIFIER_MASK) != 0 || buttonInfo.button() != menuKey) {
			return;
		}
		Screen current = this.minecraft.screen;
		if (current instanceof IMESupportScreen screen) {
			if (!screen.isListeningForKey()) {
				screen.onClose();
				ci.cancel();
			}
			return;
		}
		if (current == null || current instanceof TitleScreen || current instanceof PauseScreen) {
			IMESupportClient.openMenu(this.minecraft, current);
			ci.cancel();
		}
	}
}
