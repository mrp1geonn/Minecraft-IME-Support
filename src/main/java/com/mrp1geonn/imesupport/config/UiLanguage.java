package com.mrp1geonn.imesupport.config;

import java.util.Locale;

/**
 * Full 5-language UI localization for global release:
 * English (default fallback), Japanese, Simplified Chinese, Korean, Russian.
 */
public enum UiLanguage {
	EN("English"),
	JA("日本語"),
	ZH("简体中文"),
	KO("한국어"),
	RU("Русский");

	public final String nativeName;

	UiLanguage(String nativeName) {
		this.nativeName = nativeName;
	}

	/**
	 * Parses an explicit language code from config, or returns null for "AUTO" / missing / invalid.
	 */
	public static UiLanguage parseExplicit(String value) {
		if (value == null) {
			return null;
		}
		String trimmed = value.trim();
		if (trimmed.isEmpty() || "AUTO".equalsIgnoreCase(trimmed)) {
			return null;
		}
		for (UiLanguage lang : values()) {
			if (lang.name().equalsIgnoreCase(trimmed)) {
				return lang;
			}
		}
		return null;
	}

	public static UiLanguage parse(String value) {
		UiLanguage explicit = parseExplicit(value);
		return explicit != null ? explicit : EN;
	}

	/**
	 * Maps Minecraft's options.languageCode (e.g. "ja_jp", "zh_cn", "ko_kr", "ru_ru", "es_es")
	 * to a supported mod UI language, falling back to English for unsupported languages.
	 */
	public static UiLanguage fromMinecraftCode(String mcCode) {
		if (mcCode == null || mcCode.isBlank()) {
			return EN;
		}
		String low = mcCode.trim().toLowerCase(Locale.ROOT);
		if (low.startsWith("ja")) {
			return JA;
		}
		if (low.startsWith("zh") || low.equals("lzh")) {
			return ZH;
		}
		if (low.startsWith("ko")) {
			return KO;
		}
		if (low.startsWith("ru")) {
			return RU;
		}
		return EN;
	}
}
