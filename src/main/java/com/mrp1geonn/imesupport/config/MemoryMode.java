package com.mrp1geonn.imesupport.config;

/**
 * Controls whether menu GPU/SVG assets are completely unloaded when closed
 * or kept resident in RAM/VRAM for slow laptop HDDs.
 */
public enum MemoryMode {
	UNLOAD_TO_DISK,
	KEEP_IN_RAM;

	public static MemoryMode parse(String value) {
		if (value != null) {
			for (MemoryMode mode : values()) {
				if (mode.name().equalsIgnoreCase(value.trim())) {
					return mode;
				}
			}
		}
		return UNLOAD_TO_DISK;
	}
}
