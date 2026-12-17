package com.mrp1geonn.imesupport.config;

import com.mrp1geonn.imesupport.IMESupportClient;
import com.mrp1geonn.imesupport.util.KeyNames;
import net.fabricmc.loader.api.FabricLoader;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Lightweight key-value configuration persisted in config/imesupport.properties.
 */
public final class ModConfig {
	public static final int DEFAULT_WINDOW_WIDTH = 520;
	public static final int DEFAULT_WINDOW_HEIGHT = 310;
	public static final int MIN_WINDOW_WIDTH = 340;
	public static final int MIN_WINDOW_HEIGHT = 210;
	public static final int POS_UNSET = Integer.MIN_VALUE;

	private UiLanguage language = UiLanguage.EN;
	private boolean customLanguage = false;
	private ThemeMode theme = ThemeMode.DARK;
	private MemoryMode memoryMode = MemoryMode.UNLOAD_TO_DISK;
	private boolean backdropBlur = false;
	private int blurStrength = 50; // 0..100% (1% precision)
	private int backdropOpacity = 42; // 0..100% (1% precision)
	private boolean imeEnabled = true;
	private CandidateLayout candidateLayout = CandidateLayout.VERTICAL;
	private int menuKey = GLFW.GLFW_KEY_DELETE;
	private boolean menuKeyMouse = false;
	private int windowWidth = DEFAULT_WINDOW_WIDTH;
	private int windowHeight = DEFAULT_WINDOW_HEIGHT;
	private int windowX = POS_UNSET;
	private int windowY = POS_UNSET;

	private static Path configPath() {
		return FabricLoader.getInstance().getConfigDir().resolve("imesupport.properties");
	}

	public void loadFromDisk() {
		Path path = configPath();
		if (!Files.exists(path)) {
			this.customLanguage = false;
			this.language = IMESupportClient.detectMinecraftLanguage();
			return;
		}
		Properties props = new Properties();
		try (InputStream in = Files.newInputStream(path)) {
			props.load(in);
			UiLanguage explicitLang = UiLanguage.parseExplicit(props.getProperty("language"));
			if (explicitLang != null) {
				this.language = explicitLang;
				this.customLanguage = true;
			} else {
				this.customLanguage = false;
				this.language = IMESupportClient.detectMinecraftLanguage();
			}
			this.theme = ThemeMode.parse(props.getProperty("theme"));
			this.memoryMode = MemoryMode.parse(props.getProperty("memoryMode"));
			this.backdropBlur = parseBool(props.getProperty("backdropBlur"), false);
			this.blurStrength = parseInt(props.getProperty("blurStrength"), 50, 0, 100);
			this.backdropOpacity = parseInt(props.getProperty("backdropOpacity"), 42, 0, 100);
			this.imeEnabled = parseBool(props.getProperty("imeEnabled"), true);
			this.candidateLayout = CandidateLayout.parse(props.getProperty("candidateLayout"));
			this.menuKeyMouse = parseBool(props.getProperty("menuKeyMouse"), false);
			if (this.menuKeyMouse) {
				int btn = parseInt(props.getProperty("menuKey"), GLFW.GLFW_MOUSE_BUTTON_4, 2, 7);
				if (KeyNames.isAllowedMouseButton(btn)) {
					this.menuKey = btn;
				} else {
					this.menuKeyMouse = false;
					this.menuKey = GLFW.GLFW_KEY_DELETE;
				}
			} else {
				String rawKey = props.getProperty("menuKey");
				if (rawKey != null && "-1".equals(rawKey.trim())) {
					this.menuKey = -1;
				} else {
					int parsedKey = parseInt(rawKey, GLFW.GLFW_KEY_DELETE, 32, 348);
					this.menuKey = KeyNames.isAllowedMenuKey(parsedKey) ? parsedKey : GLFW.GLFW_KEY_DELETE;
				}
			}
			this.windowWidth = parseInt(props.getProperty("windowWidth"), DEFAULT_WINDOW_WIDTH, MIN_WINDOW_WIDTH, 1600);
			this.windowHeight = parseInt(props.getProperty("windowHeight"), DEFAULT_WINDOW_HEIGHT, MIN_WINDOW_HEIGHT, 1000);
			this.windowX = parseOptionalPos(props.getProperty("windowX"));
			this.windowY = parseOptionalPos(props.getProperty("windowY"));
		} catch (IOException e) {
			IMESupportClient.LOGGER.warn("Failed to load IME Support config, using defaults", e);
			this.customLanguage = false;
			this.language = IMESupportClient.detectMinecraftLanguage();
		}
	}

	public void saveToDisk() {
		Path path = configPath();
		Properties props = new Properties();
		props.setProperty("language", this.customLanguage ? this.language.name() : "AUTO");
		props.setProperty("theme", this.theme.name());
		props.setProperty("memoryMode", this.memoryMode.name());
		props.setProperty("backdropBlur", Boolean.toString(this.backdropBlur));
		props.setProperty("blurStrength", Integer.toString(this.blurStrength));
		props.setProperty("backdropOpacity", Integer.toString(this.backdropOpacity));
		props.setProperty("imeEnabled", Boolean.toString(this.imeEnabled));
		props.setProperty("candidateLayout", this.candidateLayout.name());
		props.setProperty("menuKey", Integer.toString(this.menuKey));
		props.setProperty("menuKeyMouse", Boolean.toString(this.menuKeyMouse));
		props.setProperty("windowWidth", Integer.toString(this.windowWidth));
		props.setProperty("windowHeight", Integer.toString(this.windowHeight));
		if (hasCustomWindowPos()) {
			props.setProperty("windowX", Integer.toString(this.windowX));
			props.setProperty("windowY", Integer.toString(this.windowY));
		}

		try {
			Files.createDirectories(path.getParent());
			try (OutputStream out = Files.newOutputStream(path)) {
				props.store(out, "IME Support Configuration (mrp1geonn)");
			}
		} catch (IOException e) {
			IMESupportClient.LOGGER.warn("Failed to save IME Support config", e);
		}
	}

	public UiLanguage getLanguage() { return this.language; }
	public boolean isCustomLanguage() { return this.customLanguage; }

	public void setLanguage(UiLanguage language) {
		if (language != null) {
			this.language = language;
			this.customLanguage = true;
		}
	}

	public void applyAutoLanguage(UiLanguage detected) {
		if (!this.customLanguage && detected != null) {
			this.language = detected;
		}
	}

	public ThemeMode getTheme() { return this.theme; }
	public void setTheme(ThemeMode theme) { this.theme = theme; }

	public MemoryMode getMemoryMode() { return this.memoryMode; }
	public void setMemoryMode(MemoryMode memoryMode) { this.memoryMode = memoryMode; }

	public boolean isBackdropBlur() { return this.backdropBlur; }
	public void setBackdropBlur(boolean backdropBlur) { this.backdropBlur = backdropBlur; }

	public int getBlurStrength() { return this.blurStrength; }
	public void setBlurStrength(int strength) { this.blurStrength = Math.max(0, Math.min(100, strength)); }

	public int getBackdropOpacity() { return this.backdropOpacity; }
	public void setBackdropOpacity(int opacity) { this.backdropOpacity = Math.max(0, Math.min(100, opacity)); }

	public boolean isImeEnabled() { return this.imeEnabled; }
	public void setImeEnabled(boolean imeEnabled) { this.imeEnabled = imeEnabled; }

	public CandidateLayout getCandidateLayout() { return this.candidateLayout; }
	public void setCandidateLayout(CandidateLayout candidateLayout) { this.candidateLayout = candidateLayout; }

	public int getMenuKey() { return this.menuKey; }
	public boolean isMenuKeyMouse() { return this.menuKeyMouse; }
	public void setMenuBind(int code, boolean isMouse) {
		this.menuKey = code;
		this.menuKeyMouse = isMouse;
	}

	public int getWindowWidth() { return this.windowWidth; }
	public void setWindowWidth(int windowWidth) { this.windowWidth = Math.max(MIN_WINDOW_WIDTH, windowWidth); }

	public int getWindowHeight() { return this.windowHeight; }
	public void setWindowHeight(int windowHeight) { this.windowHeight = Math.max(MIN_WINDOW_HEIGHT, windowHeight); }

	public boolean hasCustomWindowPos() {
		return this.windowX != POS_UNSET && this.windowY != POS_UNSET;
	}

	public int getWindowX() { return this.windowX; }
	public int getWindowY() { return this.windowY; }

	public void setWindowPos(int x, int y) {
		this.windowX = x;
		this.windowY = y;
	}

	public void resetWindowGeometry() {
		this.windowWidth = DEFAULT_WINDOW_WIDTH;
		this.windowHeight = DEFAULT_WINDOW_HEIGHT;
		this.windowX = POS_UNSET;
		this.windowY = POS_UNSET;
	}

	private static boolean parseBool(String value, boolean fallback) {
		return value == null ? fallback : Boolean.parseBoolean(value.trim());
	}

	private static int parseInt(String value, int fallback, int min, int max) {
		if (value == null) return fallback;
		try {
			return Math.max(min, Math.min(max, Integer.parseInt(value.trim())));
		} catch (NumberFormatException ignored) {
			return fallback;
		}
	}

	private static int parseOptionalPos(String value) {
		if (value == null || value.isBlank()) {
			return POS_UNSET;
		}
		try {
			int v = Integer.parseInt(value.trim());
			return Math.max(0, Math.min(4000, v));
		} catch (NumberFormatException ignored) {
			return POS_UNSET;
		}
	}
}
