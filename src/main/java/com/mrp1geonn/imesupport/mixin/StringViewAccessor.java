package com.mrp1geonn.imesupport.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.client.gui.components.MultilineTextField$StringView")
public interface StringViewAccessor {
	@Accessor("beginIndex")
	int imesupport$beginIndex();
}
