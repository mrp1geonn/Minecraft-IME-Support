package com.mrp1geonn.imesupport.config;

/**
 * Minimalist achromatic theme palette inspired by minimal.gallery + Windows 11 / macOS.
 * Colors are in 0xAARRGGBB format and tinted directly on the GPU.
 */
public enum ThemeMode {
	DARK(
			0xF4121215, // windowCanvas
			0xFF1A1A1E, // stageSurface
			0xFF232328, // cardSurface
			0xFF2C2C33, // hoverSurface
			0xFF3A3A42, // activePill
			0xFF28282E, // hairlineBorder
			0xFF3A3A44, // strongBorder
			0xFFF5F5F7, // textPrimary
			0xFFB4B4BC, // textSecondary
			0xFF7E7E87, // textMuted
			0xFFF0F0F4, // toggleTrackOn
			0xFF121215, // toggleKnobOn
			0xFF2E2E35, // toggleTrackOff
			0xFF9A9AA3, // toggleKnobOff
			0xFFF5F5F7  // activePillText
	),
	OLED(
			0xFF000000, // windowCanvas (true 100% pure black)
			0xFF121212, // stageSurface
			0xFF1D1D1D, // cardSurface
			0xFF272727, // hoverSurface
			0xFF353535, // activePill
			0xFF242424, // hairlineBorder
			0xFF363636, // strongBorder
			0xFFFFFFFF, // textPrimary
			0xFFB3B3B3, // textSecondary
			0xFF828282, // textMuted
			0xFFFFFFFF, // toggleTrackOn
			0xFF000000, // toggleKnobOn
			0xFF262626, // toggleTrackOff
			0xFF8E8E8E, // toggleKnobOff
			0xFFFFFFFF  // activePillText
	),
	LIGHT(
			0xFAFFFFFF, // windowCanvas (crisp pure white)
			0xFFF3F3F3, // stageSurface
			0xFFE7E7E7, // cardSurface
			0xFFDDDDDD, // hoverSurface
			0xFF161618, // activePill
			0xFFE6E6E6, // hairlineBorder
			0xFFD0D0D4, // strongBorder
			0xFF0D0D0F, // textPrimary
			0xFF4C4C52, // textSecondary
			0xFF75757D, // textMuted
			0xFF161618, // toggleTrackOn
			0xFFFFFFFF, // toggleKnobOn
			0xFFD4D4DA, // toggleTrackOff
			0xFFFFFFFF, // toggleKnobOff
			0xFFFFFFFF  // activePillText
	);

	public final int windowCanvas;
	public final int stageSurface;
	public final int cardSurface;
	public final int hoverSurface;
	public final int activePill;
	public final int hairlineBorder;
	public final int strongBorder;
	public final int textPrimary;
	public final int textSecondary;
	public final int textMuted;
	public final int toggleTrackOn;
	public final int toggleKnobOn;
	public final int toggleTrackOff;
	public final int toggleKnobOff;
	public final int activePillText;

	ThemeMode(
			int windowCanvas,
			int stageSurface,
			int cardSurface,
			int hoverSurface,
			int activePill,
			int hairlineBorder,
			int strongBorder,
			int textPrimary,
			int textSecondary,
			int textMuted,
			int toggleTrackOn,
			int toggleKnobOn,
			int toggleTrackOff,
			int toggleKnobOff,
			int activePillText
	) {
		this.windowCanvas = windowCanvas;
		this.stageSurface = stageSurface;
		this.cardSurface = cardSurface;
		this.hoverSurface = hoverSurface;
		this.activePill = activePill;
		this.hairlineBorder = hairlineBorder;
		this.strongBorder = strongBorder;
		this.textPrimary = textPrimary;
		this.textSecondary = textSecondary;
		this.textMuted = textMuted;
		this.toggleTrackOn = toggleTrackOn;
		this.toggleKnobOn = toggleKnobOn;
		this.toggleTrackOff = toggleTrackOff;
		this.toggleKnobOff = toggleKnobOff;
		this.activePillText = activePillText;
	}

	/**
	 * Computes exact backdrop dim ARGB color from user opacity (0..100%) consistently across all themes.
	 */
	public int computeBackdropDim(int opacityPercent) {
		if (opacityPercent <= 0) {
			return 0;
		}
		int alpha = Math.round(Math.min(100, opacityPercent) * 2.55f);
		return (alpha << 24);
	}

	public static ThemeMode parse(String value) {
		if (value != null) {
			for (ThemeMode mode : values()) {
				if (mode.name().equalsIgnoreCase(value.trim())) {
					return mode;
				}
			}
		}
		return DARK;
	}
}
