package com.mrp1geonn.imesupport.ime;

/**
 * Cross-platform native IME backend abstraction.
 * - Windows 7/10/11: Win32ImeBackend (Hybrid TSF + IMM32)
 * - macOS: MacOsImeBackend (Carbon HIToolbox TIS)
 * - Linux: LinuxImeBackend (Fcitx5 / IBus / XKB)
 *
 * Each backend is lazily classloaded only on its matching OS.
 */
public interface ImeBackend {
	boolean attach(long glfwWindow);

	/**
	 * When passthrough is true (user turned "Enable IME" OFF), the backend restores
	 * default OS behavior and stops suppressing or intercepting native IME switching (e.g. Alt+`).
	 */
	void setPassthrough(boolean passthrough);

	void setImeActive(boolean active);

	void updateCaretNormalized(double normX, double normY, double normLineHeight);

	String getPreeditText();

	int getPreeditCursor();

	CandidateListState getCandidates();

	/**
	 * Selects and commits the candidate at the given 0-based index within the visible page.
	 */
	boolean selectCandidate(int indexInPage);

	/**
	 * Returns a short, live keyboard/IME layout indicator badge (e.g. "あ", "ア", "中", "한", "RU", "EN"),
	 * or empty string if unknown.
	 */
	String getLayoutBadge();

	void shutdown();
}
