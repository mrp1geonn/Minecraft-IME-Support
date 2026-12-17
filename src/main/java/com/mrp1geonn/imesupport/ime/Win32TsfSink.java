package com.mrp1geonn.imesupport.ime;

import com.mrp1geonn.imesupport.IMESupportClient;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.APIUtil;
import org.lwjgl.system.Callback;
import org.lwjgl.system.CallbackI;
import org.lwjgl.system.JNI;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.Pointer;
import org.lwjgl.system.libffi.FFICIF;
import org.lwjgl.system.windows.WindowsLibrary;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

import static org.lwjgl.system.MemoryUtil.*;
import static org.lwjgl.system.libffi.LibFFI.*;

/**
 * Pure-Java + LWJGL Windows TSF (Text Services Framework) ITfUIElementSink.
 *
 * - Intercepts Windows 10 / 11 Modern MS-IME candidate lists AND reading-information boxes
 *   (Japanese, Chinese, Korean), hides the default white OS popups (*pbShow = FALSE) when active,
 *   and streams live candidate items, selection index, and page counts to our themed renderer.
 * - Supports direct candidate selection/finalization via ITfCandidateListUIElementBehavior
 *   when clicking a candidate item with the mouse.
 * - Leaves *pbShow untouched when passthrough mode is active (IME mod toggle OFF).
 */
final class Win32TsfSink {
	private static final int S_OK = 0;
	private static final int E_NOINTERFACE = 0x80004002;
	private static final int CLSCTX_INPROC_SERVER = 1;
	private static final int COINIT_APARTMENTTHREADED = 2;
	private static final int TF_TMAE_UIELEMENTENABLEDONLY = 1;
	private static final int MAX_VISIBLE_ITEMS = 9;

	// Allocated once per JVM (zero native FFICIF leaks across attach/shutdown cycles)
	private static final FFICIF CIF_QI = APIUtil.apiCreateCIF(APIUtil.apiStdcall(), ffi_type_sint32, ffi_type_pointer, ffi_type_pointer, ffi_type_pointer);
	private static final FFICIF CIF_REF = APIUtil.apiCreateCIF(APIUtil.apiStdcall(), ffi_type_uint32, ffi_type_pointer);
	private static final FFICIF CIF_BEGIN = APIUtil.apiCreateCIF(APIUtil.apiStdcall(), ffi_type_sint32, ffi_type_pointer, ffi_type_uint32, ffi_type_pointer);
	private static final FFICIF CIF_UPD = APIUtil.apiCreateCIF(APIUtil.apiStdcall(), ffi_type_sint32, ffi_type_pointer, ffi_type_uint32);

	private WindowsLibrary ole32;
	private WindowsLibrary oleaut32;
	private long pCoUninitialize;
	private long pSysStringLen;
	private long pSysFreeString;
	private boolean coInitialized;

	private long threadMgr;
	private long uiElementMgr;
	private long tfSource;
	private boolean activated;
	private int adviseCookie = -1;

	private long comObj;
	private long comVtbl;
	private long[] cbAddrs;
	@SuppressWarnings("FieldCanBeLocal")
	private CallbackI[] cbRefs; // Strong refs so GC cannot collect callbacks while COM holds pointers

	private ByteBuffer guidIUnknown;
	private ByteBuffer guidSink;
	private ByteBuffer guidCandList;
	private ByteBuffer guidCandBehavior;
	private ByteBuffer guidReadingInfo;

	private volatile boolean suppressOsUi = true;
	private volatile CandidateListState candidates = CandidateListState.EMPTY;
	private int activeElementId = -1;

	boolean attach() {
		try {
			this.ole32 = new WindowsLibrary("ole32.dll");
			this.oleaut32 = new WindowsLibrary("oleaut32.dll");
			long pCoInit = this.ole32.getFunctionAddress("CoInitializeEx");
			long pCoCreate = this.ole32.getFunctionAddress("CoCreateInstance");
			this.pCoUninitialize = this.ole32.getFunctionAddress("CoUninitialize");
			this.pSysStringLen = this.oleaut32.getFunctionAddress("SysStringLen");
			this.pSysFreeString = this.oleaut32.getFunctionAddress("SysFreeString");

			if (pCoInit == 0L || pCoCreate == 0L || this.pSysFreeString == 0L || this.pSysStringLen == 0L) {
				shutdown();
				return false;
			}

			int hrInit = JNI.callPI(0L, COINIT_APARTMENTTHREADED, pCoInit);
			if (hrInit == 0 || hrInit == 1) { // S_OK or S_FALSE
				this.coInitialized = true;
			}

			this.guidIUnknown = allocGuid(0x00000000, 0x0000, 0x0000, 0xC0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46);
			this.guidSink = allocGuid(0xEA1EA136, 0x19DF, 0x11D7, 0xA6, 0xD2, 0x00, 0x06, 0x5B, 0x84, 0x43, 0x5C);
			this.guidCandList = allocGuid(0xEA1EA138, 0x19DF, 0x11D7, 0xA6, 0xD2, 0x00, 0x06, 0x5B, 0x84, 0x43, 0x5C);
			this.guidCandBehavior = allocGuid(0x85FAD185, 0x58CE, 0x497A, 0x94, 0x60, 0x35, 0x53, 0x66, 0xB6, 0x4B, 0x9A);
			this.guidReadingInfo = allocGuid(0xEA1EA139, 0x19DF, 0x11D7, 0xA6, 0xD2, 0x00, 0x06, 0x5B, 0x84, 0x43, 0x5C);

			try (MemoryStack stack = MemoryStack.stackPush()) {
				ByteBuffer clsidTm = stackGuid(stack, 0x529A9E6B, 0x6587, 0x4F23, 0xAB, 0x9E, 0x9C, 0x7D, 0x68, 0x3E, 0x3C, 0x50);
				ByteBuffer iidTmEx = stackGuid(stack, 0x3E90ADE3, 0x7594, 0x4CB0, 0xBB, 0x58, 0x69, 0x62, 0x8F, 0x5F, 0x45, 0x8C);
				ByteBuffer iidUiMgr = stackGuid(stack, 0xEA1EA135, 0x19DF, 0x11D7, 0xA6, 0xD2, 0x00, 0x06, 0x5B, 0x84, 0x43, 0x5C);
				ByteBuffer iidSrc = stackGuid(stack, 0x4EA48A35, 0x60AE, 0x446F, 0x8F, 0xD6, 0xE6, 0xA8, 0xD8, 0x24, 0x59, 0xF7);

				PointerBuffer ppv = stack.mallocPointer(1);
				int hr = JNI.callPPPPI(memAddress(clsidTm), 0L, CLSCTX_INPROC_SERVER, memAddress(iidTmEx), memAddress(ppv), pCoCreate);
				if (hr < 0 || ppv.get(0) == 0L) {
					shutdown();
					return false;
				}
				this.threadMgr = ppv.get(0);
				long tmVtbl = memGetAddress(this.threadMgr);

				IntBuffer clientId = stack.mallocInt(1);
				// ITfThreadMgrEx::ActivateEx is vtable index 14 (IUnknown 0..2, ITfThreadMgr 3..13)
				int hrAct = JNI.callPPI(this.threadMgr, memAddress(clientId), TF_TMAE_UIELEMENTENABLEDONLY, vtblEntry(tmVtbl, 14));
				if (hrAct < 0) {
					shutdown();
					return false;
				}
				this.activated = true;

				ppv.put(0, 0L);
				if (JNI.callPPPI(this.threadMgr, memAddress(iidUiMgr), memAddress(ppv), vtblEntry(tmVtbl, 0)) < 0 || ppv.get(0) == 0L) {
					shutdown();
					return false;
				}
				this.uiElementMgr = ppv.get(0);

				ppv.put(0, 0L);
				if (JNI.callPPPI(this.threadMgr, memAddress(iidSrc), memAddress(ppv), vtblEntry(tmVtbl, 0)) < 0 || ppv.get(0) == 0L) {
					shutdown();
					return false;
				}
				this.tfSource = ppv.get(0);

				buildComSinkObject();

				IntBuffer cookieBuf = stack.mallocInt(1);
				long srcVtbl = memGetAddress(this.tfSource);
				int hrAdv = JNI.callPPPPI(this.tfSource, memAddress(this.guidSink), this.comObj, memAddress(cookieBuf), vtblEntry(srcVtbl, 3));
				if (hrAdv < 0) {
					shutdown();
					return false;
				}
				this.adviseCookie = cookieBuf.get(0);
			}

			IMESupportClient.LOGGER.info("Win32 TSF ITfUIElementSink attached");
			return true;
		} catch (Throwable t) {
			IMESupportClient.LOGGER.warn("Win32 TSF sink unavailable, falling back to IMM32", t);
			shutdown();
			return false;
		}
	}

	void setSuppressOsUi(boolean suppress) {
		this.suppressOsUi = suppress;
		if (!suppress) {
			clearCandidates();
		}
	}

	private void buildComSinkObject() {
		this.comObj = nmemCalloc(1, Pointer.POINTER_SIZE);
		this.comVtbl = nmemCalloc(6, Pointer.POINTER_SIZE);
		memPutAddress(this.comObj, this.comVtbl);

		CallbackI cbQI = new CallbackI() {
			@Override public FFICIF getCallInterface() { return CIF_QI; }
			@Override public void callback(long ret, long args) {
				long self = memGetAddress(memGetAddress(args));
				long riid = memGetAddress(memGetAddress(args + Pointer.POINTER_SIZE));
				long ppvOut = memGetAddress(memGetAddress(args + 2L * Pointer.POINTER_SIZE));
				if (guidEquals(riid, guidIUnknown) || guidEquals(riid, guidSink)) {
					memPutAddress(ppvOut, self);
					memPutInt(ret, S_OK);
				} else {
					memPutAddress(ppvOut, 0L);
					memPutInt(ret, E_NOINTERFACE);
				}
			}
		};
		CallbackI cbAddRef = new CallbackI() {
			@Override public FFICIF getCallInterface() { return CIF_REF; }
			@Override public void callback(long ret, long args) { memPutInt(ret, 1); }
		};
		CallbackI cbRelease = new CallbackI() {
			@Override public FFICIF getCallInterface() { return CIF_REF; }
			@Override public void callback(long ret, long args) { memPutInt(ret, 1); }
		};
		CallbackI cbBegin = new CallbackI() {
			@Override public FFICIF getCallInterface() { return CIF_BEGIN; }
			@Override public void callback(long ret, long args) {
				int elementId = memGetInt(memGetAddress(args + Pointer.POINTER_SIZE));
				long pbShow = memGetAddress(memGetAddress(args + 2L * Pointer.POINTER_SIZE));
				onBeginUIElement(elementId, pbShow);
				memPutInt(ret, S_OK);
			}
		};
		CallbackI cbUpdate = new CallbackI() {
			@Override public FFICIF getCallInterface() { return CIF_UPD; }
			@Override public void callback(long ret, long args) {
				int elementId = memGetInt(memGetAddress(args + Pointer.POINTER_SIZE));
				onUpdateUIElement(elementId);
				memPutInt(ret, S_OK);
			}
		};
		CallbackI cbEnd = new CallbackI() {
			@Override public FFICIF getCallInterface() { return CIF_UPD; }
			@Override public void callback(long ret, long args) {
				int elementId = memGetInt(memGetAddress(args + Pointer.POINTER_SIZE));
				onEndUIElement(elementId);
				memPutInt(ret, S_OK);
			}
		};

		this.cbRefs = new CallbackI[]{cbQI, cbAddRef, cbRelease, cbBegin, cbUpdate, cbEnd};
		this.cbAddrs = new long[6];
		for (int i = 0; i < 6; i++) {
			this.cbAddrs[i] = this.cbRefs[i].address();
			memPutAddress(this.comVtbl + (long) i * Pointer.POINTER_SIZE, this.cbAddrs[i]);
		}
	}

	private void onBeginUIElement(int elementId, long pbShowPtr) {
		if (!this.suppressOsUi) {
			return;
		}
		try {
			long candElem = queryElementInterface(elementId, this.guidCandList);
			if (candElem != 0L) {
				try {
					// Hide Windows' default white candidate popup; our themed animated popup renders it
					if (pbShowPtr != 0L) {
						memPutInt(pbShowPtr, 0);
					}
					this.activeElementId = elementId;
					readCandidateList(candElem);
				} finally {
					comRelease(candElem);
				}
				return;
			}
			// Also hide Windows' white TSF reading/composition floating window ("か") or any other TSF popup
			long readElem = queryElementInterface(elementId, this.guidReadingInfo);
			if (readElem != 0L) {
				try {
					if (pbShowPtr != 0L) {
						memPutInt(pbShowPtr, 0);
					}
				} finally {
					comRelease(readElem);
				}
				return;
			}
			if (pbShowPtr != 0L) {
				memPutInt(pbShowPtr, 0);
			}
		} catch (Throwable ignored) {
		}
	}

	private void onUpdateUIElement(int elementId) {
		if (!this.suppressOsUi) {
			return;
		}
		if (elementId != this.activeElementId && this.activeElementId != -1) {
			return;
		}
		try {
			long candElem = queryElementInterface(elementId, this.guidCandList);
			if (candElem != 0L) {
				try {
					this.activeElementId = elementId;
					readCandidateList(candElem);
				} finally {
					comRelease(candElem);
				}
			}
		} catch (Throwable ignored) {
		}
	}

	private void onEndUIElement(int elementId) {
		if (elementId == this.activeElementId || this.activeElementId == -1) {
			this.activeElementId = -1;
			this.candidates = CandidateListState.EMPTY;
		}
	}

	boolean selectCandidate(int indexInPage) {
		CandidateListState state = this.candidates;
		if (!this.suppressOsUi || this.activeElementId == -1 || state.isEmpty()) {
			return false;
		}
		if (indexInPage < 0 || indexInPage >= state.pageItems.length) {
			return false;
		}
		int absIndex = state.pageStart + indexInPage;
		long behavior = queryElementInterface(this.activeElementId, this.guidCandBehavior);
		if (behavior == 0L) {
			return false;
		}
		try {
			long vtbl = memGetAddress(behavior);
			// ITfCandidateListUIElementBehavior::SetSelection (vtable 15), Finalize (vtable 16)
			int hrSel = JNI.callPI(behavior, absIndex, vtblEntry(vtbl, 15));
			int hrFin = JNI.callPI(behavior, vtblEntry(vtbl, 16));
			return hrSel >= 0 && hrFin >= 0;
		} catch (Throwable ignored) {
			return false;
		} finally {
			comRelease(behavior);
		}
	}

	private long queryElementInterface(int elementId, ByteBuffer targetIid) {
		if (this.uiElementMgr == 0L || targetIid == null) {
			return 0L;
		}
		try (MemoryStack stack = MemoryStack.stackPush()) {
			PointerBuffer ppElem = stack.mallocPointer(1);
			long mgrVtbl = memGetAddress(this.uiElementMgr);
			// ITfUIElementMgr::GetUIElement is vtable index 6: (this, DWORD id, ITfUIElement **pp)
			int hr = JNI.callPPI(this.uiElementMgr, elementId, memAddress(ppElem), vtblEntry(mgrVtbl, 6));
			if (hr < 0 || ppElem.get(0) == 0L) {
				return 0L;
			}
			long uiElem = ppElem.get(0);
			try {
				PointerBuffer ppTarget = stack.mallocPointer(1);
				long elemVtbl = memGetAddress(uiElem);
				if (JNI.callPPPI(uiElem, memAddress(targetIid), memAddress(ppTarget), vtblEntry(elemVtbl, 0)) >= 0) {
					return ppTarget.get(0);
				}
				return 0L;
			} finally {
				comRelease(uiElem);
			}
		}
	}

	private void readCandidateList(long candElem) {
		long vtbl = memGetAddress(candElem);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			IntBuffer countBuf = stack.mallocInt(1);
			// ITfCandidateListUIElement::GetCount (index 9)
			if (JNI.callPPI(candElem, memAddress(countBuf), vtblEntry(vtbl, 9)) < 0) {
				return;
			}
			int total = countBuf.get(0);
			if (total <= 0) {
				this.candidates = CandidateListState.EMPTY;
				return;
			}

			IntBuffer selBuf = stack.mallocInt(1);
			// GetSelection (index 10)
			int selection = 0;
			if (JNI.callPPI(candElem, memAddress(selBuf), vtblEntry(vtbl, 10)) >= 0) {
				selection = Math.max(0, Math.min(selBuf.get(0), total - 1));
			}

			// GetCurrentPage (index 14) & GetPageIndex (index 12)
			IntBuffer curPageBuf = stack.mallocInt(1);
			int currentPage = 0;
			if (JNI.callPPI(candElem, memAddress(curPageBuf), vtblEntry(vtbl, 14)) >= 0) {
				currentPage = Math.max(0, curPageBuf.get(0));
			}

			int pageStart = (selection / MAX_VISIBLE_ITEMS) * MAX_VISIBLE_ITEMS;
			int pageEnd = Math.min(total, pageStart + MAX_VISIBLE_ITEMS);
			int totalPages = (total + MAX_VISIBLE_ITEMS - 1) / MAX_VISIBLE_ITEMS;

			IntBuffer pageCntBuf = stack.mallocInt(1);
			if (JNI.callPPPI(candElem, 0L, 0, memAddress(pageCntBuf), vtblEntry(vtbl, 12)) >= 0) {
				int pageCnt = pageCntBuf.get(0);
				if (pageCnt > 0 && pageCnt <= 1024) {
					IntBuffer pageIdxBuf = stack.mallocInt(pageCnt);
					if (JNI.callPPPI(candElem, memAddress(pageIdxBuf), pageCnt, memAddress(pageCntBuf), vtblEntry(vtbl, 12)) >= 0) {
						totalPages = pageCnt;
						currentPage = Math.max(0, Math.min(currentPage, pageCnt - 1));
						pageStart = Math.max(0, Math.min(pageIdxBuf.get(currentPage), total - 1));
						int nextStart = (currentPage + 1 < pageCnt) ? pageIdxBuf.get(currentPage + 1) : total;
						pageEnd = Math.max(pageStart + 1, Math.min(total, Math.min(nextStart, pageStart + MAX_VISIBLE_ITEMS)));
					}
				}
			} else {
				currentPage = selection / MAX_VISIBLE_ITEMS;
			}

			int itemCount = pageEnd - pageStart;
			String[] items = new String[itemCount];
			PointerBuffer bstrBuf = stack.mallocPointer(1);
			for (int i = 0; i < itemCount; i++) {
				bstrBuf.put(0, 0L);
				// GetString (index 11): (this, UINT uIndex, BSTR *pstr)
				int hr = JNI.callPPI(candElem, pageStart + i, memAddress(bstrBuf), vtblEntry(vtbl, 11));
				long bstr = bstrBuf.get(0);
				if (hr >= 0 && bstr != 0L) {
					try {
						int len = JNI.callPI(bstr, this.pSysStringLen);
						items[i] = readUtf16(bstr, Math.min(len, 64));
					} finally {
						JNI.callPV(bstr, this.pSysFreeString);
					}
				} else {
					items[i] = "";
				}
			}

			int selInPage = Math.max(0, Math.min(selection - pageStart, itemCount - 1));
			this.candidates = new CandidateListState(items, selInPage, currentPage, totalPages, pageStart);
		}
	}

	private static String readUtf16(long ptr, int charCount) {
		if (charCount <= 0) {
			return "";
		}
		char[] chars = new char[charCount];
		for (int i = 0; i < charCount; i++) {
			chars[i] = (char) memGetShort(ptr + (long) i * 2L);
		}
		return new String(chars);
	}

	CandidateListState getCandidates() {
		return this.candidates;
	}

	void clearCandidates() {
		this.activeElementId = -1;
		this.candidates = CandidateListState.EMPTY;
	}

	void shutdown() {
		this.candidates = CandidateListState.EMPTY;
		this.activeElementId = -1;

		if (this.tfSource != 0L) {
			if (this.adviseCookie != -1) {
				try {
					JNI.callPI(this.tfSource, this.adviseCookie, vtblEntry(memGetAddress(this.tfSource), 4));
				} catch (Throwable ignored) {
				}
				this.adviseCookie = -1;
			}
			comRelease(this.tfSource);
			this.tfSource = 0L;
		}
		if (this.uiElementMgr != 0L) {
			comRelease(this.uiElementMgr);
			this.uiElementMgr = 0L;
		}
		if (this.threadMgr != 0L) {
			if (this.activated) {
				try {
					JNI.callPI(this.threadMgr, vtblEntry(memGetAddress(this.threadMgr), 4));
				} catch (Throwable ignored) {
				}
				this.activated = false;
			}
			comRelease(this.threadMgr);
			this.threadMgr = 0L;
		}
		if (this.cbAddrs != null) {
			for (long addr : this.cbAddrs) {
				if (addr != 0L) {
					Callback.free(addr);
				}
			}
			this.cbAddrs = null;
			this.cbRefs = null;
		}
		if (this.comVtbl != 0L) {
			nmemFree(this.comVtbl);
			this.comVtbl = 0L;
		}
		if (this.comObj != 0L) {
			nmemFree(this.comObj);
			this.comObj = 0L;
		}
		if (this.guidIUnknown != null) { memFree(this.guidIUnknown); this.guidIUnknown = null; }
		if (this.guidSink != null) { memFree(this.guidSink); this.guidSink = null; }
		if (this.guidCandList != null) { memFree(this.guidCandList); this.guidCandList = null; }
		if (this.guidCandBehavior != null) { memFree(this.guidCandBehavior); this.guidCandBehavior = null; }
		if (this.guidReadingInfo != null) { memFree(this.guidReadingInfo); this.guidReadingInfo = null; }
		if (this.coInitialized && this.pCoUninitialize != 0L) {
			JNI.callV(this.pCoUninitialize);
			this.coInitialized = false;
		}
		if (this.oleaut32 != null) { this.oleaut32.free(); this.oleaut32 = null; }
		if (this.ole32 != null) { this.ole32.free(); this.ole32 = null; }
	}

	private static long vtblEntry(long vtbl, int index) {
		return memGetAddress(vtbl + (long) index * Pointer.POINTER_SIZE);
	}

	private static void comRelease(long comPtr) {
		if (comPtr != 0L) {
			try {
				JNI.callPI(comPtr, vtblEntry(memGetAddress(comPtr), 2));
			} catch (Throwable ignored) {
			}
		}
	}

	private static ByteBuffer allocGuid(int d1, int d2, int d3, int... d4) {
		ByteBuffer b = memAlloc(16);
		b.putInt(d1).putShort((short) d2).putShort((short) d3);
		for (int v : d4) b.put((byte) v);
		b.flip();
		return b;
	}

	private static ByteBuffer stackGuid(MemoryStack stack, int d1, int d2, int d3, int... d4) {
		ByteBuffer b = stack.malloc(16);
		b.putInt(d1).putShort((short) d2).putShort((short) d3);
		for (int v : d4) b.put((byte) v);
		b.flip();
		return b;
	}

	private static boolean guidEquals(long ptr, ByteBuffer g) {
		for (int i = 0; i < 16; i++) {
			if (memGetByte(ptr + i) != g.get(i)) {
				return false;
			}
		}
		return true;
	}
}
