package com.mrp1geonn.imesupport.mixin;

import com.mrp1geonn.imesupport.ime.ImeManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tracks focus, editable state, and exact caret coordinates for all EditBox inputs
 * (Chat, Anvil, Command Blocks, Creative Search, Server Address, World Name, etc.)
 * with zero per-frame String allocations while idle.
 */
@Mixin(EditBox.class)
public abstract class EditBoxMixin extends AbstractWidget {
	@Shadow @Final private Font font;
	@Shadow private String value;
	@Shadow private boolean isEditable;
	@Shadow private int displayPos;
	@Shadow private int cursorPos;
	@Shadow private int textX;
	@Shadow private int textY;

	@Unique private String imesupport$lastValue;
	@Unique private int imesupport$lastStart = -1;
	@Unique private int imesupport$lastEnd = -1;
	@Unique private int imesupport$lastCaretOffset;

	protected EditBoxMixin(int x, int y, int width, int height, Component message) {
		super(x, y, width, height, message);
	}

	@Inject(method = "setFocused", at = @At("TAIL"))
	private void imesupport$onFocusChange(boolean focused, CallbackInfo ci) {
		ImeManager.onTextFocusChanged(Minecraft.getInstance(), focused && this.isEditable && this.visible);
	}

	@Inject(method = "setEditable", at = @At("TAIL"))
	private void imesupport$onEditableChange(boolean editable, CallbackInfo ci) {
		if (this.isFocused()) {
			ImeManager.onTextFocusChanged(Minecraft.getInstance(), editable && this.visible);
		}
	}

	@Inject(method = "renderWidget", at = @At("TAIL"))
	private void imesupport$onRenderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
		if (!this.isFocused() || !this.isEditable || !this.visible) {
			return;
		}
		int len = this.value.length();
		int start = Math.max(0, Math.min(this.displayPos, len));
		int end = Math.max(start, Math.min(this.cursorPos, len));
		if (this.value != this.imesupport$lastValue || start != this.imesupport$lastStart || end != this.imesupport$lastEnd) {
			this.imesupport$lastValue = this.value;
			this.imesupport$lastStart = start;
			this.imesupport$lastEnd = end;
			this.imesupport$lastCaretOffset = end > start ? this.font.width(this.value.substring(start, end)) : 0;
		}
		int caretX = this.textX + this.imesupport$lastCaretOffset;
		int caretY = this.textY;

		ImeManager.updateCaretGui(Minecraft.getInstance(), caretX, caretY, 10);
		ImeManager.queueOverlay(this.font, caretX, caretY, 10, -1, this.getX(), this.getY(), this.getWidth(), this.getHeight());
	}
}
