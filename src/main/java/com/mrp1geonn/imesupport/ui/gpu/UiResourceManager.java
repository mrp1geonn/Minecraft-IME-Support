package com.mrp1geonn.imesupport.ui.gpu;

import com.mojang.blaze3d.platform.NativeImage;
import com.mrp1geonn.imesupport.config.MemoryMode;
import net.minecraft.client.Minecraft;

/**
 * Manages the GPU VRAM & RAM lifecycle of menu assets.
 *
 * - UNLOAD_TO_DISK (default): builds the 128 KB HiDPI GPU atlas on demand, and immediately
 *   releases GPU VRAM + font caches when the menu / typing closes (0 B idle footprint).
 * - KEEP_IN_RAM: keeps the 128 KB GPU atlas resident in VRAM after first open so slow HDDs
 *   never re-read SVG resources from disk.
 */
public final class UiResourceManager {
	private static boolean atlasLoaded = false;

	private UiResourceManager() {
	}

	public static void acquire(Minecraft minecraft) {
		if (atlasLoaded) {
			return;
		}
		NativeImage atlasPixels = UiGpuAtlas.buildAtlasImage();
		LinearDynamicTexture texture = null;
		try {
			texture = new LinearDynamicTexture("imesupport_ui_gpu_atlas", atlasPixels);
			minecraft.getTextureManager().register(UiGpuAtlas.ATLAS_ID, texture);
			atlasLoaded = true;
		} catch (RuntimeException e) {
			if (texture != null) {
				texture.close();
			} else {
				atlasPixels.close();
			}
			throw e;
		}
	}

	public static void onMenuClosed(Minecraft minecraft, MemoryMode memoryMode) {
		if (memoryMode == MemoryMode.UNLOAD_TO_DISK) {
			unloadNow(minecraft);
		}
	}

	public static void unloadNow(Minecraft minecraft) {
		if (!atlasLoaded) {
			return;
		}
		minecraft.getTextureManager().release(UiGpuAtlas.ATLAS_ID);
		atlasLoaded = false;
	}

	public static boolean isAtlasLoaded() {
		return atlasLoaded;
	}
}
