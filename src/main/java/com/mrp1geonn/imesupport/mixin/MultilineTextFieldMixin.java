package com.mrp1geonn.imesupport.mixin;

import com.mrp1geonn.imesupport.ui.MultilineTextFieldBridge;
import net.minecraft.client.gui.components.MultilineTextField;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;

@Mixin(MultilineTextField.class)
public abstract class MultilineTextFieldMixin implements MultilineTextFieldBridge {
	@Shadow @Final private List<?> displayLines;

	@Override
	public int imesupport$getLineBeginIndex(int lineIdx) {
		if (this.displayLines == null || this.displayLines.isEmpty()) {
			return 0;
		}
		int clamped = Math.max(0, Math.min(lineIdx, this.displayLines.size() - 1));
		Object view = this.displayLines.get(clamped);
		return view instanceof StringViewAccessor acc ? acc.imesupport$beginIndex() : 0;
	}
}
