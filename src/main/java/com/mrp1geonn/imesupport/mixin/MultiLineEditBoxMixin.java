package com.mrp1geonn.imesupport.mixin;

import com.mrp1geonn.imesupport.ime.ImeManager;
import com.mrp1geonn.imesupport.ui.MultilineTextFieldBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractTextAreaWidget;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.MultilineTextField;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tracks exact word-wrapped cursor line/column + scroll offset for MultiLineEditBox (Book & Quill, etc.)
 * using MultilineTextField.getLineView() for pixel-exact caret X with zero per-frame String churn.
 */
@Mixin(MultiLineEditBox.class)
public abstract class MultiLineEditBoxMixin extends AbstractTextAreaWidget {
	@Shadow @Final private Font font;
	@Shadow @Final private MultilineTextField textField;

	@Unique private String imesupport$lastValue;
	@Unique private int imesupport$lastStart = -1;
	@Unique private int imesupport$lastCur = -1;
	@Unique private int imesupport$lastCaretOffset;

	protected MultiLineEditBoxMixin(int x, int y, int width, int height, Component message) {
		super(x, y, width, height, message);
	}

	@Inject(method = "setFocused", at = @At("TAIL"))
	private void imesupport$onMultiLineFocus(boolean focused, CallbackInfo ci) {
		ImeManager.onTextFocusChanged(Minecraft.getInstance(), focused && this.visible);
	}

	@Inject(method = "renderDecorations", at = @At("TAIL"))
	private void imesupport$onRenderDecorations(GuiGraphics g, CallbackInfo ci) {
		if (!this.isFocused() || !this.visible) {
			return;
		}
		int lineCount = Math.max(1, this.textField.getLineCount());
		int lineIdx = Math.max(0, Math.min(this.textField.getLineAtCursor(), lineCount - 1));
		int caretX = this.getInnerLeft();
		int caretY = this.getInnerTop() + lineIdx * this.font.lineHeight - (int) Math.round(this.scrollAmount());

		String full = this.textField.value();
		int cur = Math.max(0, Math.min(this.textField.cursor(), full.length()));
		int lineStart = 0;
		if (this.textField instanceof MultilineTextFieldBridge bridge) {
			lineStart = Math.max(0, Math.min(bridge.imesupport$getLineBeginIndex(lineIdx), cur));
		}
		if (full != this.imesupport$lastValue || lineStart != this.imesupport$lastStart || cur != this.imesupport$lastCur) {
			this.imesupport$lastValue = full;
			this.imesupport$lastStart = lineStart;
			this.imesupport$lastCur = cur;
			this.imesupport$lastCaretOffset = cur > lineStart ? this.font.width(full.substring(lineStart, cur)) : 0;
		}
		caretX += this.imesupport$lastCaretOffset;

		caretX = Math.max(this.getInnerLeft(), Math.min(this.getX() + this.getWidth() - 4, caretX));
		caretY = Math.max(this.getInnerTop(), Math.min(this.getY() + this.getHeight() - this.font.lineHeight, caretY));

		ImeManager.updateCaretGui(Minecraft.getInstance(), caretX, caretY, this.font.lineHeight + 1);
		ImeManager.queueOverlay(this.font, caretX, caretY, this.font.lineHeight + 1, -1, this.getX(), this.getY(), this.getWidth(), this.getHeight());
	}
}
