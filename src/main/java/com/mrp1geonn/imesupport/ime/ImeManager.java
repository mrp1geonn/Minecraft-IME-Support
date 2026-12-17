package com.mrp1geonn.imesupport.ime;

import com.mojang.blaze3d.platform.Window;
import com.mrp1geonn.imesupport.config.CandidateLayout;
import com.mrp1geonn.imesupport.config.MemoryMode;
import com.mrp1geonn.imesupport.config.ModConfig;
import com.mrp1geonn.imesupport.config.ThemeMode;
import com.mrp1geonn.imesupport.ui.IMESupportScreen;
import com.mrp1geonn.imesupport.ui.ImeOverlayRenderer;
import com.mrp1geonn.imesupport.ui.UiFonts;
import com.mrp1geonn.imesupport.ui.gpu.UiResourceManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.Locale;

/**
 * Coordinates cross-platform IME activation (Windows / macOS / Linux), passthrough when disabled,
 * DPI-safe caret positioning, live layout indicator badge, mouse candidate clicking, and
 * top-stratum themed vertical/horizontal candidate rendering (always above CommandSuggestions).
 */
public final class ImeManager {
	private static final ImeBackend NOOP = new ImeBackend() {
		@Override public boolean attach(long glfwWindow) { return false; }
		@Override public void setPassthrough(boolean passthrough) {}
		@Override public void setImeActive(boolean active) {}
		@Override public void updateCaretNormalized(double normX, double normY, double normLineHeight) {}
		@Override public String getPreeditText() { return ""; }
		@Override public int getPreeditCursor() { return 0; }
		@Override public CandidateListState getCandidates() { return CandidateListState.EMPTY; }
		@Override public boolean selectCandidate(int indexInPage) { return false; }
		@Override public String getLayoutBadge() { return ""; }
		@Override public void shutdown() {}
	};

	private static ImeBackend backend = NOOP;
	private static boolean initialized;

	private static boolean imeEnabled = true;
	private static CandidateLayout candidateLayout = CandidateLayout.VERTICAL;
	private static ThemeMode activeTheme = ThemeMode.DARK;
	private static MemoryMode memoryMode = MemoryMode.UNLOAD_TO_DISK;
	private static boolean textInputFocused;
	private static boolean suspendedForMenu;

	// Pending overlay state queued by active text widgets and drawn on top stratum by ScreenMixin
	private static boolean overlayPending;
	private static Font pendingFont;
	private static int pendingCaretX;
	private static int pendingCaretY;
	private static int pendingLineH;
	private static int pendingPreferredPopupY;
	private static int pendingFieldX;
	private static int pendingFieldY;
	private static int pendingFieldW;
	private static int pendingFieldH;

	private ImeManager() {
	}

	public static void syncFromConfig(ModConfig config) {
		imeEnabled = config.isImeEnabled();
		candidateLayout = config.getCandidateLayout();
		activeTheme = config.getTheme();
		memoryMode = config.getMemoryMode();
		applyActiveState();
	}

	public static void setSuspendedForMenu(boolean suspended) {
		if (suspendedForMenu == suspended) {
			return;
		}
		suspendedForMenu = suspended;
		applyActiveState();
	}

	public static void ensureAttached(Minecraft minecraft) {
		if (initialized || minecraft == null) {
			return;
		}
		Window window = minecraft.getWindow();
		if (window == null || window.handle() == 0L) {
			return;
		}
		initialized = true;
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		if (os.contains("win")) {
			Win32ImeBackend win32 = new Win32ImeBackend();
			if (win32.attach(window.handle())) {
				backend = win32;
			}
		} else if (os.contains("mac") || os.contains("darwin")) {
			MacOsImeBackend mac = new MacOsImeBackend();
			if (mac.attach(window.handle())) {
				backend = mac;
			}
		} else if (os.contains("nux") || os.contains("nix")) {
			LinuxImeBackend linux = new LinuxImeBackend();
			if (linux.attach(window.handle())) {
				backend = linux;
			}
		}
		applyActiveState();
	}

	public static void onTextFocusChanged(Minecraft minecraft, boolean focused) {
		ensureAttached(minecraft);
		if (textInputFocused == focused) {
			return;
		}
		textInputFocused = focused;
		if (!focused) {
			clearPendingOverlay();
			ImeOverlayRenderer.resetAnimations();
		}
		applyActiveState();
	}

	public static void onScreenChanged(Minecraft minecraft, boolean isTextScreen) {
		ensureAttached(minecraft);
		if (!isTextScreen) {
			textInputFocused = false;
			clearPendingOverlay();
			ImeOverlayRenderer.resetAnimations();
			applyActiveState();
			if (memoryMode == MemoryMode.UNLOAD_TO_DISK && minecraft != null && !(minecraft.screen instanceof IMESupportScreen)) {
				UiResourceManager.onMenuClosed(minecraft, memoryMode);
				UiFonts.clearCache();
			}
		}
	}

	public static void updateCaretGui(Minecraft minecraft, int guiX, int guiY, int guiLineHeight) {
		if (!imeEnabled || suspendedForMenu) {
			return;
		}
		ensureAttached(minecraft);
		Window window = minecraft.getWindow();
		if (window == null) {
			return;
		}
		double guiW = Math.max(1.0, window.getGuiScaledWidth());
		double guiH = Math.max(1.0, window.getGuiScaledHeight());
		double normX = Math.max(0.0, Math.min(1.0, guiX / guiW));
		double normY = Math.max(0.0, Math.min(1.0, guiY / guiH));
		double normLineH = Math.max(8.0, guiLineHeight) / guiH;

		backend.updateCaretNormalized(normX, normY, normLineH);
	}

	/**
	 * Records the active text widget's geometry so ScreenMixin renders the IME overlay
	 * on a higher GuiGraphics stratum after Screen.render() finishes (above CommandSuggestions!).
	 */
	public static void queueOverlay(
			Font font,
			int caretX,
			int caretY,
			int lineH,
			int preferredPopupY,
			int fieldX,
			int fieldY,
			int fieldW,
			int fieldH
	) {
		if (!imeEnabled || suspendedForMenu || font == null) {
			return;
		}
		overlayPending = true;
		pendingFont = font;
		pendingCaretX = caretX;
		pendingCaretY = caretY;
		pendingLineH = lineH;
		pendingPreferredPopupY = preferredPopupY;
		pendingFieldX = fieldX;
		pendingFieldY = fieldY;
		pendingFieldW = fieldW;
		pendingFieldH = fieldH;
	}

	public static void clearPendingOverlay() {
		overlayPending = false;
		pendingFont = null;
	}

	public static boolean hasPendingOverlay() {
		return overlayPending && imeEnabled && !suspendedForMenu && pendingFont != null;
	}

	public static void renderPendingOverlay(GuiGraphics g) {
		if (!hasPendingOverlay()) {
			return;
		}
		Font font = pendingFont;
		overlayPending = false;
		pendingFont = null;
		Minecraft mc = Minecraft.getInstance();
		// Only show the floating layout badge while inside a world/server (never in Main Menu / Mod Menu)
		String badge = (mc != null && mc.level != null) ? backend.getLayoutBadge() : "";
		ImeOverlayRenderer.render(
				g,
				font,
				mc,
				activeTheme,
				candidateLayout,
				backend.getPreeditText(),
				backend.getPreeditCursor(),
				backend.getCandidates(),
				badge,
				pendingCaretX,
				pendingCaretY,
				pendingLineH,
				pendingPreferredPopupY,
				pendingFieldX,
				pendingFieldY,
				pendingFieldW,
				pendingFieldH
		);
	}

	public static boolean handleCandidateClick(double guiMouseX, double guiMouseY) {
		if (!imeEnabled || suspendedForMenu || !textInputFocused) {
			return false;
		}
		int idx = ImeOverlayRenderer.hitTestCandidate(guiMouseX, guiMouseY);
		if (idx < 0) {
			return false;
		}
		return backend.selectCandidate(idx);
	}

	public static void shutdown() {
		backend.shutdown();
		backend = NOOP;
		initialized = false;
		textInputFocused = false;
		suspendedForMenu = false;
		clearPendingOverlay();
		ImeOverlayRenderer.resetAnimations();
	}

	private static void applyActiveState() {
		if (!imeEnabled) {
			backend.setPassthrough(true);
			return;
		}
		backend.setPassthrough(false);
		backend.setImeActive(!suspendedForMenu && textInputFocused);
	}
}
