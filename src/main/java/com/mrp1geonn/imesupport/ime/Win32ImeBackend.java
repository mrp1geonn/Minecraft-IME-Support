package com.mrp1geonn.imesupport.ime;

import com.mrp1geonn.imesupport.IMESupportClient;
import org.lwjgl.glfw.GLFWNativeWin32;
import org.lwjgl.system.JNI;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.windows.User32;
import org.lwjgl.system.windows.WindowProc;
import org.lwjgl.system.windows.WindowsLibrary;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

/**
 * Native Windows 7 / 10 / 11 Hybrid TSF + IMM32 IME engine.
 *
 * - Suppresses Windows' default white composition ("か") and candidate windows when active,
 *   while cleanly forwarding GCS_RESULTSTR so committed text enters Minecraft via WM_CHAR.
 * - Restores 100% vanilla OS IME (IACE_DEFAULT + passthrough) when the mod toggle is OFF,
 *   so Alt+` and system language switching work undisturbed.
 * - Supports mouse-click candidate selection (TSF Behavior -> IMM32 NI_SELECTCANDIDATESTR -> VK_1..9 fallback).
 * - Queries live keyboard/IME layout badge (あ / ア / 中 / 한 / RU / EN) with zero idle overhead.
 */
public final class Win32ImeBackend implements ImeBackend {
	private static final int WM_INPUTLANGCHANGE = 0x0051;
	private static final int WM_KEYDOWN = 0x0100;
	private static final int WM_KEYUP = 0x0101;
	private static final int WM_IME_STARTCOMPOSITION = 0x010D;
	private static final int WM_IME_ENDCOMPOSITION = 0x010E;
	private static final int WM_IME_COMPOSITION = 0x010F;
	private static final int WM_IME_SETCONTEXT = 0x0281;
	private static final int WM_IME_NOTIFY = 0x0282;

	private static final long ISC_SHOWUICOMPOSITIONWINDOW = 0x80000000L;
	private static final long ISC_SHOWUIALLCANDIDATEWINDOW = 0x0000000FL;
	private static final long ISC_SHOWUIALL = ISC_SHOWUICOMPOSITIONWINDOW | ISC_SHOWUIALLCANDIDATEWINDOW;
	private static final int IMN_CLOSESTATUSWINDOW = 0x0001;
	private static final int IMN_OPENSTATUSWINDOW = 0x0002;
	private static final int IMN_CHANGECANDIDATE = 0x0003;
	private static final int IMN_CLOSECANDIDATE = 0x0004;
	private static final int IMN_OPENCANDIDATE = 0x0005;
	private static final int IMN_SETCONVERSIONMODE = 0x0006;
	private static final int IMN_SETOPENSTATUS = 0x0008;
	private static final int IMN_GUIDELINE = 0x000D;

	private static final int IACE_DEFAULT = 0x0010;
	private static final int CFS_POINT = 0x0002;
	private static final int CFS_EXCLUDE = 0x0080;
	private static final int GCS_COMPSTR = 0x0008;
	private static final int GCS_CURSORPOS = 0x0080;
	private static final int GCS_RESULTSTR = 0x0800;
	private static final int NI_SELECTCANDIDATESTR = 0x0012;
	private static final int NI_COMPOSITIONSTR = 0x0015;
	private static final int CPS_CANCEL = 0x0004;
	private static final int IME_CMODE_NATIVE = 0x0001;
	private static final int IME_CMODE_KATAKANA = 0x0002;
	private static final int MAX_VISIBLE_ITEMS = 9;
	private static final long LAYOUT_POLL_NS = 120_000_000L;

	private WindowsLibrary imm32;
	private long pGetClientRect;
	private long pGetKeyboardLayout;
	private long pPostMessageW;
	private long pImmGetContext;
	private long pImmReleaseContext;
	private long pImmAssociateContextEx;
	private long pImmNotifyIME;
	private long pImmSetCompositionWindow;
	private long pImmSetCandidateWindow;
	private long pImmGetCompositionStringW;
	private long pImmGetCandidateListW;
	private long pImmGetOpenStatus;
	private long pImmGetConversionStatus;

	private Win32TsfSink tsfSink;
	private long hwnd;
	private long origWndProc;
	private WindowProc wndProcCallback;

	private boolean attached;
	private boolean passthrough;
	private Boolean lastImeActive;
	private int caretX = 16;
	private int caretY = 16;
	private int caretLineH = 18;
	private volatile String preeditText = "";
	private volatile int preeditCursor = 0;
	private volatile CandidateListState immCandidates = CandidateListState.EMPTY;
	private volatile String cachedLayoutBadge = "";
	private long lastLayoutQueryNs;

	@Override
	public boolean attach(long glfwWindow) {
		if (this.attached || glfwWindow == 0L) {
			return this.attached;
		}
		try {
			this.hwnd = GLFWNativeWin32.glfwGetWin32Window(glfwWindow);
			if (this.hwnd == 0L) {
				return false;
			}

			this.pGetClientRect = User32.getLibrary().getFunctionAddress("GetClientRect");
			this.pGetKeyboardLayout = User32.getLibrary().getFunctionAddress("GetKeyboardLayout");
			this.pPostMessageW = User32.getLibrary().getFunctionAddress("PostMessageW");

			this.imm32 = new WindowsLibrary("imm32.dll");
			this.pImmGetContext = this.imm32.getFunctionAddress("ImmGetContext");
			this.pImmReleaseContext = this.imm32.getFunctionAddress("ImmReleaseContext");
			this.pImmAssociateContextEx = this.imm32.getFunctionAddress("ImmAssociateContextEx");
			this.pImmNotifyIME = this.imm32.getFunctionAddress("ImmNotifyIME");
			this.pImmSetCompositionWindow = this.imm32.getFunctionAddress("ImmSetCompositionWindow");
			this.pImmSetCandidateWindow = this.imm32.getFunctionAddress("ImmSetCandidateWindow");
			this.pImmGetCompositionStringW = this.imm32.getFunctionAddress("ImmGetCompositionStringW");
			this.pImmGetCandidateListW = this.imm32.getFunctionAddress("ImmGetCandidateListW");
			this.pImmGetOpenStatus = this.imm32.getFunctionAddress("ImmGetOpenStatus");
			this.pImmGetConversionStatus = this.imm32.getFunctionAddress("ImmGetConversionStatus");

			if (this.pImmGetContext == 0L || this.pImmReleaseContext == 0L || this.pImmSetCandidateWindow == 0L) {
				shutdown();
				return false;
			}

			this.wndProcCallback = WindowProc.create(this::handleWindowMessage);
			this.origWndProc = User32.SetWindowLongPtr(this.hwnd, User32.GWL_WNDPROC, this.wndProcCallback.address());
			if (this.origWndProc == 0L) {
				shutdown();
				return false;
			}

			Win32TsfSink sink = new Win32TsfSink();
			if (sink.attach()) {
				this.tsfSink = sink;
			}

			this.attached = true;
			refreshLayoutBadge(true);
			IMESupportClient.LOGGER.info("Win32 IMM32/TSF IME backend attached");
			return true;
		} catch (Throwable t) {
			IMESupportClient.LOGGER.warn("Failed to attach Win32 IME backend", t);
			shutdown();
			return false;
		}
	}

	private long handleWindowMessage(long hWnd, int msg, long wParam, long lParam) {
		if (this.passthrough) {
			return User32.nCallWindowProc(this.origWndProc, hWnd, msg, wParam, lParam);
		}
		long forwardLParam = lParam;
		try {
			switch (msg) {
				case WM_INPUTLANGCHANGE -> refreshLayoutBadge(true);
				case WM_IME_SETCONTEXT -> forwardLParam = lParam & ~ISC_SHOWUIALL;
				case WM_IME_STARTCOMPOSITION -> {
					applyCaretToImm(hWnd);
					// Swallow so DefWindowProcW does NOT create the default white Win32 "か" box
					return 0L;
				}
				case WM_IME_COMPOSITION -> {
					int flags = (int) lParam;
					updatePreeditFromImm(hWnd, flags);
					applyCaretToImm(hWnd);
					// Forward ONLY GCS_RESULTSTR so committed text arrives via WM_CHAR without spawning Win32 comp UI
					if ((flags & GCS_RESULTSTR) != 0) {
						return User32.nCallWindowProc(this.origWndProc, hWnd, msg, wParam, flags & GCS_RESULTSTR);
					}
					return 0L;
				}
				case WM_IME_ENDCOMPOSITION -> {
					this.preeditText = "";
					this.preeditCursor = 0;
					this.immCandidates = CandidateListState.EMPTY;
					if (this.tsfSink != null) {
						this.tsfSink.clearCandidates();
					}
					return 0L;
				}
				case WM_IME_NOTIFY -> {
					int cmd = (int) wParam;
					if (cmd == IMN_OPENCANDIDATE || cmd == IMN_CHANGECANDIDATE) {
						applyCaretToImm(hWnd);
						updateImmCandidates(hWnd);
						return 0L;
					} else if (cmd == IMN_CLOSECANDIDATE) {
						this.immCandidates = CandidateListState.EMPTY;
						return 0L;
					} else if (cmd == IMN_OPENSTATUSWINDOW || cmd == IMN_CLOSESTATUSWINDOW || cmd == IMN_GUIDELINE) {
						// Prevent DefWindowProcW from spawning/showing a native status window over fullscreen
						return 0L;
					} else if (cmd == IMN_SETCONVERSIONMODE || cmd == IMN_SETOPENSTATUS) {
						refreshLayoutBadge(true);
					}
				}
				default -> {
				}
			}
		} catch (Throwable ignored) {
		}
		return User32.nCallWindowProc(this.origWndProc, hWnd, msg, wParam, forwardLParam);
	}

	@Override
	public void setPassthrough(boolean passthrough) {
		if (!this.attached) {
			this.passthrough = passthrough;
			return;
		}
		if (this.passthrough == passthrough) {
			return;
		}
		this.passthrough = passthrough;
		if (this.tsfSink != null) {
			this.tsfSink.setSuppressOsUi(!passthrough);
		}
		if (passthrough) {
			this.preeditText = "";
			this.preeditCursor = 0;
			this.immCandidates = CandidateListState.EMPTY;
			this.lastImeActive = null;
			// Restore vanilla Windows IME context so Alt+` and system language hotkeys work normally
			if (this.pImmAssociateContextEx != 0L) {
				JNI.callPPI(this.hwnd, 0L, IACE_DEFAULT, this.pImmAssociateContextEx);
			}
		} else {
			this.lastImeActive = null;
		}
	}

	@Override
	public void setImeActive(boolean active) {
		if (!this.attached || this.passthrough || this.pImmAssociateContextEx == 0L) {
			return;
		}
		if (this.lastImeActive != null && this.lastImeActive == active) {
			return;
		}
		this.lastImeActive = active;
		if (!active) {
			cancelComposition(this.hwnd);
			this.preeditText = "";
			this.preeditCursor = 0;
			this.immCandidates = CandidateListState.EMPTY;
			if (this.tsfSink != null) {
				this.tsfSink.clearCandidates();
			}
		}
		JNI.callPPI(this.hwnd, 0L, active ? IACE_DEFAULT : 0, this.pImmAssociateContextEx);
		if (active) {
			applyCaretToImm(this.hwnd);
			refreshLayoutBadge(true);
		}
	}

	@Override
	public void updateCaretNormalized(double normX, double normY, double normLineHeight) {
		if (!this.attached || this.passthrough || this.pGetClientRect == 0L) {
			return;
		}
		int clientW;
		int clientH;
		try (MemoryStack stack = MemoryStack.stackPush()) {
			ByteBuffer rect = stack.calloc(16);
			if (JNI.callPPI(this.hwnd, MemoryUtil.memAddress(rect), this.pGetClientRect) == 0) {
				return;
			}
			clientW = Math.max(1, rect.getInt(8) - rect.getInt(0));
			clientH = Math.max(1, rect.getInt(12) - rect.getInt(4));
		}

		int pxLineH = Math.max(8, (int) Math.round(normLineHeight * clientH));
		int pxX = Math.max(0, Math.min(clientW - 8, (int) Math.round(normX * clientW)));
		int pxY = Math.max(0, Math.min(clientH - pxLineH - 2, (int) Math.round(normY * clientH)));

		if (pxX == this.caretX && pxY == this.caretY && pxLineH == this.caretLineH) {
			return;
		}
		this.caretX = pxX;
		this.caretY = pxY;
		this.caretLineH = pxLineH;
		applyCaretToImm(this.hwnd);
	}

	@Override
	public boolean selectCandidate(int indexInPage) {
		if (!this.attached || this.passthrough || indexInPage < 0 || indexInPage >= MAX_VISIBLE_ITEMS) {
			return false;
		}
		// 1. Modern Win10/11 MS-IME via TSF ITfCandidateListUIElementBehavior
		if (this.tsfSink != null && this.tsfSink.selectCandidate(indexInPage)) {
			return true;
		}
		// 2. Legacy IMM32 IMEs via ImmNotifyIME(NI_SELECTCANDIDATESTR)
		CandidateListState cands = getCandidates();
		if (!cands.isEmpty() && indexInPage < cands.pageItems.length && this.pImmNotifyIME != 0L) {
			long himc = JNI.callPP(this.hwnd, this.pImmGetContext);
			if (himc != 0L) {
				try {
					int ok = JNI.callPI(himc, NI_SELECTCANDIDATESTR, 0, cands.pageStart + indexInPage, this.pImmNotifyIME);
					if (ok != 0) {
						return true;
					}
				} finally {
					JNI.callPPI(this.hwnd, himc, this.pImmReleaseContext);
				}
			}
		}
		// 3. Universal fallback: post digit key '1'..'9' directly to the window's IME queue
		if (this.pPostMessageW != 0L && !cands.isEmpty() && indexInPage < cands.pageItems.length) {
			long vk = 0x31L + indexInPage; // VK_1 .. VK_9
			JNI.callPPPI(this.hwnd, WM_KEYDOWN, vk, 0L, this.pPostMessageW);
			JNI.callPPPI(this.hwnd, WM_KEYUP, vk, 0xC0000001L, this.pPostMessageW);
			return true;
		}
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
		if (this.pGetKeyboardLayout == 0L || this.hwnd == 0L) {
			return;
		}
		long now = System.nanoTime();
		if (!force && (now - this.lastLayoutQueryNs) < LAYOUT_POLL_NS) {
			return;
		}
		this.lastLayoutQueryNs = now;

		long hkl = JNI.callP(0, this.pGetKeyboardLayout);
		int langId = (int) (hkl & 0xFFFFL);
		int primary = langId & 0x03FF;

		boolean imeOpen = false;
		int convMode = 0;
		if ((primary == 0x11 || primary == 0x04 || primary == 0x12) && this.pImmGetContext != 0L) {
			long himc = JNI.callPP(this.hwnd, this.pImmGetContext);
			if (himc != 0L) {
				try {
					if (this.pImmGetOpenStatus != 0L) {
						imeOpen = JNI.callPI(himc, this.pImmGetOpenStatus) != 0;
					}
					if (imeOpen && this.pImmGetConversionStatus != 0L) {
						try (MemoryStack stack = MemoryStack.stackPush()) {
							IntBuffer conv = stack.mallocInt(1);
							IntBuffer sent = stack.mallocInt(1);
							if (JNI.callPPPI(himc, MemoryUtil.memAddress(conv), MemoryUtil.memAddress(sent), this.pImmGetConversionStatus) != 0) {
								convMode = conv.get(0);
							}
						}
					}
				} finally {
					JNI.callPPI(this.hwnd, himc, this.pImmReleaseContext);
				}
			}
		}

		this.cachedLayoutBadge = switch (primary) {
			case 0x11 -> { // Japanese: always clearly prefixed with JP so Direct/Latin is never a mysterious "A"
				if (!imeOpen || (convMode & IME_CMODE_NATIVE) == 0) {
					yield "JP A";
				}
				yield (convMode & IME_CMODE_KATAKANA) != 0 ? "JP ア" : "JP あ";
			}
			case 0x04 -> (imeOpen && (convMode & IME_CMODE_NATIVE) != 0) ? "ZH 中" : "ZH EN"; // Chinese
			case 0x12 -> (imeOpen && (convMode & IME_CMODE_NATIVE) != 0) ? "KO 한" : "KO EN"; // Korean
			case 0x19 -> "RU";
			case 0x09 -> "EN";
			case 0x22 -> "UK";
			case 0x07 -> "DE";
			case 0x0C -> "FR";
			case 0x0A -> "ES";
			case 0x15 -> "PL";
			case 0x10 -> "IT";
			case 0x16 -> "PT";
			case 0x1F -> "TR";
			case 0x2A -> "VI";
			default -> "";
		};
	}

	private void cancelComposition(long hWnd) {
		if (hWnd == 0L || this.pImmGetContext == 0L || this.pImmNotifyIME == 0L) {
			return;
		}
		long himc = JNI.callPP(hWnd, this.pImmGetContext);
		if (himc == 0L) {
			return;
		}
		try {
			JNI.callPI(himc, NI_COMPOSITIONSTR, CPS_CANCEL, 0, this.pImmNotifyIME);
		} finally {
			JNI.callPPI(hWnd, himc, this.pImmReleaseContext);
		}
	}

	private void applyCaretToImm(long hWnd) {
		if (hWnd == 0L || this.pImmGetContext == 0L) {
			return;
		}
		long himc = JNI.callPP(hWnd, this.pImmGetContext);
		if (himc == 0L) {
			return;
		}
		try (MemoryStack stack = MemoryStack.stackPush()) {
			if (this.pImmSetCompositionWindow != 0L) {
				ByteBuffer comp = stack.calloc(28);
				comp.putInt(0, CFS_POINT);
				comp.putInt(4, this.caretX);
				comp.putInt(8, this.caretY);
				JNI.callPPI(himc, MemoryUtil.memAddress(comp), this.pImmSetCompositionWindow);
			}
			if (this.pImmSetCandidateWindow != 0L) {
				ByteBuffer cand = stack.calloc(32);
				cand.putInt(0, 0);
				cand.putInt(4, CFS_EXCLUDE);
				cand.putInt(8, this.caretX);
				cand.putInt(12, this.caretY + this.caretLineH);
				cand.putInt(16, this.caretX);
				cand.putInt(20, this.caretY);
				cand.putInt(24, this.caretX + 2);
				cand.putInt(28, this.caretY + this.caretLineH);
				JNI.callPPI(himc, MemoryUtil.memAddress(cand), this.pImmSetCandidateWindow);
			}
		} finally {
			JNI.callPPI(hWnd, himc, this.pImmReleaseContext);
		}
	}

	private void updatePreeditFromImm(long hWnd, int lParam) {
		if (this.pImmGetCompositionStringW == 0L) {
			return;
		}
		if (lParam == 0 || ((lParam & GCS_RESULTSTR) != 0 && (lParam & GCS_COMPSTR) == 0)) {
			this.preeditText = "";
			this.preeditCursor = 0;
			return;
		}
		if ((lParam & GCS_COMPSTR) == 0) {
			return;
		}

		long himc = JNI.callPP(hWnd, this.pImmGetContext);
		if (himc == 0L) {
			return;
		}
		try {
			int byteLen = JNI.callPPI(himc, GCS_COMPSTR, 0L, 0, this.pImmGetCompositionStringW);
			if (byteLen <= 0) {
				this.preeditText = "";
				this.preeditCursor = 0;
				return;
			}
			int safeLen = Math.min(byteLen, 512) & ~1;
			if (safeLen <= 0) {
				this.preeditText = "";
				this.preeditCursor = 0;
				return;
			}
			try (MemoryStack stack = MemoryStack.stackPush()) {
				ByteBuffer buf = stack.malloc(safeLen);
				int read = JNI.callPPI(himc, GCS_COMPSTR, MemoryUtil.memAddress(buf), safeLen, this.pImmGetCompositionStringW);
				if (read > 0) {
					int charCount = read / 2;
					char[] chars = new char[charCount];
					for (int i = 0; i < charCount; i++) {
						chars[i] = buf.getChar(i * 2);
					}
					this.preeditText = new String(chars);
				} else {
					this.preeditText = "";
				}
			}
			int cursor = JNI.callPPI(himc, GCS_CURSORPOS, 0L, 0, this.pImmGetCompositionStringW);
			this.preeditCursor = Math.max(0, Math.min(cursor, this.preeditText.length()));
		} finally {
			JNI.callPPI(hWnd, himc, this.pImmReleaseContext);
		}
	}

	private void updateImmCandidates(long hWnd) {
		if (this.pImmGetCandidateListW == 0L) {
			return;
		}
		long himc = JNI.callPP(hWnd, this.pImmGetContext);
		if (himc == 0L) {
			return;
		}
		try {
			int size = JNI.callPPI(himc, 0, 0L, 0, this.pImmGetCandidateListW);
			if (size <= 24 || size > 65536) {
				this.immCandidates = CandidateListState.EMPTY;
				return;
			}
			ByteBuffer buf = MemoryUtil.memAlloc(size);
			try {
				int read = JNI.callPPI(himc, 0, MemoryUtil.memAddress(buf), size, this.pImmGetCandidateListW);
				if (read < 24) {
					this.immCandidates = CandidateListState.EMPTY;
					return;
				}
				int count = buf.getInt(8);
				int selection = buf.getInt(12);
				int pageStart = buf.getInt(16);
				int pageSize = buf.getInt(20);
				if (count <= 0) {
					this.immCandidates = CandidateListState.EMPTY;
					return;
				}
				if (pageSize <= 0 || pageSize > MAX_VISIBLE_ITEMS) {
					pageSize = MAX_VISIBLE_ITEMS;
				}
				selection = Math.max(0, Math.min(selection, count - 1));
				pageStart = Math.max(0, Math.min(pageStart, count - 1));
				int pageEnd = Math.min(count, pageStart + pageSize);
				int itemCount = pageEnd - pageStart;
				String[] items = new String[itemCount];
				for (int i = 0; i < itemCount; i++) {
					int offsetPos = 24 + (pageStart + i) * 4;
					if (offsetPos + 4 > read) {
						items[i] = "";
						continue;
					}
					int strOffset = buf.getInt(offsetPos);
					items[i] = readNullTerminatedUtf16(buf, strOffset, read);
				}
				int currentPage = pageStart / pageSize;
				int totalPages = (count + pageSize - 1) / pageSize;
				this.immCandidates = new CandidateListState(
						items,
						Math.max(0, Math.min(selection - pageStart, itemCount - 1)),
						currentPage,
						totalPages,
						pageStart
				);
			} finally {
				MemoryUtil.memFree(buf);
			}
		} finally {
			JNI.callPPI(hWnd, himc, this.pImmReleaseContext);
		}
	}

	private static String readNullTerminatedUtf16(ByteBuffer buf, int offset, int limit) {
		if (offset < 0 || offset + 2 > limit) {
			return "";
		}
		StringBuilder sb = new StringBuilder(16);
		for (int p = offset; p + 1 < limit && sb.length() < 64; p += 2) {
			char c = buf.getChar(p);
			if (c == 0) {
				break;
			}
			sb.append(c);
		}
		return sb.toString();
	}

	@Override
	public String getPreeditText() {
		return this.passthrough ? "" : this.preeditText;
	}

	@Override
	public int getPreeditCursor() {
		return this.passthrough ? 0 : this.preeditCursor;
	}

	@Override
	public CandidateListState getCandidates() {
		if (this.passthrough) {
			return CandidateListState.EMPTY;
		}
		if (this.tsfSink != null) {
			CandidateListState tsf = this.tsfSink.getCandidates();
			if (!tsf.isEmpty()) {
				return tsf;
			}
		}
		return this.immCandidates;
	}

	@Override
	public void shutdown() {
		if (this.tsfSink != null) {
			this.tsfSink.shutdown();
			this.tsfSink = null;
		}
		boolean safeToFreeCallback = true;
		if (this.hwnd != 0L && this.origWndProc != 0L) {
			try {
				if (this.pImmAssociateContextEx != 0L) {
					JNI.callPPI(this.hwnd, 0L, IACE_DEFAULT, this.pImmAssociateContextEx);
				}
				if (this.wndProcCallback != null
						&& User32.GetWindowLongPtr(this.hwnd, User32.GWL_WNDPROC) == this.wndProcCallback.address()) {
					User32.SetWindowLongPtr(this.hwnd, User32.GWL_WNDPROC, this.origWndProc);
				} else {
					safeToFreeCallback = false;
				}
			} catch (Throwable ignored) {
				safeToFreeCallback = false;
			}
			if (safeToFreeCallback) {
				this.origWndProc = 0L;
			}
		}
		if (this.wndProcCallback != null) {
			if (safeToFreeCallback) {
				this.wndProcCallback.free();
				this.wndProcCallback = null;
			}
		}
		if (this.imm32 != null) {
			this.imm32.free();
			this.imm32 = null;
		}
		this.attached = false;
		// Keep passthrough=true if another hook kept our WndProc in the chain so messages forward safely
		this.passthrough = !safeToFreeCallback;
		this.lastImeActive = null;
		this.preeditText = "";
		this.preeditCursor = 0;
		this.immCandidates = CandidateListState.EMPTY;
		this.cachedLayoutBadge = "";
	}
}
