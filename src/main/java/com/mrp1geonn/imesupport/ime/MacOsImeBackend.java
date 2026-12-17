package com.mrp1geonn.imesupport.ime;

import com.mrp1geonn.imesupport.IMESupportClient;
import org.lwjgl.system.APIUtil;
import org.lwjgl.system.JNI;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.SharedLibrary;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Native macOS IME backend using Carbon HIToolbox Text Input Sources (TIS) + CoreFoundation.
 *
 * - Auto-switches to an ASCII-capable input source during gameplay (so WASD never trigger CJK
 *   composition) and seamlessly restores the user's previous CJK input source inside text fields
 *   and on client exit (zero retained CFRef leaks).
 * - Supports Apple stock IMEs (Kotoeri, SCIM, TCIM, Korean) AND popular third-party macOS IMEs
 *   (Google Japanese Input, ATOK, AquaSKK, Squirrel/Rime, Sogou, Baidu, Gureum).
 * - Restores user's input source untouched when passthrough mode is active (mod toggle OFF).
 * - Reports live layout indicator badge (JP あ / JP ア / JP A / ZH 中 / KO 한 / RU / EN).
 */
public final class MacOsImeBackend implements ImeBackend {
	private static final int K_CF_STRING_ENCODING_UTF8 = 0x08000100;
	private static final long LAYOUT_POLL_NS = 150_000_000L;

	private SharedLibrary carbon;
	private SharedLibrary coreFoundation;
	private long pTisCopyCurrent;
	private long pTisCopyAscii;
	private long pTisSelectSource;
	private long pTisGetProperty;
	private long kTisPropertyInputSourceId;
	private long pCfStringGetCString;
	private long pCfRelease;

	private boolean attached;
	private boolean passthrough;
	private Boolean lastActive;
	private long savedUserSource; // retained TISInputSourceRef while gameplay switched to ASCII
	private volatile String cachedLayoutBadge = "";
	private long lastLayoutQueryNs;

	@Override
	public boolean attach(long glfwWindow) {
		if (this.attached) {
			return true;
		}
		try {
			this.carbon = APIUtil.apiCreateLibrary("/System/Library/Frameworks/Carbon.framework/Carbon");
			this.coreFoundation = APIUtil.apiCreateLibrary("/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation");

			this.pTisCopyCurrent = this.carbon.getFunctionAddress("TISCopyCurrentKeyboardInputSource");
			this.pTisCopyAscii = this.carbon.getFunctionAddress("TISCopyCurrentASCIICapableKeyboardInputSource");
			this.pTisSelectSource = this.carbon.getFunctionAddress("TISSelectInputSource");
			this.pTisGetProperty = this.carbon.getFunctionAddress("TISGetInputSourceProperty");
			long keySym = this.carbon.getFunctionAddress("kTISPropertyInputSourceID");
			this.kTisPropertyInputSourceId = keySym != 0L ? MemoryUtil.memGetAddress(keySym) : 0L;

			this.pCfStringGetCString = this.coreFoundation.getFunctionAddress("CFStringGetCString");
			this.pCfRelease = this.coreFoundation.getFunctionAddress("CFRelease");

			if (this.pTisCopyCurrent == 0L || this.pTisSelectSource == 0L || this.pCfRelease == 0L) {
				shutdown();
				return false;
			}

			this.attached = true;
			refreshLayoutBadge(true);
			IMESupportClient.LOGGER.info("macOS Carbon TIS IME backend attached");
			return true;
		} catch (Throwable t) {
			IMESupportClient.LOGGER.warn("Failed to attach macOS TIS IME backend", t);
			shutdown();
			return false;
		}
	}

	@Override
	public void setPassthrough(boolean passthrough) {
		if (!this.attached || this.passthrough == passthrough) {
			this.passthrough = passthrough;
			return;
		}
		this.passthrough = passthrough;
		if (passthrough) {
			restoreSavedUserSource();
			this.lastActive = null;
		} else {
			this.lastActive = null;
		}
	}

	@Override
	public void setImeActive(boolean active) {
		if (!this.attached || this.passthrough) {
			return;
		}
		if (this.lastActive != null && this.lastActive == active) {
			return;
		}
		this.lastActive = active;
		try {
			if (!active) {
				long current = JNI.callP(this.pTisCopyCurrent);
				if (current != 0L) {
					String id = readInputSourceId(current);
					if (isNonAsciiSource(id)) {
						releaseSavedUserSource();
						this.savedUserSource = current; // keep retained until restored or shutdown
						if (this.pTisCopyAscii != 0L) {
							long ascii = JNI.callP(this.pTisCopyAscii);
							if (ascii != 0L) {
								try {
									JNI.callPI(ascii, this.pTisSelectSource);
								} finally {
									JNI.callPV(ascii, this.pCfRelease);
								}
							}
						}
					} else {
						JNI.callPV(current, this.pCfRelease);
					}
				}
			} else {
				restoreSavedUserSource();
				refreshLayoutBadge(true);
			}
		} catch (Throwable ignored) {
		}
	}

	private void restoreSavedUserSource() {
		if (this.savedUserSource != 0L) {
			try {
				JNI.callPI(this.savedUserSource, this.pTisSelectSource);
			} catch (Throwable ignored) {
			} finally {
				releaseSavedUserSource();
			}
		}
	}

	private void releaseSavedUserSource() {
		if (this.savedUserSource != 0L) {
			try {
				JNI.callPV(this.savedUserSource, this.pCfRelease);
			} catch (Throwable ignored) {
			}
			this.savedUserSource = 0L;
		}
	}

	@Override
	public void updateCaretNormalized(double normX, double normY, double normLineHeight) {
		// macOS Cocoa NSTextInputClient handles native caret placement
	}

	@Override
	public String getPreeditText() {
		return "";
	}

	@Override
	public int getPreeditCursor() {
		return 0;
	}

	@Override
	public CandidateListState getCandidates() {
		return CandidateListState.EMPTY;
	}

	@Override
	public boolean selectCandidate(int indexInPage) {
		return false;
	}

	@Override
	public String getLayoutBadge() {
		if (!this.attached || this.passthrough) {
			return "";
		}
		refreshLayoutBadge(false);
		return this.cachedLayoutBadge;
	}

	private void refreshLayoutBadge(boolean force) {
		long now = System.nanoTime();
		if (!force && (now - this.lastLayoutQueryNs) < LAYOUT_POLL_NS) {
			return;
		}
		this.lastLayoutQueryNs = now;
		try {
			long current = JNI.callP(this.pTisCopyCurrent);
			if (current == 0L) {
				return;
			}
			try {
				this.cachedLayoutBadge = mapSourceIdToBadge(readInputSourceId(current));
			} finally {
				JNI.callPV(current, this.pCfRelease);
			}
		} catch (Throwable ignored) {
		}
	}

	private String readInputSourceId(long tisSource) {
		if (tisSource == 0L || this.pTisGetProperty == 0L || this.kTisPropertyInputSourceId == 0L || this.pCfStringGetCString == 0L) {
			return "";
		}
		long cfStr = JNI.callPPP(tisSource, this.kTisPropertyInputSourceId, this.pTisGetProperty);
		if (cfStr == 0L) {
			return "";
		}
		try (MemoryStack stack = MemoryStack.stackPush()) {
			ByteBuffer buf = stack.calloc(256);
			int ok = JNI.callPPPI(cfStr, MemoryUtil.memAddress(buf), 256L, K_CF_STRING_ENCODING_UTF8, this.pCfStringGetCString);
			if ((ok & 0xFF) == 0) {
				return "";
			}
			int len = 0;
			while (len < 255 && buf.get(len) != 0) {
				len++;
			}
			byte[] bytes = new byte[len];
			buf.get(bytes);
			return new String(bytes, StandardCharsets.UTF_8);
		}
	}

	private static boolean isNonAsciiSource(String id) {
		if (id == null || id.isEmpty()) {
			return false;
		}
		String low = id.toLowerCase(Locale.ROOT);
		// Japanese Romaji direct ASCII mode does not compose and should not be forcibly switched away
		if (low.endsWith(".roman") || low.endsWith(".ascii") || low.endsWith(".direct")) {
			return false;
		}
		return low.contains("inputmethod") || low.contains("japanese") || low.contains("kotoeri")
				|| low.contains("atok") || low.contains("aquaskk") || low.contains("mozc")
				|| low.contains("chinese") || low.contains("scim") || low.contains("tcim")
				|| low.contains("pinyin") || low.contains("rime") || low.contains("squirrel")
				|| low.contains("sogou") || low.contains("baidu")
				|| low.contains("korean") || low.contains("hangul") || low.contains("gureum");
	}

	private static String mapSourceIdToBadge(String id) {
		if (id == null || id.isEmpty()) {
			return "";
		}
		String low = id.toLowerCase(Locale.ROOT);
		if (low.contains("japanese") || low.contains("kotoeri") || low.contains("mozc")
				|| low.contains("atok") || low.contains("aquaskk")) {
			if (low.contains("katakana")) return "JP ア";
			if (low.endsWith(".roman") || low.endsWith(".ascii")) return "JP A";
			return "JP あ";
		}
		if (low.contains("scim") || low.contains("tcim") || low.contains("pinyin") || low.contains("wubi")
				|| low.contains("zhuyin") || low.contains("cangjie") || low.contains("chinese")
				|| low.contains("rime") || low.contains("squirrel") || low.contains("sogou") || low.contains("baidu")) {
			return "ZH 中";
		}
		if (low.contains("korean") || low.contains("hangul") || low.contains("gureum")) {
			return "KO 한";
		}
		if (low.contains("russian")) return "RU";
		if (low.contains("ukrainian")) return "UK";
		if (low.contains("german")) return "DE";
		if (low.contains("french")) return "FR";
		if (low.contains("spanish")) return "ES";
		if (low.contains("polish")) return "PL";
		if (low.contains("italian")) return "IT";
		if (low.contains("portuguese")) return "PT";
		if (low.contains("turkish")) return "TR";
		if (low.contains("vietnamese")) return "VI";
		if (low.contains("abc") || low.contains(".us") || low.contains("british") || low.contains("english")) {
			return "EN";
		}
		return "";
	}

	@Override
	public void shutdown() {
		restoreSavedUserSource();
		if (this.coreFoundation != null) {
			this.coreFoundation.free();
			this.coreFoundation = null;
		}
		if (this.carbon != null) {
			this.carbon.free();
			this.carbon = null;
		}
		this.attached = false;
		this.passthrough = false;
		this.lastActive = null;
		this.cachedLayoutBadge = "";
	}
}
