package com.mrp1geonn.imesupport;

import com.mrp1geonn.imesupport.config.MemoryMode;
import com.mrp1geonn.imesupport.config.ModConfig;
import com.mrp1geonn.imesupport.config.UiLanguage;
import com.mrp1geonn.imesupport.ime.ImeManager;
import com.mrp1geonn.imesupport.ui.IMESupportScreen;
import com.mrp1geonn.imesupport.ui.UiFonts;
import com.mrp1geonn.imesupport.ui.gpu.UiResourceManager;
import com.mrp1geonn.imesupport.util.KeyBindsSync;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-only entrypoint for IME Support (zero Fabric API, zero idle tick/render hooks).
 */
public final class IMESupportClient implements ClientModInitializer {
	public static final String MOD_ID = "imesupport";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static int menuKey = GLFW.GLFW_KEY_DELETE;
	private static boolean menuKeyMouse = false;
	private static UiLanguage activeLanguage = UiLanguage.EN;
	private static boolean customLanguage = false;
	private static ModConfig cachedConfig;

	@Override
	public void onInitializeClient() {
		ModConfig initial = new ModConfig();
		initial.loadFromDisk();
		menuKey = initial.getMenuKey();
		menuKeyMouse = initial.isMenuKeyMouse();
		activeLanguage = initial.getLanguage();
		customLanguage = initial.isCustomLanguage();
		ImeManager.syncFromConfig(initial);
		KeyBindsSync.applyFromMod(menuKey, menuKeyMouse, false);
		if (initial.getMemoryMode() == MemoryMode.KEEP_IN_RAM) {
			cachedConfig = initial;
		}
	}

	public static int getMenuKey() {
		return menuKey;
	}

	public static boolean isMenuKeyMouse() {
		return menuKeyMouse;
	}

	public static UiLanguage getActiveLanguage() {
		return activeLanguage;
	}

	public static void setActiveLanguage(UiLanguage language) {
		setActiveLanguage(language, true);
	}

	public static void setActiveLanguage(UiLanguage language, boolean userExplicit) {
		if (language != null) {
			activeLanguage = language;
			if (userExplicit) {
				customLanguage = true;
			}
			UiFonts.clearCache();
		}
	}

	/**
	 * Reads Minecraft's current language code and maps it to a supported UI language,
	 * defaulting to English when Minecraft's language is unsupported or not loaded yet.
	 */
	public static UiLanguage detectMinecraftLanguage() {
		try {
			Minecraft mc = Minecraft.getInstance();
			if (mc != null && mc.options != null && mc.options.languageCode != null) {
				return UiLanguage.fromMinecraftCode(mc.options.languageCode);
			}
		} catch (Throwable ignored) {
		}
		return UiLanguage.EN;
	}

	/**
	 * Called after Options.load() and whenever the player changes language in Minecraft's settings.
	 */
	public static void onMinecraftLanguageChanged(String mcLangCode) {
		UiLanguage detected = UiLanguage.fromMinecraftCode(mcLangCode);
		if (!customLanguage) {
			activeLanguage = detected;
			if (cachedConfig != null) {
				cachedConfig.applyAutoLanguage(detected);
			}
		}
		UiFonts.clearCache();
	}

	public static void setMenuBind(int code, boolean isMouse) {
		menuKey = code;
		menuKeyMouse = isMouse;
		KeyBindsSync.applyFromMod(code, isMouse, true);
	}

	public static void applyBindFromControls(int code, boolean isMouse) {
		if (menuKey == code && menuKeyMouse == isMouse) {
			return;
		}
		menuKey = code;
		menuKeyMouse = isMouse;
		ModConfig cfg = cachedConfig;
		if (cfg == null) {
			cfg = new ModConfig();
			cfg.loadFromDisk();
		}
		cfg.setMenuBind(code, isMouse);
		cfg.saveToDisk();
	}

	public static Screen createMenuScreen(Screen parent) {
		ModConfig cfg = cachedConfig;
		if (cfg == null) {
			cfg = new ModConfig();
			cfg.loadFromDisk();
		}
		menuKey = cfg.getMenuKey();
		menuKeyMouse = cfg.isMenuKeyMouse();
		activeLanguage = cfg.getLanguage();
		customLanguage = cfg.isCustomLanguage();
		ImeManager.syncFromConfig(cfg);
		return new IMESupportScreen(parent, cfg);
	}

	public static void openMenu(Minecraft minecraft, Screen parent) {
		minecraft.setScreen(createMenuScreen(parent));
	}

	public static void onMenuClosed(Minecraft minecraft, ModConfig config) {
		menuKey = config.getMenuKey();
		menuKeyMouse = config.isMenuKeyMouse();
		activeLanguage = config.getLanguage();
		customLanguage = config.isCustomLanguage();
		ImeManager.syncFromConfig(config);
		MemoryMode mode = config.getMemoryMode();
		if (mode == MemoryMode.KEEP_IN_RAM) {
			cachedConfig = config;
		} else {
			cachedConfig = null;
			UiFonts.clearCache();
		}
		UiResourceManager.onMenuClosed(minecraft, mode);
	}
}
