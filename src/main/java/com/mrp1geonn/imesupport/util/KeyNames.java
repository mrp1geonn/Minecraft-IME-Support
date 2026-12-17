package com.mrp1geonn.imesupport.util;

import org.lwjgl.glfw.GLFW;

import java.util.Locale;

/**
 * Validates and formats GLFW keyboard keys (including Numpad) and extra mouse buttons
 * (Middle / Mouse 4 / Mouse 5+) for the rebindable menu hotkey.
 */
public final class KeyNames {
	// Mask that ignores Caps Lock (0x10) and Num Lock (0x20) so hotkeys work regardless of lock keys!
	public static final int ACTIVE_MODIFIER_MASK =
			GLFW.GLFW_MOD_SHIFT | GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT | GLFW.GLFW_MOD_SUPER;

	private KeyNames() {
	}

	public static boolean isAllowedMenuKey(int key) {
		if (key < 32 || key > 348) {
			return false;
		}
		return switch (key) {
			case GLFW.GLFW_KEY_ESCAPE,
					GLFW.GLFW_KEY_W,
					GLFW.GLFW_KEY_A,
					GLFW.GLFW_KEY_S,
					GLFW.GLFW_KEY_D,
					GLFW.GLFW_KEY_E,
					GLFW.GLFW_KEY_T,
					GLFW.GLFW_KEY_Q,
					GLFW.GLFW_KEY_SPACE,
					GLFW.GLFW_KEY_ENTER,
					GLFW.GLFW_KEY_TAB,
					GLFW.GLFW_KEY_BACKSPACE,
					GLFW.GLFW_KEY_LEFT_SHIFT,
					GLFW.GLFW_KEY_RIGHT_SHIFT,
					GLFW.GLFW_KEY_LEFT_CONTROL,
					GLFW.GLFW_KEY_RIGHT_CONTROL,
					GLFW.GLFW_KEY_LEFT_ALT,
					GLFW.GLFW_KEY_RIGHT_ALT,
					GLFW.GLFW_KEY_LEFT_SUPER,
					GLFW.GLFW_KEY_RIGHT_SUPER -> false;
			default -> true;
		};
	}

	/**
	 * Allows extra mouse buttons (Middle / Mouse 3, Mouse 4, Mouse 5, Mouse 6, Mouse 7, Mouse 8)
	 * while protecting Left (0) and Right (1) click.
	 */
	public static boolean isAllowedMouseButton(int button) {
		return button >= GLFW.GLFW_MOUSE_BUTTON_MIDDLE && button <= GLFW.GLFW_MOUSE_BUTTON_8;
	}

	public static String formatBind(int code, boolean isMouse) {
		if (code < 0) {
			return "—";
		}
		if (isMouse) {
			return switch (code) {
				case GLFW.GLFW_MOUSE_BUTTON_MIDDLE -> "Mouse 3";
				case GLFW.GLFW_MOUSE_BUTTON_4 -> "Mouse 4";
				case GLFW.GLFW_MOUSE_BUTTON_5 -> "Mouse 5";
				case GLFW.GLFW_MOUSE_BUTTON_6 -> "Mouse 6";
				case GLFW.GLFW_MOUSE_BUTTON_7 -> "Mouse 7";
				case GLFW.GLFW_MOUSE_BUTTON_8 -> "Mouse 8";
				default -> "Mouse " + (code + 1);
			};
		}
		return switch (code) {
			case GLFW.GLFW_KEY_DELETE -> "Delete";
			case GLFW.GLFW_KEY_INSERT -> "Insert";
			case GLFW.GLFW_KEY_HOME -> "Home";
			case GLFW.GLFW_KEY_END -> "End";
			case GLFW.GLFW_KEY_PAGE_UP -> "Page Up";
			case GLFW.GLFW_KEY_PAGE_DOWN -> "Page Down";
			case GLFW.GLFW_KEY_CAPS_LOCK -> "Caps Lock";
			case GLFW.GLFW_KEY_SCROLL_LOCK -> "Scroll Lock";
			case GLFW.GLFW_KEY_NUM_LOCK -> "Num Lock";
			case GLFW.GLFW_KEY_PRINT_SCREEN -> "PrtSc";
			case GLFW.GLFW_KEY_PAUSE -> "Pause";
			case GLFW.GLFW_KEY_MENU -> "Menu";
			case GLFW.GLFW_KEY_UP -> "Up";
			case GLFW.GLFW_KEY_DOWN -> "Down";
			case GLFW.GLFW_KEY_LEFT -> "Left";
			case GLFW.GLFW_KEY_RIGHT -> "Right";
			case GLFW.GLFW_KEY_GRAVE_ACCENT -> "`";
			case GLFW.GLFW_KEY_KP_ENTER -> "Num Enter";
			case GLFW.GLFW_KEY_KP_DECIMAL -> "Num .";
			case GLFW.GLFW_KEY_KP_DIVIDE -> "Num /";
			case GLFW.GLFW_KEY_KP_MULTIPLY -> "Num *";
			case GLFW.GLFW_KEY_KP_SUBTRACT -> "Num -";
			case GLFW.GLFW_KEY_KP_ADD -> "Num +";
			case GLFW.GLFW_KEY_KP_EQUAL -> "Num =";
			default -> {
				if (code >= GLFW.GLFW_KEY_F1 && code <= GLFW.GLFW_KEY_F25) {
					yield "F" + (code - GLFW.GLFW_KEY_F1 + 1);
				}
				if (code >= GLFW.GLFW_KEY_KP_0 && code <= GLFW.GLFW_KEY_KP_9) {
					yield "Num " + (code - GLFW.GLFW_KEY_KP_0);
				}
				String name = GLFW.glfwGetKeyName(code, 0);
				if (name != null && !name.isEmpty()) {
					yield name.toUpperCase(Locale.ROOT);
				}
				yield "Key " + code;
			}
		};
	}
}
