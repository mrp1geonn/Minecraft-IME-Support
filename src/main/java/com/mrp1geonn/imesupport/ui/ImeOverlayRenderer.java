package com.mrp1geonn.imesupport.ui;

import com.mrp1geonn.imesupport.config.CandidateLayout;
import com.mrp1geonn.imesupport.config.ThemeMode;
import com.mrp1geonn.imesupport.ime.CandidateListState;
import com.mrp1geonn.imesupport.ui.gpu.UiGpuAtlas;
import com.mrp1geonn.imesupport.ui.gpu.UiResourceManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.network.chat.Component;

/**
 * Renders on the top GUI stratum (above CommandSuggestions, Inventory, Signs):
 * 1. Live keyboard/IME layout badge (JP あ / JP ア / JP A / ZH 中 / KO 한 / RU / EN), lifted cleanly above Chat bar.
 * 2. Inline preedit pill right at the caret using our smooth anti-aliased Inter + OS CJK font.
 * 3. Snappy themed candidate popup (Vertical OR Horizontal) with instant page-wrap snap & exact mouse hitboxes.
 */
public final class ImeOverlayRenderer {
	private static final int MAX_HITS = 9;

	private static float animAlpha;
	private static float animBadgeAlpha;
	private static float animSelection;
	private static float animHorizX;
	private static float animHorizW;
	private static boolean hadCandidates;
	private static boolean hadHorizSel;
	private static int lastCandidatePage = -1;
	private static int lastSelectedInPage = -1;
	private static long lastNanos = System.nanoTime();

	// Exact screen-space hitboxes for mouse-click candidate selection (0..hitCount-1)
	private static int hitCount;
	private static final int[] hitX = new int[MAX_HITS];
	private static final int[] hitY = new int[MAX_HITS];
	private static final int[] hitW = new int[MAX_HITS];
	private static final int[] hitH = new int[MAX_HITS];
	private static final int[] hitIndex = new int[MAX_HITS];

	// Scratch buffers for horizontal layout measurement (zero per-frame allocations)
	private static final int[] horizItemW = new int[MAX_HITS];

	private ImeOverlayRenderer() {
	}

	public static void resetAnimations() {
		animAlpha = 0f;
		animBadgeAlpha = 0f;
		animSelection = 0f;
		animHorizX = 0f;
		animHorizW = 0f;
		hadCandidates = false;
		hadHorizSel = false;
		lastCandidatePage = -1;
		lastSelectedInPage = -1;
		hitCount = 0;
		lastNanos = System.nanoTime();
	}

	public static int hitTestCandidate(double guiMouseX, double guiMouseY) {
		for (int i = 0; i < hitCount; i++) {
			if (guiMouseX >= hitX[i] && guiMouseX < hitX[i] + hitW[i]
					&& guiMouseY >= hitY[i] && guiMouseY < hitY[i] + hitH[i]) {
				return hitIndex[i];
			}
		}
		return -1;
	}

	public static void render(
			GuiGraphics g,
			Font font,
			Minecraft minecraft,
			ThemeMode theme,
			CandidateLayout candidateLayout,
			String preedit,
			int preeditCursor,
			CandidateListState candidates,
			String layoutBadge,
			int caretX,
			int caretY,
			int caretLineH,
			int preferredPopupY,
			int fieldX,
			int fieldY,
			int fieldW,
			int fieldH
	) {
		boolean hasPreedit = preedit != null && !preedit.isEmpty();
		boolean hasCands = candidates != null && !candidates.isEmpty();
		boolean hasBadge = layoutBadge != null && !layoutBadge.isEmpty();

		long now = System.nanoTime();
		float dt = Math.min(0.05f, Math.max(0f, (now - lastNanos) * 1e-9f));
		lastNanos = now;

		if (!hasCands) {
			hitCount = 0;
			hadCandidates = false;
			hadHorizSel = false;
			lastCandidatePage = -1;
			lastSelectedInPage = -1;
		}
		if (!hasPreedit && !hasCands && !hasBadge) {
			animAlpha = 0f;
			animBadgeAlpha = 0f;
			return;
		}

		if (!UiResourceManager.isAtlasLoaded()) {
			UiResourceManager.acquire(minecraft);
		}

		float openEase = 1f - (float) Math.exp(-28.0 * dt);

		// 1. Live keyboard/IME layout badge cleanly positioned beside/above active field without overlapping widgets
		if (hasBadge && fieldW > 0 && fieldH > 0) {
			animBadgeAlpha += (1f - animBadgeAlpha) * openEase;
			renderLayoutBadge(g, font, minecraft, theme, layoutBadge, fieldX, fieldY, fieldW, fieldH);
		} else {
			animBadgeAlpha = 0f;
		}

		if (!hasPreedit && !hasCands) {
			animAlpha = 0f;
			return;
		}

		animAlpha += (1f - animAlpha) * openEase;

		if (hasCands) {
			boolean jumped = !hadCandidates
					|| candidates.currentPage != lastCandidatePage
					|| Math.abs(candidates.selectedInPage - lastSelectedInPage) > 2;
			if (jumped) {
				// Instant snap on page flip or wrap (e.g. 9 -> 1) so user never loses track of selection
				animSelection = candidates.selectedInPage;
				hadHorizSel = false;
				hadCandidates = true;
			} else {
				// Ultra-snappy ~30ms glide so fast Tab/Arrow navigation feels crisp and responsive
				float selEase = 1f - (float) Math.exp(-58.0 * dt);
				animSelection += (candidates.selectedInPage - animSelection) * selEase;
				if (Math.abs(candidates.selectedInPage - animSelection) < 0.01f) {
					animSelection = candidates.selectedInPage;
				}
			}
			lastCandidatePage = candidates.currentPage;
			lastSelectedInPage = candidates.selectedInPage;
		}

		// 2. Inline preedit pill right at the caret
		if (hasPreedit) {
			renderPreeditPill(g, font, theme, preedit, preeditCursor, caretX, caretY);
		}

		// 3. Snappy themed candidate popup (Vertical OR Horizontal) always anchored cleanly to caret
		if (hasCands) {
			if (candidateLayout == CandidateLayout.HORIZONTAL) {
				renderCandidatePopupHorizontal(g, font, theme, candidates, caretX, caretY, caretLineH, preferredPopupY, dt);
			} else {
				hadHorizSel = false;
				renderCandidatePopupVertical(g, font, theme, candidates, caretX, caretY, caretLineH, preferredPopupY);
			}
		}
	}

	private static void renderLayoutBadge(
			GuiGraphics g, Font font, Minecraft minecraft, ThemeMode theme, String badge,
			int fieldX, int fieldY, int fieldW, int fieldH
	) {
		int guiW = g.guiWidth();
		int guiH = g.guiHeight();
		Component comp = UiFonts.bold(badge);
		int textW = font.width(comp);
		int badgeW = Math.max(22, textW + 10);
		int badgeH = 14;

		int bx;
		int by;
		if (fieldW >= guiW - 40) {
			// Chat bar: lift cleanly ABOVE the right end of the chat input line (never inside the typing box)
			bx = fieldX + fieldW - badgeW - 2;
			by = Math.max(2, fieldY - badgeH - 4);
		} else {
			int rightBx = fieldX + fieldW + 4;
			int rightBy = fieldH <= 24 ? (fieldY + (fieldH - badgeH) / 2) : fieldY;
			if (rightBx + badgeW <= guiW - 4 && !overlapsScreenWidget(minecraft, rightBx, rightBy, badgeW, badgeH, fieldX, fieldY, fieldW, fieldH)) {
				// Standard input (Anvil, Command Block, Creative Search, Book, Sign): sit beside right edge
				bx = rightBx;
				by = rightBy;
			} else {
				// Adjacent button/widget on the right (or narrow screen): lift above right edge
				bx = fieldX + fieldW - badgeW;
				by = Math.max(2, fieldY - badgeH - 4);
				if (overlapsScreenWidget(minecraft, bx, by, badgeW, badgeH, fieldX, fieldY, fieldW, fieldH)) {
					return;
				}
			}
		}

		bx = Math.max(2, Math.min(guiW - badgeW - 2, bx));
		by = Math.max(2, Math.min(guiH - badgeH - 2, by));

		int bg = scaleAlpha(theme.windowCanvas, animBadgeAlpha);
		int border = scaleAlpha(theme.strongBorder, animBadgeAlpha);
		int fg = scaleAlpha(theme.textPrimary, animBadgeAlpha);

		UiGpuAtlas.drawRoundedRect(g, bx, by, badgeW, badgeH, 5, bg);
		UiGpuAtlas.drawRoundedBorder(g, bx, by, badgeW, badgeH, 5, border);
		g.drawString(font, comp, bx + (badgeW - textW) / 2, by + 3, fg, false);
	}

	private static boolean overlapsScreenWidget(
			Minecraft minecraft,
			int rx, int ry, int rw, int rh,
			int fieldX, int fieldY, int fieldW, int fieldH
	) {
		if (minecraft == null || minecraft.screen == null) {
			return false;
		}
		for (GuiEventListener child : minecraft.screen.children()) {
			if (child instanceof AbstractWidget w && w.visible) {
				if (w.getX() == fieldX && w.getY() == fieldY && w.getWidth() == fieldW && w.getHeight() == fieldH) {
					continue;
				}
				if (rx < w.getX() + w.getWidth() && rx + rw > w.getX()
						&& ry < w.getY() + w.getHeight() && ry + rh > w.getY()) {
					return true;
				}
			}
		}
		return false;
	}

	private static void renderPreeditPill(
			GuiGraphics g, Font font, ThemeMode theme,
			String preedit, int preeditCursor, int caretX, int caretY
	) {
		Component comp = UiFonts.bold(preedit);
		int textW = font.width(comp);
		int padX = 5;
		int pillW = textW + padX * 2;
		int pillH = 14;
		int x = Math.max(2, Math.min(g.guiWidth() - pillW - 2, caretX - 2));
		int y = Math.max(2, Math.min(g.guiHeight() - pillH - 2, caretY - 2));

		int bg = scaleAlpha(theme.stageSurface, animAlpha);
		int border = scaleAlpha(theme.strongBorder, animAlpha);
		int fg = scaleAlpha(theme.textPrimary, animAlpha);

		UiGpuAtlas.drawRoundedRect(g, x, y, pillW, pillH, 4, bg);
		UiGpuAtlas.drawRoundedBorder(g, x, y, pillW, pillH, 4, border);
		UiGpuAtlas.drawHairline(g, x + padX, y + pillH - 2, textW, 1, border);
		g.drawString(font, comp, x + padX, y + 3, fg, false);

		int cursorIdx = Math.max(0, Math.min(preeditCursor, preedit.length()));
		int cx = x + padX + (cursorIdx > 0 ? font.width(UiFonts.bold(preedit.substring(0, cursorIdx))) : 0);
		UiGpuAtlas.drawHairline(g, cx, y + 3, 1, 8, fg);
	}

	private static void renderCandidatePopupVertical(
			GuiGraphics g, Font font, ThemeMode theme,
			CandidateListState cands, int caretX, int caretY, int caretLineH, int preferredPopupY
	) {
		String[] items = cands.pageItems;
		int count = Math.min(items.length, MAX_HITS);
		int rowH = 15;
		int pad = 5;
		int footerH = cands.totalPages > 1 ? 13 : 0;

		int maxItemW = 72;
		for (int i = 0; i < count; i++) {
			int w = 16 + font.width(UiFonts.bold(items[i])) + 10;
			if (w > maxItemW) {
				maxItemW = w;
			}
		}
		int guiW = g.guiWidth();
		int guiH = g.guiHeight();
		int popW = Math.min(guiW - 12, maxItemW + pad * 2);
		int popH = pad * 2 + count * rowH + footerH;

		int targetX = Math.max(6, Math.min(guiW - popW - 6, caretX - 2));
		int targetY = computeCaretPopupY(guiH, popH, caretY, caretLineH, preferredPopupY);

		int slideOffset = Math.round((1f - animAlpha) * 3f);
		int drawY = targetY + slideOffset;

		int bg = scaleAlpha(theme.windowCanvas, animAlpha);
		int border = scaleAlpha(theme.hairlineBorder, animAlpha);
		int activeBg = scaleAlpha(theme.activePill, animAlpha);
		int activeFg = scaleAlpha(theme.activePillText, animAlpha);
		int normalFg = scaleAlpha(theme.textPrimary, animAlpha);
		int numMuted = scaleAlpha(theme.textMuted, animAlpha);

		UiGpuAtlas.drawRoundedRect(g, targetX, drawY, popW, popH, 10, bg);
		UiGpuAtlas.drawRoundedBorder(g, targetX, drawY, popW, popH, 10, border);

		int listX = targetX + pad;
		int listY = drawY + pad;
		int itemW = popW - pad * 2;
		int selY = listY + Math.round(animSelection * rowH);
		UiGpuAtlas.drawRoundedRect(g, listX, selY, itemW, rowH, 5, activeBg);

		hitCount = count;
		for (int i = 0; i < count; i++) {
			int ry = listY + i * rowH;
			hitX[i] = listX;
			hitY[i] = ry;
			hitW[i] = itemW;
			hitH[i] = rowH;
			hitIndex[i] = i;

			boolean selected = i == cands.selectedInPage;
			String numStr = Integer.toString(i + 1);
			g.drawString(font, UiFonts.bold(numStr), listX + 5, ry + 3, selected ? activeFg : numMuted, false);
			g.drawString(font, UiFonts.bold(items[i]), listX + 16, ry + 3, selected ? activeFg : normalFg, false);
		}

		if (footerH > 0) {
			int fy = listY + count * rowH + 2;
			UiGpuAtlas.drawHairline(g, listX + 2, fy, itemW - 4, 1, border);
			String pageStr = (cands.currentPage + 1) + " / " + cands.totalPages;
			Component pageComp = UiFonts.bold(pageStr);
			int pw = font.width(pageComp);
			g.drawString(font, pageComp, listX + itemW - pw - 4, fy + 3, numMuted, false);
		}
	}

	private static void renderCandidatePopupHorizontal(
			GuiGraphics g, Font font, ThemeMode theme,
			CandidateListState cands, int caretX, int caretY, int caretLineH, int preferredPopupY, float dt
	) {
		String[] items = cands.pageItems;
		int count = Math.min(items.length, MAX_HITS);
		int pad = 5;
		int itemH = 16;
		int gap = 3;

		String pageStr = cands.totalPages > 1 ? ((cands.currentPage + 1) + "/" + cands.totalPages) : null;
		int pageW = pageStr != null ? (font.width(UiFonts.bold(pageStr)) + 10) : 0;

		int guiW = g.guiWidth();
		int guiH = g.guiHeight();
		int maxContentW = Math.max(40, guiW - 16 - pad * 2 - pageW);

		for (int i = 0; i < count; i++) {
			horizItemW[i] = 14 + font.width(UiFonts.bold(items[i])) + 6;
		}

		// Window around selectedInPage so the active candidate is ALWAYS visible even on narrow screens
		int selAbs = Math.max(0, Math.min(cands.selectedInPage, count - 1));
		int winStart = 0;
		int winEnd = 0;
		int itemsTotalW = 0;
		while (winEnd < count) {
			int nextW = itemsTotalW + (winEnd > winStart ? gap : 0) + horizItemW[winEnd];
			if (winEnd > winStart && nextW > maxContentW) {
				if (selAbs >= winEnd) {
					winStart++;
					itemsTotalW = 0;
					winEnd = winStart;
					continue;
				}
				break;
			}
			itemsTotalW = nextW;
			winEnd++;
		}
		int visibleCount = winEnd - winStart;
		if (visibleCount <= 0) {
			hitCount = 0;
			return;
		}

		int popW = Math.min(guiW - 12, pad * 2 + itemsTotalW + pageW);
		int popH = pad * 2 + itemH;

		int targetX = Math.max(6, Math.min(guiW - popW - 6, caretX - 2));
		int targetY = computeCaretPopupY(guiH, popH, caretY, caretLineH, preferredPopupY);

		int slideOffset = Math.round((1f - animAlpha) * 3f);
		int drawY = targetY + slideOffset;

		int bg = scaleAlpha(theme.windowCanvas, animAlpha);
		int border = scaleAlpha(theme.hairlineBorder, animAlpha);
		int activeBg = scaleAlpha(theme.activePill, animAlpha);
		int activeFg = scaleAlpha(theme.activePillText, animAlpha);
		int normalFg = scaleAlpha(theme.textPrimary, animAlpha);
		int numMuted = scaleAlpha(theme.textMuted, animAlpha);

		UiGpuAtlas.drawRoundedRect(g, targetX, drawY, popW, popH, 9, bg);
		UiGpuAtlas.drawRoundedBorder(g, targetX, drawY, popW, popH, 9, border);

		int listX = targetX + pad;
		int listY = drawY + pad;

		int selLocal = Math.max(0, Math.min(selAbs - winStart, visibleCount - 1));
		int targetSelX = 0;
		for (int i = 0; i < selLocal; i++) {
			targetSelX += horizItemW[winStart + i] + gap;
		}
		int targetSelW = horizItemW[winStart + selLocal];

		if (!hadHorizSel) {
			animHorizX = targetSelX;
			animHorizW = targetSelW;
			hadHorizSel = true;
		} else {
			float selEase = 1f - (float) Math.exp(-58.0 * dt);
			animHorizX += (targetSelX - animHorizX) * selEase;
			animHorizW += (targetSelW - animHorizW) * selEase;
		}

		UiGpuAtlas.drawRoundedRect(g, listX + Math.round(animHorizX), listY, Math.max(10, Math.round(animHorizW)), itemH, 5, activeBg);

		hitCount = visibleCount;
		int curX = listX;
		for (int i = 0; i < visibleCount; i++) {
			int idx = winStart + i;
			int iw = horizItemW[idx];
			hitX[i] = curX;
			hitY[i] = listY;
			hitW[i] = iw;
			hitH[i] = itemH;
			hitIndex[i] = idx;

			boolean selected = idx == cands.selectedInPage;
			String numStr = Integer.toString(idx + 1);
			g.drawString(font, UiFonts.bold(numStr), curX + 4, listY + 4, selected ? activeFg : numMuted, false);
			g.drawString(font, UiFonts.bold(items[idx]), curX + 14, listY + 4, selected ? activeFg : normalFg, false);
			curX += iw + gap;
		}

		if (pageStr != null) {
			int sepX = curX + 2;
			UiGpuAtlas.drawHairline(g, sepX, listY + 3, 1, itemH - 6, border);
			g.drawString(font, UiFonts.bold(pageStr), sepX + 5, listY + 4, numMuted, false);
		}
	}

	private static int computeCaretPopupY(int guiH, int popH, int caretY, int caretLineH, int preferredPopupY) {
		int belowY = preferredPopupY >= 0 ? preferredPopupY : (caretY + caretLineH + 4);
		if (belowY + popH <= guiH - 4) {
			return belowY;
		}
		return Math.max(4, caretY - popH - 6);
	}

	private static int scaleAlpha(int argb, float factor) {
		int a = (argb >>> 24) & 0xFF;
		int scaled = Math.min(255, Math.max(0, Math.round(a * factor)));
		return (scaled << 24) | (argb & 0x00FFFFFF);
	}
}
