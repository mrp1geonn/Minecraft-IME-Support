package com.mrp1geonn.imesupport.ui.gpu;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import net.minecraft.client.renderer.texture.DynamicTexture;

/**
 * GPU-backed DynamicTexture configured with hardware bilinear filtering (CLAMP_TO_EDGE + LINEAR)
 * for smooth anti-aliased SDF corners and SVG icons on Apple Silicon, AMD, Intel, and NVIDIA GPUs.
 *
 * Immediately releases the CPU-side NativeImage after GPU upload so pixel data lives strictly in VRAM.
 */
public final class LinearDynamicTexture extends DynamicTexture {
	public LinearDynamicTexture(String label, NativeImage pixels) {
		super(() -> label, pixels);
		this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
		// Free CPU off-heap NativeImage immediately after upload to VRAM; zero duplicate RAM usage.
		this.setPixels(null);
	}
}
