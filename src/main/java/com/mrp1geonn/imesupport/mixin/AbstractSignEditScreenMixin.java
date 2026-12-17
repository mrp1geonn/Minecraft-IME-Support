package com.mrp1geonn.imesupport.mixin;

import com.mrp1geonn.imesupport.ime.ImeManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.font.TextFieldHelper;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Pixel-exact caret & candidate placement for Standing, Wall, and Hanging Signs.
 * Mirrors AbstractSignEditScreen.renderSignText geometry and places the candidate popup
 * cleanly below the sign so it never covers any of the 4 sign text lines.
 */
@Mixin(AbstractSignEditScreen.class)
public abstract class AbstractSignEditScreenMixin extends Screen {
	@Shadow @Final protected SignBlockEntity sign;
	@Shadow @Final private String[] messages;
	@Shadow private int line;
	@Shadow private TextFieldHelper signField;

	@Shadow protected abstract float getSignYOffset();
	@Shadow protected abstract Vector3f getSignTextScale();

	protected AbstractSignEditScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "init", at = @At("TAIL"))
	private void imesupport$onSignInit(CallbackInfo ci) {
		ImeManager.onTextFocusChanged(Minecraft.getInstance(), true);
	}

	@Inject(method = "removed", at = @At("TAIL"))
	private void imesupport$onSignRemoved(CallbackInfo ci) {
		ImeManager.onTextFocusChanged(Minecraft.getInstance(), false);
	}

	@Inject(method = "render", at = @At("TAIL"))
	private void imesupport$onSignRender(GuiGraphics g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
		int lineIdx = Math.max(0, Math.min(this.line, this.messages.length - 1));
		String lineText = this.messages[lineIdx] != null ? this.messages[lineIdx] : "";
		int lineW = this.font.width(lineText);
		int cursor = this.signField != null ? Math.max(0, Math.min(this.signField.getCursorPos(), lineText.length())) : lineText.length();
		int beforeCursorW = cursor > 0 ? this.font.width(lineText.substring(0, cursor)) : 0;

		Vector3f scale = this.getSignTextScale();
		int textLineH = this.sign.getTextLineHeight();
		int halfBlockH = (4 * textLineH) / 2;

		float localX = -(lineW / 2.0f) + beforeCursorW;
		float localY = lineIdx * textLineH - halfBlockH;
		float signBottomY = this.getSignYOffset() + (halfBlockH + 8) * scale.y();

		int caretX = Math.round(this.width / 2.0f + localX * scale.x());
		int caretY = Math.round(this.getSignYOffset() + localY * scale.y());
		int caretLineH = Math.max(10, Math.round(textLineH * scale.y()));
		int preferredPopupY = Math.round(signBottomY) + 8;

		int signBoxW = Math.round(96 * scale.x());
		int signBoxH = Math.round((4 * textLineH + 10) * scale.y());
		int signBoxX = Math.round(this.width / 2.0f - signBoxW / 2.0f);
		int signBoxY = Math.round(this.getSignYOffset() - (halfBlockH + 4) * scale.y());

		ImeManager.updateCaretGui(Minecraft.getInstance(), caretX, caretY, caretLineH);
		ImeManager.queueOverlay(this.font, caretX, caretY, caretLineH, preferredPopupY, signBoxX, signBoxY, signBoxW, signBoxH);
	}
}
