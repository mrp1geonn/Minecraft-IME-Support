package com.mrp1geonn.imesupport.util;

import com.mojang.blaze3d.platform.InputConstants;
import com.mrp1geonn.imesupport.IMESupportClient;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

/**
 * Registers IME Support's menu keybind directly inside vanilla Minecraft Controls -> Key Binds
 * with ZERO Fabric API dependency, kept bidirectionally synchronized with our mod config.
 */
public final class KeyBindsSync {
	public static final String KEY_OPEN_MENU_ID = "key.imesupport.open_menu";
	public static final String CATEGORY_LANG_KEY = "key.category.imesupport.main";

	private static KeyMapping.Category category;
	private static KeyMapping openMenuKey;
	private static boolean syncingFromMod;

	private KeyBindsSync() {
	}

	public static synchronized KeyMapping getOrCreateKeyMapping() {
		if (openMenuKey == null) {
			category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(IMESupportClient.MOD_ID, "main"));
			openMenuKey = new KeyMapping(KEY_OPEN_MENU_ID, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_DELETE, category);
		}
		return openMenuKey;
	}

	public static KeyMapping getKeyMapping() {
		return openMenuKey;
	}

	/**
	 * Pushes the bind from our mod's menu/config into Minecraft's Controls -> Key Binds.
	 */
	public static void applyFromMod(int code, boolean isMouse, boolean saveOptions) {
		KeyMapping km = openMenuKey;
		if (km == null) {
			return;
		}
		InputConstants.Key target = toInputKey(code, isMouse);
		syncingFromMod = true;
		try {
			km.setKey(target);
			KeyMapping.resetMapping();
			if (saveOptions) {
				Minecraft mc = Minecraft.getInstance();
				if (mc != null && mc.options != null) {
					mc.options.save();
				}
			}
		} finally {
			syncingFromMod = false;
		}
	}

	/**
	 * Called by KeyMappingMixin whenever the user changes our keybind inside vanilla Controls.
	 */
	public static void onVanillaKeyChanged(InputConstants.Key newKey) {
		if (syncingFromMod || newKey == null) {
			return;
		}
		if (newKey.equals(InputConstants.UNKNOWN)) {
			IMESupportClient.applyBindFromControls(-1, false);
			return;
		}
		InputConstants.Type type = newKey.getType();
		int val = newKey.getValue();
		if (type == InputConstants.Type.MOUSE) {
			if (KeyNames.isAllowedMouseButton(val)) {
				IMESupportClient.applyBindFromControls(val, true);
			} else {
				// Revert disallowed mouse buttons (Left/Right Click) so Controls UI stays in sync
				applyFromMod(IMESupportClient.getMenuKey(), IMESupportClient.isMenuKeyMouse(), true);
			}
		} else if (type == InputConstants.Type.KEYSYM) {
			if (KeyNames.isAllowedMenuKey(val)) {
				IMESupportClient.applyBindFromControls(val, false);
			} else {
				// Revert disallowed gameplay keys (WASD, E, Space, etc.) so Controls UI stays in sync
				applyFromMod(IMESupportClient.getMenuKey(), IMESupportClient.isMenuKeyMouse(), true);
			}
		}
	}

	/**
	 * Called right after Options.load() finishes on startup to synchronize options.txt and mod config.
	 */
	public static void syncAfterOptionsLoad() {
		KeyMapping km = openMenuKey;
		if (km == null) {
			return;
		}
		// If options.txt kept the default Delete key while mod config already has a custom bind, push mod config into Controls.
		// If the user explicitly changed it in options.txt, adopt options.txt.
		if (!km.isDefault()) {
			onVanillaKeyChanged(extractCurrentKey(km));
		} else {
			applyFromMod(IMESupportClient.getMenuKey(), IMESupportClient.isMenuKeyMouse(), false);
		}
	}

	private static InputConstants.Key extractCurrentKey(KeyMapping km) {
		try {
			return InputConstants.getKey(km.saveString());
		} catch (Throwable ignored) {
			return km.getDefaultKey();
		}
	}

	private static InputConstants.Key toInputKey(int code, boolean isMouse) {
		if (code < 0) {
			return InputConstants.UNKNOWN;
		}
		return isMouse
				? InputConstants.Type.MOUSE.getOrCreate(code)
				: InputConstants.Type.KEYSYM.getOrCreate(code);
	}
}
