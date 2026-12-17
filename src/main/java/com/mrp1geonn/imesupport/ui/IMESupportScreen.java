package com.mrp1geonn.imesupport.ui;

import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import com.mrp1geonn.imesupport.IMESupportClient;
import com.mrp1geonn.imesupport.config.CandidateLayout;
import com.mrp1geonn.imesupport.config.MemoryMode;
import com.mrp1geonn.imesupport.config.ModConfig;
import com.mrp1geonn.imesupport.config.ThemeMode;
import com.mrp1geonn.imesupport.config.UiLanguage;
import com.mrp1geonn.imesupport.ime.ImeManager;
import com.mrp1geonn.imesupport.ui.gpu.FastBackdropBlur;
import com.mrp1geonn.imesupport.ui.gpu.UiGpuAtlas;
import com.mrp1geonn.imesupport.ui.gpu.UiResourceManager;
import com.mrp1geonn.imesupport.util.KeyNames;
import com.mrp1geonn.imesupport.util.PlatformDetector;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * Minimalist Win11 / macOS / minimal.gallery settings window.
 *
 * Tabs:
 * 1. IME        — Enable IME, Candidate layout (Vertical / Horizontal)
 * 2. Appearance — Theme, UI Language (5 langs), Backdrop blur, 1%-precision opacity slider, Reset window position & size
 * 3. System     — Menu hotkey (synced with vanilla Controls), Memory mode, Full OS Platform
 * 4. About      — Pure mod metadata only (Version, Author, License)
 */
public final class IMESupportScreen extends Screen {
	private static final int EDGE_HIT = 6;
	private static final int CORNER_HIT = 10;
	private static final int TOP_DRAG_H = 26;
	private static final int OUTER_PAD = 10;
	private static final int STAGE_TOP_H = 28;
	private static final int COMPACT_THRESHOLD = 430;
	private static final int COMPACT_SIDEBAR_W = 44;

	private static final Tab[] TABS = Tab.values();
	private static final ThemeMode[] THEMES = ThemeMode.values();
	private static final CandidateLayout[] CANDIDATE_LAYOUTS = CandidateLayout.values();
	private static final MemoryMode[] MEMORY_MODES = MemoryMode.values();
	private static final UiLanguage[] UI_LANGUAGES = UiLanguage.values();
	private static final String[] LANG_LABELS = buildLangLabels();

	private static final String MOD_VERSION = FabricLoader.getInstance()
			.getModContainer(IMESupportClient.MOD_ID)
			.map(c -> c.getMetadata().getVersion().getFriendlyString())
			.orElse("1.0");

	private static boolean backdropBlurActive;
	private static int backdropBlurStrength = 50;
	private static CursorType resizeNwseCursor;
	private static CursorType resizeNeswCursor;

	private static String[] buildLangLabels() {
		String[] arr = new String[UI_LANGUAGES.length];
		for (int i = 0; i < UI_LANGUAGES.length; i++) {
			arr[i] = UI_LANGUAGES[i].nativeName;
		}
		return arr;
	}

	private enum Tab {
		IME(UiGpuAtlas.Icon.GENERAL),
		APPEARANCE(UiGpuAtlas.Icon.APPEARANCE),
		SYSTEM(UiGpuAtlas.Icon.PERFORMANCE),
		ABOUT(UiGpuAtlas.Icon.ABOUT);

		final UiGpuAtlas.Icon icon;

		Tab(UiGpuAtlas.Icon icon) {
			this.icon = icon;
		}

		String label(UiLanguage lang) {
			return switch (this) {
				case IME -> "IME";
				case APPEARANCE -> I18n.tr(lang, "Внешний вид", "Appearance", "外観", "外观", "외관");
				case SYSTEM -> I18n.tr(lang, "Система и мод", "System & Mod", "システムとMod", "系统与模组", "시스템 및 모드");
				case ABOUT -> I18n.tr(lang, "О моде", "About", "情報", "关于", "정보");
			};
		}
	}

	private enum DragMode {
		NONE,
		MOVE,
		SLIDER_BLUR,
		SLIDER_OPACITY,
		RESIZE_L,
		RESIZE_R,
		RESIZE_T,
		RESIZE_B,
		RESIZE_TL,
		RESIZE_TR,
		RESIZE_BL,
		RESIZE_BR
	}

	private final Screen parent;
	private final ModConfig config;
	private Tab activeTab = Tab.IME;
	private boolean listeningForKey;
	private long suppressMenuCloseUntilNanos;

	private int winX;
	private int winY;
	private int winW;
	private int winH;
	private boolean positioned;

	private DragMode dragMode = DragMode.NONE;
	private double dragStartMouseX;
	private double dragStartMouseY;
	private int dragStartX;
	private int dragStartY;
	private int dragStartW;
	private int dragStartH;

	private int blurSliderTrackX;
	private int blurSliderTrackY;
	private int blurSliderTrackW;
	private int blurSliderMinusX;
	private int blurSliderPlusX;
	private boolean blurSliderVisible;

	private int sliderTrackX;
	private int sliderTrackY;
	private int sliderTrackW;
	private int sliderMinusX;
	private int sliderPlusX;
	private boolean sliderVisible;

	private int bodyClipTop;
	private int bodyClipBottom;

	private float scrollOffset;
	private float maxScroll;
	private float animOpen;
	private float animTabIndex;
	private float animSidebarExpand;
	private float animIme;
	private float animBlur;
	private float animBlurStrength;
	private float animOpacity;
	private long lastFrameNanos;
	private boolean configDirty;

	private final int[] pillWidthsBuf = new int[8];
	private UiLanguage cachedLabelLang;
	private String[] cachedThemeLabels;
	private String[] cachedCandLayoutLabels;
	private String[] cachedMemoryLabels;

	private int cachedBlurVal = -1;
	private String cachedBlurText = "50%";
	private int cachedOpacityVal = -1;
	private String cachedOpacityText = "42%";
	private int cachedBindCode = -2;
	private boolean cachedBindMouse;
	private String cachedBindName = "Delete";
	private boolean bodyControlHovered;

	public IMESupportScreen(Screen parent, ModConfig config) {
		super(Component.literal("IME Support"));
		this.parent = parent;
		this.config = config;
		this.animOpen = 0f;
		this.animTabIndex = 0f;
		this.animSidebarExpand = config.getWindowWidth() >= COMPACT_THRESHOLD ? 1f : 0f;
		this.animIme = config.isImeEnabled() ? 1f : 0f;
		this.animBlur = config.isBackdropBlur() ? 1f : 0f;
		this.animBlurStrength = config.getBlurStrength() / 100f;
		this.animOpacity = config.getBackdropOpacity() / 100f;
		this.lastFrameNanos = System.nanoTime();
	}

	public static boolean isBackdropBlurActive() {
		return backdropBlurActive;
	}

	public static int getBackdropBlurStrength() {
		return backdropBlurStrength;
	}

	public boolean isListeningForKey() {
		return this.listeningForKey;
	}

	@Override
	protected void init() {
		UiResourceManager.acquire(this.minecraft);
		ensureDiagonalCursors();
		backdropBlurStrength = this.config.getBlurStrength();
		backdropBlurActive = this.config.isBackdropBlur() && backdropBlurStrength > 0;
		ImeManager.setSuspendedForMenu(true);
		this.suppressMenuCloseUntilNanos = System.nanoTime() + 250_000_000L;

		int maxW = Math.max(200, this.width - 16);
		int maxH = Math.max(160, this.height - 16);
		int minW = Math.min(ModConfig.MIN_WINDOW_WIDTH, maxW);
		int minH = Math.min(ModConfig.MIN_WINDOW_HEIGHT, maxH);

		if (!this.positioned) {
			this.winW = clamp(this.config.getWindowWidth(), minW, maxW);
			this.winH = clamp(this.config.getWindowHeight(), minH, maxH);
			int maxX = Math.max(8, this.width - this.winW - 8);
			int maxY = Math.max(8, this.height - this.winH - 8);
			if (this.config.hasCustomWindowPos()) {
				this.winX = clamp(this.config.getWindowX(), 8, maxX);
				this.winY = clamp(this.config.getWindowY(), 8, maxY);
			} else {
				this.winX = (this.width - this.winW) / 2;
				this.winY = (this.height - this.winH) / 2;
			}
			this.animSidebarExpand = this.winW >= COMPACT_THRESHOLD ? 1f : 0f;
			this.positioned = true;
		} else {
			this.winW = clamp(this.winW, minW, maxW);
			this.winH = clamp(this.winH, minH, maxH);
			this.winX = clamp(this.winX, 8, Math.max(8, this.width - this.winW - 8));
			this.winY = clamp(this.winY, 8, Math.max(8, this.height - this.winH - 8));
		}
	}

	@Override
	public boolean isPauseScreen() {
		return true;
	}

	@Override
	public void renderBackground(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
		// Backdrop blur & 1%-precision dim are handled cleanly in render()
	}

	@Override
	public void onClose() {
		this.minecraft.setScreen(this.parent);
	}

	@Override
	public void removed() {
		backdropBlurActive = false;
		this.listeningForKey = false;
		ImeManager.setSuspendedForMenu(false);
		FastBackdropBlur.close();
		if (this.configDirty) {
			this.config.saveToDisk();
			this.configDirty = false;
		}
		IMESupportClient.onMenuClosed(this.minecraft, this.config);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		if (!UiResourceManager.isAtlasLoaded()) {
			UiResourceManager.acquire(this.minecraft);
		}

		updateAnimations();
		updateCachedLabels();
		this.bodyControlHovered = false;
		this.blurSliderVisible = false;
		this.sliderVisible = false;

		ThemeMode theme = this.config.getTheme();
		UiLanguage lang = this.config.getLanguage();
		int blurStrength = this.config.getBlurStrength();
		backdropBlurStrength = blurStrength;
		boolean blurEnabled = this.config.isBackdropBlur() && blurStrength > 0;
		backdropBlurActive = blurEnabled;

		if (this.minecraft != null && this.minecraft.level == null) {
			this.renderPanorama(g, partialTick);
		}
		if (blurEnabled) {
			g.blurBeforeThisStratum();
		}
		int dimArgb = scaleAlpha(theme.computeBackdropDim(this.config.getBackdropOpacity()), this.animOpen);
		if ((dimArgb >>> 24) != 0) {
			g.fill(0, 0, this.width, this.height, dimArgb);
		}

		int openLiftY = Math.round((1f - this.animOpen) * 5f);
		int drawWinY = this.winY + openLiftY;

		// Outer window canvas
		UiGpuAtlas.drawRoundedRect(g, this.winX, drawWinY, this.winW, this.winH, 14, scaleAlpha(theme.windowCanvas, this.animOpen));
		UiGpuAtlas.drawRoundedBorder(g, this.winX, drawWinY, this.winW, this.winH, 14, scaleAlpha(theme.hairlineBorder, this.animOpen));

		int sidebarW = computeAnimatedSidebarWidth();
		int stageX = this.winX + sidebarW + OUTER_PAD;
		int stageY = drawWinY + OUTER_PAD;
		int stageW = this.winW - sidebarW - OUTER_PAD * 2;
		int stageH = this.winH - OUTER_PAD * 2;

		renderSidebar(g, theme, lang, sidebarW, drawWinY, mouseX, mouseY);

		// Right stage panel
		UiGpuAtlas.drawRoundedRect(g, stageX, stageY, stageW, stageH, 12, scaleAlpha(theme.stageSurface, this.animOpen));
		UiGpuAtlas.drawRoundedBorder(g, stageX, stageY, stageW, stageH, 12, scaleAlpha(theme.hairlineBorder, this.animOpen));

		renderStageTopBar(g, theme, lang, stageX, stageY, stageW, mouseX, mouseY);

		int bodyX = stageX + 12;
		int bodyY = stageY + STAGE_TOP_H + 4;
		int bodyW = stageW - 24;
		int bodyH = Math.max(0, stageH - STAGE_TOP_H - 10);
		this.bodyClipTop = bodyY;
		this.bodyClipBottom = bodyY + bodyH;

		if (bodyW > 20 && bodyH > 12) {
			boolean mouseInBody = isInside(mouseX, mouseY, stageX + 2, bodyY, stageW - 4, bodyH);
			int effectiveMouseX = mouseInBody ? mouseX : -10000;
			int effectiveMouseY = mouseInBody ? mouseY : -10000;

			g.enableScissor(stageX + 2, bodyY, stageX + stageW - 2, bodyY + bodyH);
			int contentHeight = renderStageBody(g, theme, lang, bodyX, bodyY - Math.round(this.scrollOffset), bodyW, bodyH, effectiveMouseX, effectiveMouseY);
			g.disableScissor();

			this.maxScroll = Math.max(0f, contentHeight - bodyH);
			if (this.scrollOffset > this.maxScroll) {
				this.scrollOffset = this.maxScroll;
			}
			if (this.maxScroll > 1f) {
				float ratio = (float) bodyH / contentHeight;
				int thumbH = Math.max(18, Math.round(bodyH * ratio));
				int thumbY = bodyY + Math.round((this.scrollOffset / this.maxScroll) * (bodyH - thumbH));
				UiGpuAtlas.drawPill(g, stageX + stageW - 5, thumbY, 2, thumbH, theme.strongBorder);
			}
		}

		boolean cornerHovered = hitTestDrag(mouseX, mouseY) == DragMode.RESIZE_BR || this.dragMode == DragMode.RESIZE_BR;
		int gripColor = cornerHovered ? theme.textSecondary : theme.textMuted;
		UiGpuAtlas.drawIcon(g, UiGpuAtlas.Icon.RESIZE, this.winX + this.winW - 12, drawWinY + this.winH - 12, 8, gripColor);

		applyCursor(g, mouseX, mouseY, sidebarW, stageX, stageY, stageW);
	}

	private void renderSidebar(GuiGraphics g, ThemeMode theme, UiLanguage lang, int sidebarW, int drawWinY, int mouseX, int mouseY) {
		int leftX = this.winX + OUTER_PAD;
		int topY = drawWinY + OUTER_PAD + 4;
		int navW = Math.max(20, sidebarW - OUTER_PAD);
		float expand = this.animSidebarExpand;
		float textFade = clamp01((expand - 0.30f) / 0.70f);

		g.enableScissor(leftX, topY - 2, leftX + navW, topY + 18);
		int imeW = textWidthBold("IME");
		int compactImeX = leftX + (navW - imeW) / 2;
		int expandedImeX = leftX + 6;
		int imeX = Math.round(compactImeX + (expandedImeX - compactImeX) * expand);
		drawBold(g, "IME", imeX, topY + 2, theme.textPrimary);
		if (textFade > 0.04f) {
			drawBold(g, " Support", imeX + imeW, topY + 2, scaleAlpha(theme.textPrimary, textFade));
		}
		g.disableScissor();

		int navStartY = topY + 25;
		int itemH = 22;
		int itemStep = 25;

		for (int i = 0; i < TABS.length; i++) {
			int itemY = navStartY + i * itemStep;
			if (TABS[i] != this.activeTab && isInside(mouseX, mouseY, leftX, itemY, navW, itemH)) {
				UiGpuAtlas.drawRoundedRect(g, leftX, itemY, navW, itemH, 7, theme.hoverSurface);
			}
		}

		if (this.activeTab != null) {
			int activePillY = navStartY + Math.round(this.animTabIndex * itemStep);
			UiGpuAtlas.drawRoundedRect(g, leftX, activePillY, navW, itemH, 7, theme.activePill);
		}

		g.enableScissor(leftX, navStartY, leftX + navW, navStartY + TABS.length * itemStep);
		for (int i = 0; i < TABS.length; i++) {
			Tab tab = TABS[i];
			int itemY = navStartY + i * itemStep;
			boolean active = tab == this.activeTab;
			boolean hovered = isInside(mouseX, mouseY, leftX, itemY, navW, itemH);
			int fg = active ? theme.activePillText : (hovered ? theme.textPrimary : theme.textSecondary);

			int compactIconX = leftX + (navW - 11) / 2;
			int expandedIconX = leftX + 7;
			int iconX = Math.round(compactIconX + (expandedIconX - compactIconX) * expand);
			UiGpuAtlas.drawIcon(g, tab.icon, iconX, itemY + 5, 11, fg);

			if (textFade > 0.04f && navW > 36) {
				drawClippedBold(g, tab.label(lang), iconX + 16, itemY + 7, Math.max(8, navW - (iconX - leftX) - 20), scaleAlpha(fg, textFade));
			}
		}
		g.disableScissor();
	}

	private void renderStageTopBar(GuiGraphics g, ThemeMode theme, UiLanguage lang, int stageX, int stageY, int stageW, int mouseX, int mouseY) {
		int padX = 12;
		if (this.activeTab != null) {
			drawBold(g, this.activeTab.label(lang), stageX + padX, stageY + 10, theme.textPrimary);
		} else {
			drawBold(g, "IME Support", stageX + padX, stageY + 10, theme.textMuted);
		}

		// Top-right circular X button deselects active section
		if (this.activeTab != null) {
			int btnSize = 18;
			int btnY = stageY + 5;
			int closeX = stageX + stageW - 10 - btnSize;
			boolean closeHov = isInside(mouseX, mouseY, closeX, btnY, btnSize, btnSize);
			UiGpuAtlas.drawCircle(g, closeX, btnY, btnSize, closeHov ? theme.hoverSurface : theme.cardSurface);
			UiGpuAtlas.drawIcon(g, UiGpuAtlas.Icon.CLOSE, closeX + 4, btnY + 4, 10, closeHov ? theme.textPrimary : theme.textSecondary);
		}

		UiGpuAtlas.drawHairline(g, stageX + 10, stageY + STAGE_TOP_H, stageW - 20, 1, theme.hairlineBorder);
	}

	private int renderStageBody(
			GuiGraphics g, ThemeMode theme, UiLanguage lang,
			int x, int startY, int w, int viewportH, int mouseX, int mouseY
	) {
		if (this.activeTab == null) {
			int centerX = x + w / 2;
			int centerY = startY + Math.max(24, viewportH / 2 - 14);
			drawCenteredBold(g, "IME Support", centerX, centerY, theme.textPrimary);
			drawCenteredBold(
					g,
					I18n.tr(lang, "Выберите раздел слева", "Select a section on the left", "左のメニューから項目を選択", "请从左侧选择分类", "왼쪽에서 항목을 선택하세요"),
					centerX, centerY + 15, theme.textMuted
			);
			return viewportH;
		}

		int y = startY + 4;

		switch (this.activeTab) {
			case IME -> {
				y = drawToggleRow(
						g, theme, x, y, w, false,
						I18n.tr(lang, "Включить IME", "Enable IME", "IMEを有効にする", "启用 IME", "IME 활성화"),
						this.animIme, mouseX, mouseY
				);
				y = drawSegmentedRow(
						g, theme, x, y, w, true,
						I18n.tr(lang, "Вид кандидатов", "Candidate Layout", "変換候補の表示", "候选框布局", "후보창 배열"),
						this.cachedCandLayoutLabels, this.config.getCandidateLayout().ordinal(), mouseX, mouseY
				);
			}
			case APPEARANCE -> {
				y = drawSegmentedRow(
						g, theme, x, y, w, false,
						I18n.tr(lang, "Тема", "Theme", "テーマ", "主题", "테마"),
						this.cachedThemeLabels, this.config.getTheme().ordinal(), mouseX, mouseY
				);
				y = drawWrappedSegmentedRow(
						g, theme, x, y, w, true,
						I18n.tr(lang, "Язык", "Language", "言語", "语言", "언어"),
						LANG_LABELS, this.config.getLanguage().ordinal(), mouseX, mouseY
				);
				y = drawToggleRow(
						g, theme, x, y, w, true,
						I18n.tr(lang, "Размытие фона", "Backdrop Blur", "背景のぼかし", "背景模糊", "배경 흐림"),
						this.animBlur, mouseX, mouseY
				);
				y = drawBlurStrengthSliderRow(g, theme, lang, x, y, w, mouseX, mouseY);
				y = drawOpacitySliderRow(g, theme, lang, x, y, w, mouseX, mouseY);
				y = drawActionButtonRow(
						g, theme, x, y, w, true,
						I18n.tr(lang, "Позиция и размер меню", "Menu Position & Size", "メニューの位置とサイズ", "菜单位置与大小", "메뉴 위치 및 크기"),
						I18n.tr(lang, "Сбросить", "Reset", "リセット", "重置", "초기화"),
						mouseX, mouseY
				);
			}
			case SYSTEM -> {
				String keyLabel = this.listeningForKey
						? I18n.tr(lang, "Нажмите клавишу / мышь...", "Press key / mouse...", "キー / マウスを入力...", "请按下按键或鼠标...", "키 / 마우스 입력...")
						: this.cachedBindName;
				y = drawKeybindRow(
						g, theme, x, y, w, false,
						I18n.tr(lang, "Клавиша меню", "Menu Hotkey", "メニューキー", "菜单快捷键", "메뉴 단축키"),
						keyLabel, this.listeningForKey, mouseX, mouseY
				);
				y = drawSegmentedRow(
						g, theme, x, y, w, true,
						I18n.tr(lang, "Режим памяти", "Memory Mode", "メモリモード", "内存模式", "메모리 모드"),
						this.cachedMemoryLabels, this.config.getMemoryMode().ordinal(), mouseX, mouseY
				);
				y = drawSimpleInfoRow(
						g, theme, x, y, w, true,
						I18n.tr(lang, "Платформа", "Platform", "プラットフォーム", "系统平台", "플랫폼"),
						PlatformDetector.getExactOsDisplay()
				);
			}
			case ABOUT -> {
				y = drawSimpleInfoRow(g, theme, x, y, w, false, I18n.tr(lang, "Версия", "Version", "バージョン", "版本", "버전"), MOD_VERSION);
				y = drawSimpleInfoRow(g, theme, x, y, w, true, I18n.tr(lang, "Автор", "Author", "作者", "作者", "제작자"), "mrp1geonn");
				y = drawSimpleInfoRow(g, theme, x, y, w, true, I18n.tr(lang, "Лицензия", "License", "ライセンス", "许可证", "라이선스"), "LGPL-3.0-only");
				y = drawSimpleInfoRow(g, theme, x, y, w, true, I18n.tr(lang, "Дата последнего изменения", "Last Modified", "最終更新日", "最后修改日期", "마지막 수정일"), "17.12.2026");
				y += 14;
				y = drawWrappedNoteRow(g, theme, x, y, w, true, I18n.aboutFunFact(lang));
				y = drawWrappedNoteRow(g, theme, x, y, w, false, I18n.aboutAuthorNote(lang));
				y = drawWrappedNoteRow(g, theme, x, y, w, false, I18n.aboutMercyNote(lang));
				String disclaimer = I18n.translationDisclaimer(lang);
				if (!disclaimer.isEmpty()) {
					y = drawWrappedNoteRow(g, theme, x, y, w, false, disclaimer);
				}
			}
		}

		return (y - startY) + 6;
	}

	private boolean isRowVisible(int y, int rowH) {
		return (y + rowH) >= this.bodyClipTop && y <= this.bodyClipBottom;
	}

	private int drawSimpleInfoRow(GuiGraphics g, ThemeMode theme, int x, int y, int w, boolean divider, String key, String value) {
		int rowH = 28;
		if (!isRowVisible(y, rowH)) {
			return y + rowH;
		}
		if (divider) {
			UiGpuAtlas.drawHairline(g, x, y, w, 1, theme.hairlineBorder);
		}
		int valFullW = textWidthBold(value);
		int maxKeyW = Math.max(40, w - Math.min(valFullW, w / 2) - 12);
		Component keyComp = UiFonts.boldClipped(this.font, key, maxKeyW);
		int keyW = this.font.width(keyComp);
		g.drawString(this.font, keyComp, x, y + 10, theme.textSecondary, false);
		int availValW = Math.max(40, w - keyW - 12);
		Component valComp = UiFonts.boldClipped(this.font, value, availValW);
		int vw = this.font.width(valComp);
		g.drawString(this.font, valComp, x + w - vw, y + 10, theme.textPrimary, false);
		return y + rowH;
	}

	private int drawWrappedNoteRow(GuiGraphics g, ThemeMode theme, int x, int y, int w, boolean divider, String note) {
		List<FormattedCharSequence> lines = this.font.split(UiFonts.bold(note), Math.max(40, w));
		int lineStep = 12;
		int rowH = 10 + lines.size() * lineStep + 4;
		if (!isRowVisible(y, rowH)) {
			return y + rowH;
		}
		if (divider) {
			UiGpuAtlas.drawHairline(g, x, y, w, 1, theme.hairlineBorder);
		}
		int ty = y + 9;
		for (FormattedCharSequence line : lines) {
			g.drawString(this.font, line, x, ty, theme.textMuted, false);
			ty += lineStep;
		}
		return y + rowH;
	}

	private int drawToggleRow(
			GuiGraphics g, ThemeMode theme, int x, int y, int w, boolean divider,
			String title, float anim, int mouseX, int mouseY
	) {
		int rowH = 28;
		if (!isRowVisible(y, rowH)) {
			return y + rowH;
		}
		if (divider) {
			UiGpuAtlas.drawHairline(g, x, y, w, 1, theme.hairlineBorder);
		}

		int trackW = 28;
		int trackH = 14;
		int trackX = x + w - trackW;
		int trackY = y + (rowH - trackH) / 2;

		int textMaxW = Math.max(40, trackX - x - 10);
		drawClippedBold(g, title, x, y + 10, textMaxW, theme.textPrimary);

		boolean rowHovered = isInside(mouseX, mouseY, x, y, w, rowH);
		if (rowHovered) {
			this.bodyControlHovered = true;
		}
		int trackColor = lerpArgb(theme.toggleTrackOff, theme.toggleTrackOn, anim);
		if (rowHovered && anim < 0.5f) {
			trackColor = theme.hoverSurface;
		}
		UiGpuAtlas.drawPill(g, trackX, trackY, trackW, trackH, trackColor);

		int knobSize = 10;
		int knobX = trackX + 2 + Math.round(anim * (trackW - knobSize - 4));
		int knobY = trackY + 2;
		int knobColor = lerpArgb(theme.toggleKnobOff, theme.toggleKnobOn, anim);
		UiGpuAtlas.drawCircle(g, knobX, knobY, knobSize, knobColor);

		return y + rowH;
	}

	private int drawActionButtonRow(
			GuiGraphics g, ThemeMode theme, int x, int y, int w, boolean divider,
			String title, String buttonLabel, int mouseX, int mouseY
	) {
		int rowH = 28;
		if (!isRowVisible(y, rowH)) {
			return y + rowH;
		}
		if (divider) {
			UiGpuAtlas.drawHairline(g, x, y, w, 1, theme.hairlineBorder);
		}

		int pillW = Math.max(48, textWidthBold(buttonLabel) + 16);
		int pillH = 17;
		int pillX = x + w - pillW;
		int pillY = y + (rowH - pillH) / 2;

		int textMaxW = Math.max(40, pillX - x - 10);
		drawClippedBold(g, title, x, y + 10, textMaxW, theme.textPrimary);

		boolean hovered = isInside(mouseX, mouseY, pillX, pillY, pillW, pillH);
		if (hovered) {
			this.bodyControlHovered = true;
		}
		int bg = hovered ? theme.hoverSurface : theme.cardSurface;
		int fg = hovered ? theme.textPrimary : theme.textSecondary;
		UiGpuAtlas.drawPill(g, pillX, pillY, pillW, pillH, bg);
		drawCenteredBold(g, buttonLabel, pillX + pillW / 2, pillY + 4, fg);

		return y + rowH;
	}

	private int drawKeybindRow(
			GuiGraphics g, ThemeMode theme, int x, int y, int w, boolean divider,
			String title, String keyLabel, boolean activeCapture, int mouseX, int mouseY
	) {
		int rowH = 28;
		if (!isRowVisible(y, rowH)) {
			return y + rowH;
		}
		if (divider) {
			UiGpuAtlas.drawHairline(g, x, y, w, 1, theme.hairlineBorder);
		}

		int pillW = Math.max(46, textWidthBold(keyLabel) + 16);
		int pillH = 17;
		int pillX = x + w - pillW;
		int pillY = y + (rowH - pillH) / 2;

		int textMaxW = Math.max(40, pillX - x - 10);
		drawClippedBold(g, title, x, y + 10, textMaxW, theme.textPrimary);

		boolean hovered = isInside(mouseX, mouseY, x, y, w, rowH);
		if (hovered) {
			this.bodyControlHovered = true;
		}
		int bg = activeCapture ? theme.activePill : (hovered ? theme.hoverSurface : theme.cardSurface);
		int fg = activeCapture ? theme.activePillText : (hovered ? theme.textPrimary : theme.textSecondary);
		UiGpuAtlas.drawPill(g, pillX, pillY, pillW, pillH, bg);
		drawCenteredBold(g, keyLabel, pillX + pillW / 2, pillY + 4, fg);

		return y + rowH;
	}

	private int drawBlurStrengthSliderRow(
			GuiGraphics g, ThemeMode theme, UiLanguage lang, int x, int y, int w, int mouseX, int mouseY
	) {
		int rowH = 42;
		if (!isRowVisible(y, rowH)) {
			return y + rowH;
		}
		UiGpuAtlas.drawHairline(g, x, y, w, 1, theme.hairlineBorder);

		String title = I18n.tr(lang, "Сила размытия", "Blur Strength", "ぼかしの強さ", "模糊强度", "흐림 강도");

		int pctW = textWidthBold("100%") + 10;
		int textMaxW = Math.max(40, w - pctW - 10);
		drawClippedBold(g, title, x, y + 6, textMaxW, theme.textPrimary);

		int pctX = x + w - pctW;
		UiGpuAtlas.drawPill(g, pctX, y + 5, pctW, 14, theme.cardSurface);
		drawCenteredBold(g, this.cachedBlurText, pctX + pctW / 2, y + 8, theme.textPrimary);

		int ctrlY = y + 23;
		int btnSize = 14;
		int minusX = x;
		int plusX = x + w - btnSize;
		int trackX = minusX + btnSize + 7;
		int trackW = Math.max(40, plusX - trackX - 7);
		int trackH = 4;
		int trackY = ctrlY + (btnSize - trackH) / 2;

		this.blurSliderMinusX = minusX;
		this.blurSliderPlusX = plusX;
		this.blurSliderTrackX = trackX;
		this.blurSliderTrackY = ctrlY;
		this.blurSliderTrackW = trackW;
		this.blurSliderVisible = (ctrlY + btnSize) >= this.bodyClipTop && ctrlY <= this.bodyClipBottom;

		boolean minusHov = isInside(mouseX, mouseY, minusX, ctrlY, btnSize, btnSize);
		boolean plusHov = isInside(mouseX, mouseY, plusX, ctrlY, btnSize, btnSize);
		boolean trackHov = isInside(mouseX, mouseY, trackX, ctrlY, trackW, btnSize);
		if (minusHov || plusHov || trackHov) {
			this.bodyControlHovered = true;
		}

		UiGpuAtlas.drawCircle(g, minusX, ctrlY, btnSize, minusHov ? theme.hoverSurface : theme.cardSurface);
		drawCenteredBold(g, "-", minusX + btnSize / 2, ctrlY + 3, minusHov ? theme.textPrimary : theme.textSecondary);

		UiGpuAtlas.drawCircle(g, plusX, ctrlY, btnSize, plusHov ? theme.hoverSurface : theme.cardSurface);
		drawCenteredBold(g, "+", plusX + btnSize / 2, ctrlY + 3, plusHov ? theme.textPrimary : theme.textSecondary);

		UiGpuAtlas.drawPill(g, trackX, trackY, trackW, trackH, theme.toggleTrackOff);

		int strength = this.config.getBlurStrength();
		int thumbSize = 10;
		float displayRatio = this.dragMode == DragMode.SLIDER_BLUR ? (strength / 100f) : this.animBlurStrength;
		int thumbOffset = Math.round((trackW - thumbSize) * displayRatio);
		if (strength > 0 || displayRatio > 0.005f) {
			int fillW = thumbOffset + thumbSize / 2;
			if (fillW >= 4) {
				UiGpuAtlas.drawPill(g, trackX, trackY, fillW, trackH, theme.toggleTrackOn);
			} else {
				UiGpuAtlas.drawCircle(g, trackX, trackY, trackH, theme.toggleTrackOn);
			}
		}

		int thumbX = trackX + thumbOffset;
		int thumbY = ctrlY + (btnSize - thumbSize) / 2;
		UiGpuAtlas.drawCircle(g, thumbX, thumbY, thumbSize, theme.textPrimary);

		return y + rowH;
	}

	private int drawOpacitySliderRow(
			GuiGraphics g, ThemeMode theme, UiLanguage lang, int x, int y, int w, int mouseX, int mouseY
	) {
		int rowH = 42;
		if (!isRowVisible(y, rowH)) {
			return y + rowH;
		}
		UiGpuAtlas.drawHairline(g, x, y, w, 1, theme.hairlineBorder);

		String title = I18n.tr(lang, "Непрозрачность фона", "Backdrop Opacity", "背景の不透明度", "背景不透明度", "배경 불투명도");

		int pctW = textWidthBold("100%") + 10;
		int textMaxW = Math.max(40, w - pctW - 10);
		drawClippedBold(g, title, x, y + 6, textMaxW, theme.textPrimary);

		int pctX = x + w - pctW;
		UiGpuAtlas.drawPill(g, pctX, y + 5, pctW, 14, theme.cardSurface);
		drawCenteredBold(g, this.cachedOpacityText, pctX + pctW / 2, y + 8, theme.textPrimary);

		int ctrlY = y + 23;
		int btnSize = 14;
		int minusX = x;
		int plusX = x + w - btnSize;
		int trackX = minusX + btnSize + 7;
		int trackW = Math.max(40, plusX - trackX - 7);
		int trackH = 4;
		int trackY = ctrlY + (btnSize - trackH) / 2;

		this.sliderMinusX = minusX;
		this.sliderPlusX = plusX;
		this.sliderTrackX = trackX;
		this.sliderTrackY = ctrlY;
		this.sliderTrackW = trackW;
		this.sliderVisible = (ctrlY + btnSize) >= this.bodyClipTop && ctrlY <= this.bodyClipBottom;

		boolean minusHov = isInside(mouseX, mouseY, minusX, ctrlY, btnSize, btnSize);
		boolean plusHov = isInside(mouseX, mouseY, plusX, ctrlY, btnSize, btnSize);
		boolean trackHov = isInside(mouseX, mouseY, trackX, ctrlY, trackW, btnSize);
		if (minusHov || plusHov || trackHov) {
			this.bodyControlHovered = true;
		}

		UiGpuAtlas.drawCircle(g, minusX, ctrlY, btnSize, minusHov ? theme.hoverSurface : theme.cardSurface);
		drawCenteredBold(g, "-", minusX + btnSize / 2, ctrlY + 3, minusHov ? theme.textPrimary : theme.textSecondary);

		UiGpuAtlas.drawCircle(g, plusX, ctrlY, btnSize, plusHov ? theme.hoverSurface : theme.cardSurface);
		drawCenteredBold(g, "+", plusX + btnSize / 2, ctrlY + 3, plusHov ? theme.textPrimary : theme.textSecondary);

		UiGpuAtlas.drawPill(g, trackX, trackY, trackW, trackH, theme.toggleTrackOff);

		int opacity = this.config.getBackdropOpacity();
		int thumbSize = 10;
		float displayRatio = this.dragMode == DragMode.SLIDER_OPACITY ? (opacity / 100f) : this.animOpacity;
		int thumbOffset = Math.round((trackW - thumbSize) * displayRatio);
		if (opacity > 0 || displayRatio > 0.005f) {
			int fillW = thumbOffset + thumbSize / 2;
			if (fillW >= 4) {
				UiGpuAtlas.drawPill(g, trackX, trackY, fillW, trackH, theme.toggleTrackOn);
			} else {
				UiGpuAtlas.drawCircle(g, trackX, trackY, trackH, theme.toggleTrackOn);
			}
		}

		int thumbX = trackX + thumbOffset;
		int thumbY = ctrlY + (btnSize - thumbSize) / 2;
		UiGpuAtlas.drawCircle(g, thumbX, thumbY, thumbSize, theme.textPrimary);

		return y + rowH;
	}

	private int drawSegmentedRow(
			GuiGraphics g, ThemeMode theme, int x, int y, int w, boolean divider,
			String title, String[] labels, int activeIndex,
			int mouseX, int mouseY
	) {
		int count = labels.length;
		int totalPillsW = 0;
		for (int i = 0; i < count; i++) {
			int pw = textWidthBold(labels[i]) + 12;
			this.pillWidthsBuf[i] = pw;
			totalPillsW += pw + (i > 0 ? 4 : 0);
		}

		int titleMinSpace = Math.max(80, textWidthBold(title) + 12);
		boolean stacked = (w - totalPillsW) < titleMinSpace;
		int rowH = stacked ? 44 : 28;
		if (!isRowVisible(y, rowH)) {
			return y + rowH;
		}
		if (divider) {
			UiGpuAtlas.drawHairline(g, x, y, w, 1, theme.hairlineBorder);
		}

		int textMaxW = stacked ? w : Math.max(40, w - totalPillsW - 10);
		drawClippedBold(g, title, x, stacked ? (y + 7) : (y + 10), textMaxW, theme.textPrimary);

		int pillH = 16;
		int px = stacked ? x : (x + w - totalPillsW);
		int py = stacked ? (y + 22) : (y + (rowH - pillH) / 2);

		for (int i = 0; i < count; i++) {
			int pw = this.pillWidthsBuf[i];
			boolean active = i == activeIndex;
			boolean hovered = isInside(mouseX, mouseY, px, py, pw, pillH);
			if (hovered) {
				this.bodyControlHovered = true;
			}
			int bg = active ? theme.activePill : (hovered ? theme.hoverSurface : theme.cardSurface);
			int fg = active ? theme.activePillText : (hovered ? theme.textPrimary : theme.textSecondary);
			UiGpuAtlas.drawPill(g, px, py, pw, pillH, bg);
			drawCenteredBold(g, labels[i], px + pw / 2, py + 4, fg);
			px += pw + 4;
		}

		return y + rowH;
	}

	private int drawWrappedSegmentedRow(
			GuiGraphics g, ThemeMode theme, int x, int y, int w, boolean divider,
			String title, String[] labels, int activeIndex, int mouseX, int mouseY
	) {
		int count = labels.length;
		int pillH = 16;
		int gapX = 4;
		int gapY = 4;
		int rows = 1;
		int curW = 0;
		for (int i = 0; i < count; i++) {
			int pw = textWidthBold(labels[i]) + 12;
			this.pillWidthsBuf[i] = pw;
			if (curW > 0 && curW + gapX + pw > w) {
				rows++;
				curW = pw;
			} else {
				curW += (curW > 0 ? gapX : 0) + pw;
			}
		}

		int rowH = 22 + rows * pillH + (rows - 1) * gapY + 6;
		if (!isRowVisible(y, rowH)) {
			return y + rowH;
		}
		if (divider) {
			UiGpuAtlas.drawHairline(g, x, y, w, 1, theme.hairlineBorder);
		}
		drawClippedBold(g, title, x, y + 7, w, theme.textPrimary);

		int px = x;
		int py = y + 21;
		for (int i = 0; i < count; i++) {
			int pw = this.pillWidthsBuf[i];
			if (px > x && (px - x) + pw > w) {
				px = x;
				py += pillH + gapY;
			}
			boolean active = i == activeIndex;
			boolean hovered = isInside(mouseX, mouseY, px, py, pw, pillH);
			if (hovered) {
				this.bodyControlHovered = true;
			}
			int bg = active ? theme.activePill : (hovered ? theme.hoverSurface : theme.cardSurface);
			int fg = active ? theme.activePillText : (hovered ? theme.textPrimary : theme.textSecondary);
			UiGpuAtlas.drawPill(g, px, py, pw, pillH, bg);
			drawCenteredBold(g, labels[i], px + pw / 2, py + 4, fg);
			px += pw + gapX;
		}
		return y + rowH;
	}

	private void drawBold(GuiGraphics g, String text, int x, int y, int color) {
		g.drawString(this.font, UiFonts.bold(text), x, y, color, false);
	}

	private void drawCenteredBold(GuiGraphics g, String text, int centerX, int y, int color) {
		Component c = UiFonts.bold(text);
		g.drawString(this.font, c, centerX - this.font.width(c) / 2, y, color, false);
	}

	private int textWidthBold(String text) {
		return this.font.width(UiFonts.bold(text));
	}

	private void drawClippedBold(GuiGraphics g, String text, int x, int y, int maxWidth, int color) {
		if (maxWidth <= 8) {
			return;
		}
		g.drawString(this.font, UiFonts.boldClipped(this.font, text, maxWidth), x, y, color, false);
	}

	// --- Input Handling ---

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
		int btn = event.button();
		if (this.listeningForKey && KeyNames.isAllowedMouseButton(btn)) {
			this.listeningForKey = false;
			this.config.setMenuBind(btn, true);
			IMESupportClient.setMenuBind(btn, true);
			this.suppressMenuCloseUntilNanos = System.nanoTime() + 250_000_000L;
			saveImmediate();
			return true;
		}

		boolean wasListening = this.listeningForKey;
		this.listeningForKey = false;

		if (btn != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
			return wasListening || super.mouseClicked(event, isDoubleClick);
		}

		double mx = event.x();
		double my = event.y();

		DragMode edge = hitTestDrag(mx, my);
		if (edge != DragMode.NONE && edge != DragMode.MOVE) {
			beginDrag(edge, mx, my);
			return true;
		}

		int sidebarW = computeAnimatedSidebarWidth();
		int stageX = this.winX + sidebarW + OUTER_PAD;
		int stageY = this.winY + OUTER_PAD;
		int stageW = this.winW - sidebarW - OUTER_PAD * 2;
		int stageH = this.winH - OUTER_PAD * 2;

		int leftX = this.winX + OUTER_PAD;
		int navY = this.winY + OUTER_PAD + 29;
		int navW = Math.max(20, sidebarW - OUTER_PAD);
		for (int i = 0; i < TABS.length; i++) {
			Tab tab = TABS[i];
			if (isInside(mx, my, leftX, navY, navW, 22)) {
				if (this.activeTab != tab) {
					if (this.activeTab == null) {
						this.animTabIndex = i;
					}
					this.activeTab = tab;
					this.scrollOffset = 0f;
				}
				return true;
			}
			navY += 25;
		}

		if (this.activeTab != null) {
			int btnSize = 18;
			int btnY = stageY + 5;
			int closeX = stageX + stageW - 10 - btnSize;
			if (isInside(mx, my, closeX, btnY, btnSize, btnSize)) {
				this.activeTab = null;
				this.scrollOffset = 0f;
				return true;
			}
		}

		int bodyX = stageX + 12;
		int bodyY = stageY + STAGE_TOP_H + 4;
		int bodyW = stageW - 24;
		int bodyH = Math.max(0, stageH - STAGE_TOP_H - 10);
		if (this.activeTab != null && isInside(mx, my, stageX, bodyY, stageW, bodyH)) {
			if (handleTabClick(bodyX, bodyY - Math.round(this.scrollOffset), bodyW, mx, my, wasListening)) {
				return true;
			}
		}

		boolean inTopBar = mx >= this.winX + EDGE_HIT
				&& mx <= this.winX + this.winW - EDGE_HIT
				&& my >= this.winY + EDGE_HIT
				&& my <= this.winY + OUTER_PAD + TOP_DRAG_H;
		if (inTopBar) {
			beginDrag(DragMode.MOVE, mx, my);
			return true;
		}

		return super.mouseClicked(event, isDoubleClick);
	}

	private boolean handleTabClick(int x, int startY, int w, double mx, double my, boolean wasListening) {
		updateCachedLabels();
		UiLanguage lang = this.config.getLanguage();
		int y = startY + 4;

		switch (this.activeTab) {
			case IME -> {
				if (isInside(mx, my, x, y, w, 28)) {
					this.config.setImeEnabled(!this.config.isImeEnabled());
					saveAndSyncIme();
					return true;
				}
				y += 28;

				String layTitle = I18n.tr(lang, "Вид кандидатов", "Candidate Layout", "変換候補の表示", "候选框布局", "후보창 배열");
				int layIdx = hitSegmented(x, y, w, layTitle, this.cachedCandLayoutLabels, mx, my);
				if (layIdx >= 0) {
					this.config.setCandidateLayout(CANDIDATE_LAYOUTS[layIdx]);
					saveAndSyncIme();
					return true;
				}
			}
			case APPEARANCE -> {
				String themeTitle = I18n.tr(lang, "Тема", "Theme", "テーマ", "主题", "테마");
				int themeIdx = hitSegmented(x, y, w, themeTitle, this.cachedThemeLabels, mx, my);
				if (themeIdx >= 0) {
					this.config.setTheme(THEMES[themeIdx]);
					saveAndSyncIme();
					return true;
				}
				y += segmentedRowHeight(w, themeTitle, this.cachedThemeLabels);

				int uiLangIdx = hitWrappedSegmented(x, y, w, LANG_LABELS, mx, my);
				if (uiLangIdx >= 0) {
					UiLanguage chosen = UI_LANGUAGES[uiLangIdx];
					this.config.setLanguage(chosen);
					IMESupportClient.setActiveLanguage(chosen, true);
					saveImmediate();
					return true;
				}
				y += wrappedSegmentedRowHeight(w, LANG_LABELS);

				if (isInside(mx, my, x, y, w, 28)) {
					this.config.setBackdropBlur(!this.config.isBackdropBlur());
					backdropBlurActive = this.config.isBackdropBlur() && this.config.getBlurStrength() > 0;
					saveImmediate();
					return true;
				}
				y += 28;

				if (this.blurSliderVisible && isInside(mx, my, x - 2, y, w + 4, 42)) {
					if (isInside(mx, my, this.blurSliderMinusX - 2, this.blurSliderTrackY - 2, 18, 18)) {
						this.config.setBlurStrength(this.config.getBlurStrength() - 1);
						backdropBlurStrength = this.config.getBlurStrength();
						backdropBlurActive = this.config.isBackdropBlur() && backdropBlurStrength > 0;
						saveImmediate();
						return true;
					}
					if (isInside(mx, my, this.blurSliderPlusX - 2, this.blurSliderTrackY - 2, 18, 18)) {
						this.config.setBlurStrength(this.config.getBlurStrength() + 1);
						backdropBlurStrength = this.config.getBlurStrength();
						backdropBlurActive = this.config.isBackdropBlur() && backdropBlurStrength > 0;
						saveImmediate();
						return true;
					}
					if (isInside(mx, my, this.blurSliderTrackX - 2, this.blurSliderTrackY - 3, this.blurSliderTrackW + 4, 20)) {
						updateBlurStrengthFromMouse(mx);
						this.dragMode = DragMode.SLIDER_BLUR;
						return true;
					}
				}
				y += 42;

				if (this.sliderVisible && isInside(mx, my, x - 2, y, w + 4, 42)) {
					if (isInside(mx, my, this.sliderMinusX - 2, this.sliderTrackY - 2, 18, 18)) {
						this.config.setBackdropOpacity(this.config.getBackdropOpacity() - 1);
						saveImmediate();
						return true;
					}
					if (isInside(mx, my, this.sliderPlusX - 2, this.sliderTrackY - 2, 18, 18)) {
						this.config.setBackdropOpacity(this.config.getBackdropOpacity() + 1);
						saveImmediate();
						return true;
					}
					if (isInside(mx, my, this.sliderTrackX - 2, this.sliderTrackY - 3, this.sliderTrackW + 4, 20)) {
						updateOpacityFromMouse(mx);
						this.dragMode = DragMode.SLIDER_OPACITY;
						return true;
					}
				}
				y += 42;

				String resetLabel = I18n.tr(lang, "Сбросить", "Reset", "リセット", "重置", "초기화");
				int pillW = Math.max(48, textWidthBold(resetLabel) + 16);
				int pillH = 17;
				int pillX = x + w - pillW;
				int pillY = y + (28 - pillH) / 2;
				if (isInside(mx, my, pillX, pillY, pillW, pillH)) {
					resetWindowToDefault();
					return true;
				}
			}
			case SYSTEM -> {
				if (isInside(mx, my, x, y, w, 28)) {
					this.listeningForKey = !wasListening;
					return true;
				}
				y += 28;

				String memTitle = I18n.tr(lang, "Режим памяти", "Memory Mode", "メモリモード", "内存模式", "메모리 모드");
				int memIdx = hitSegmented(x, y, w, memTitle, this.cachedMemoryLabels, mx, my);
				if (memIdx >= 0) {
					this.config.setMemoryMode(MEMORY_MODES[memIdx]);
					saveAndSyncIme();
					return true;
				}
			}
			case ABOUT -> {
				return false;
			}
		}
		return false;
	}

	private void resetWindowToDefault() {
		this.config.resetWindowGeometry();
		int maxW = Math.max(200, this.width - 16);
		int maxH = Math.max(160, this.height - 16);
		int minW = Math.min(ModConfig.MIN_WINDOW_WIDTH, maxW);
		int minH = Math.min(ModConfig.MIN_WINDOW_HEIGHT, maxH);
		this.winW = clamp(ModConfig.DEFAULT_WINDOW_WIDTH, minW, maxW);
		this.winH = clamp(ModConfig.DEFAULT_WINDOW_HEIGHT, minH, maxH);
		this.winX = (this.width - this.winW) / 2;
		this.winY = (this.height - this.winH) / 2;
		this.scrollOffset = 0f;
		saveImmediate();
	}

	private void saveAndSyncIme() {
		ImeManager.syncFromConfig(this.config);
		saveImmediate();
	}

	private void saveImmediate() {
		this.config.saveToDisk();
		this.configDirty = false;
	}

	private void updateBlurStrengthFromMouse(double mx) {
		if (this.blurSliderTrackW <= 10) {
			return;
		}
		double span = this.blurSliderTrackW - 10.0;
		double ratio = Math.max(0.0, Math.min(1.0, (mx - (this.blurSliderTrackX + 5.0)) / span));
		int pct = (int) Math.round(ratio * 100.0);
		if (pct != this.config.getBlurStrength()) {
			this.config.setBlurStrength(pct);
			this.animBlurStrength = pct / 100f;
			backdropBlurStrength = pct;
			backdropBlurActive = this.config.isBackdropBlur() && pct > 0;
			this.configDirty = true;
		}
	}

	private void updateOpacityFromMouse(double mx) {
		if (this.sliderTrackW <= 10) {
			return;
		}
		double span = this.sliderTrackW - 10.0;
		double ratio = Math.max(0.0, Math.min(1.0, (mx - (this.sliderTrackX + 5.0)) / span));
		int pct = (int) Math.round(ratio * 100.0);
		if (pct != this.config.getBackdropOpacity()) {
			this.config.setBackdropOpacity(pct);
			this.animOpacity = pct / 100f;
			this.configDirty = true;
		}
	}

	private int segmentedRowHeight(int w, String title, String[] labels) {
		int total = 0;
		for (int i = 0; i < labels.length; i++) {
			total += textWidthBold(labels[i]) + 12 + (i > 0 ? 4 : 0);
		}
		int titleMinSpace = Math.max(80, textWidthBold(title) + 12);
		boolean stacked = (w - total) < titleMinSpace;
		return stacked ? 44 : 28;
	}

	private int hitSegmented(int x, int y, int w, String title, String[] labels, double mx, double my) {
		int count = labels.length;
		int total = 0;
		for (int i = 0; i < count; i++) {
			int pw = textWidthBold(labels[i]) + 12;
			this.pillWidthsBuf[i] = pw;
			total += pw + (i > 0 ? 4 : 0);
		}
		int titleMinSpace = Math.max(80, textWidthBold(title) + 12);
		boolean stacked = (w - total) < titleMinSpace;
		int rowH = stacked ? 44 : 28;
		int pillH = 16;
		int px = stacked ? x : (x + w - total);
		int py = stacked ? (y + 22) : (y + (rowH - pillH) / 2);

		for (int i = 0; i < count; i++) {
			int pw = this.pillWidthsBuf[i];
			if (isInside(mx, my, px, py, pw, pillH)) {
				return i;
			}
			px += pw + 4;
		}
		return -1;
	}

	private int wrappedSegmentedRowHeight(int w, String[] labels) {
		int pillH = 16;
		int gapX = 4;
		int gapY = 4;
		int rows = 1;
		int curW = 0;
		for (String label : labels) {
			int pw = textWidthBold(label) + 12;
			if (curW > 0 && curW + gapX + pw > w) {
				rows++;
				curW = pw;
			} else {
				curW += (curW > 0 ? gapX : 0) + pw;
			}
		}
		return 22 + rows * pillH + (rows - 1) * gapY + 6;
	}

	private int hitWrappedSegmented(int x, int y, int w, String[] labels, double mx, double my) {
		int pillH = 16;
		int gapX = 4;
		int gapY = 4;
		int px = x;
		int py = y + 21;
		for (int i = 0; i < labels.length; i++) {
			int pw = textWidthBold(labels[i]) + 12;
			if (px > x && (px - x) + pw > w) {
				px = x;
				py += pillH + gapY;
			}
			if (isInside(mx, my, px, py, pw, pillH)) {
				return i;
			}
			px += pw + gapX;
		}
		return -1;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (this.dragMode == DragMode.NONE) {
			return super.mouseDragged(event, dragX, dragY);
		}
		if (this.dragMode == DragMode.SLIDER_BLUR) {
			updateBlurStrengthFromMouse(event.x());
			return true;
		}
		if (this.dragMode == DragMode.SLIDER_OPACITY) {
			updateOpacityFromMouse(event.x());
			return true;
		}

		int dx = (int) Math.round(event.x() - this.dragStartMouseX);
		int dy = (int) Math.round(event.y() - this.dragStartMouseY);
		int maxW = Math.max(200, this.width - 16);
		int maxH = Math.max(160, this.height - 16);
		int minW = Math.min(ModConfig.MIN_WINDOW_WIDTH, maxW);
		int minH = Math.min(ModConfig.MIN_WINDOW_HEIGHT, maxH);

		switch (this.dragMode) {
			case MOVE -> {
				this.winX = clamp(this.dragStartX + dx, 8, Math.max(8, this.width - this.winW - 8));
				this.winY = clamp(this.dragStartY + dy, 8, Math.max(8, this.height - this.winH - 8));
			}
			case RESIZE_R -> this.winW = clamp(this.dragStartW + dx, minW, Math.min(maxW, this.width - this.winX - 8));
			case RESIZE_B -> this.winH = clamp(this.dragStartH + dy, minH, Math.min(maxH, this.height - this.winY - 8));
			case RESIZE_L -> resizeLeft(dx, minW);
			case RESIZE_T -> resizeTop(dy, minH);
			case RESIZE_BR -> {
				this.winW = clamp(this.dragStartW + dx, minW, Math.min(maxW, this.width - this.winX - 8));
				this.winH = clamp(this.dragStartH + dy, minH, Math.min(maxH, this.height - this.winY - 8));
			}
			case RESIZE_BL -> {
				resizeLeft(dx, minW);
				this.winH = clamp(this.dragStartH + dy, minH, Math.min(maxH, this.height - this.winY - 8));
			}
			case RESIZE_TR -> {
				this.winW = clamp(this.dragStartW + dx, minW, Math.min(maxW, this.width - this.winX - 8));
				resizeTop(dy, minH);
			}
			case RESIZE_TL -> {
				resizeLeft(dx, minW);
				resizeTop(dy, minH);
			}
			case NONE, SLIDER_BLUR, SLIDER_OPACITY -> {
			}
		}
		return true;
	}

	private void resizeLeft(int dx, int minW) {
		int rightEdge = this.dragStartX + this.dragStartW;
		int maxNewX = Math.max(8, rightEdge - minW);
		int newX = clamp(this.dragStartX + dx, 8, maxNewX);
		this.winX = newX;
		this.winW = rightEdge - newX;
	}

	private void resizeTop(int dy, int minH) {
		int bottomEdge = this.dragStartY + this.dragStartH;
		int maxNewY = Math.max(8, bottomEdge - minH);
		int newY = clamp(this.dragStartY + dy, 8, maxNewY);
		this.winY = newY;
		this.winH = bottomEdge - newY;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (this.dragMode != DragMode.NONE) {
			if (this.dragMode == DragMode.SLIDER_OPACITY || this.dragMode == DragMode.SLIDER_BLUR) {
				if (this.configDirty) {
					saveImmediate();
				}
			} else {
				// Save custom position AND size after BOTH move and resize drags
				this.config.setWindowPos(this.winX, this.winY);
				this.config.setWindowWidth(this.winW);
				this.config.setWindowHeight(this.winH);
				saveImmediate();
			}
			this.dragMode = DragMode.NONE;
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (this.blurSliderVisible
				&& isInside(mouseX, mouseY, this.blurSliderMinusX, this.blurSliderTrackY - 2, (this.blurSliderPlusX + 14) - this.blurSliderMinusX, 18)
				&& mouseY >= this.bodyClipTop && mouseY <= this.bodyClipBottom) {
			int step = scrollY > 0 ? 1 : -1;
			this.config.setBlurStrength(this.config.getBlurStrength() + step);
			backdropBlurStrength = this.config.getBlurStrength();
			backdropBlurActive = this.config.isBackdropBlur() && backdropBlurStrength > 0;
			this.configDirty = true;
			return true;
		}
		if (this.sliderVisible
				&& isInside(mouseX, mouseY, this.sliderMinusX, this.sliderTrackY - 2, (this.sliderPlusX + 14) - this.sliderMinusX, 18)
				&& mouseY >= this.bodyClipTop && mouseY <= this.bodyClipBottom) {
			int step = scrollY > 0 ? 1 : -1;
			this.config.setBackdropOpacity(this.config.getBackdropOpacity() + step);
			this.configDirty = true;
			return true;
		}
		if (this.maxScroll > 0f && isInside(mouseX, mouseY, this.winX, this.winY, this.winW, this.winH)) {
			this.scrollOffset = Math.max(0f, Math.min(this.maxScroll, this.scrollOffset - (float) scrollY * 18f));
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int key = event.key();
		if (this.listeningForKey) {
			if (key == GLFW.GLFW_KEY_ESCAPE) {
				this.listeningForKey = false;
				return true;
			}
			if (KeyNames.isAllowedMenuKey(key)) {
				this.listeningForKey = false;
				this.config.setMenuBind(key, false);
				IMESupportClient.setMenuBind(key, false);
				this.suppressMenuCloseUntilNanos = System.nanoTime() + 250_000_000L;
				saveImmediate();
			}
			return true;
		}
		if (key == GLFW.GLFW_KEY_ESCAPE) {
			this.onClose();
			return true;
		}
		if (!this.config.isMenuKeyMouse()
				&& this.config.getMenuKey() >= 0
				&& key == this.config.getMenuKey()
				&& (event.modifiers() & KeyNames.ACTIVE_MODIFIER_MASK) == 0
				&& System.nanoTime() >= this.suppressMenuCloseUntilNanos) {
			this.onClose();
			return true;
		}
		return super.keyPressed(event);
	}

	private void beginDrag(DragMode mode, double mx, double my) {
		this.dragMode = mode;
		this.dragStartMouseX = mx;
		this.dragStartMouseY = my;
		this.dragStartX = this.winX;
		this.dragStartY = this.winY;
		this.dragStartW = this.winW;
		this.dragStartH = this.winH;
	}

	private DragMode hitTestDrag(double mx, double my) {
		int l = this.winX;
		int r = this.winX + this.winW;
		int t = this.winY;
		int b = this.winY + this.winH;

		if (mx < l - EDGE_HIT || mx > r + EDGE_HIT || my < t - EDGE_HIT || my > b + EDGE_HIT) {
			return DragMode.NONE;
		}

		boolean nearL = mx <= l + CORNER_HIT;
		boolean nearR = mx >= r - CORNER_HIT;
		boolean nearT = my <= t + CORNER_HIT;
		boolean nearB = my >= b - CORNER_HIT;

		if (nearL && nearT) return DragMode.RESIZE_TL;
		if (nearR && nearT) return DragMode.RESIZE_TR;
		if (nearL && nearB) return DragMode.RESIZE_BL;
		if (nearR && nearB) return DragMode.RESIZE_BR;

		if (mx <= l + EDGE_HIT) return DragMode.RESIZE_L;
		if (mx >= r - EDGE_HIT) return DragMode.RESIZE_R;
		if (my <= t + EDGE_HIT) return DragMode.RESIZE_T;
		if (my >= b - EDGE_HIT) return DragMode.RESIZE_B;

		return DragMode.NONE;
	}

	private void applyCursor(GuiGraphics g, int mx, int my, int sidebarW, int stageX, int stageY, int stageW) {
		DragMode active = this.dragMode != DragMode.NONE ? this.dragMode : hitTestDrag(mx, my);
		switch (active) {
			case RESIZE_L, RESIZE_R -> g.requestCursor(CursorTypes.RESIZE_EW);
			case RESIZE_T, RESIZE_B -> g.requestCursor(CursorTypes.RESIZE_NS);
			case RESIZE_TL, RESIZE_BR -> g.requestCursor(resizeNwseCursor);
			case RESIZE_TR, RESIZE_BL -> g.requestCursor(resizeNeswCursor);
			case MOVE -> g.requestCursor(CursorTypes.RESIZE_ALL);
			case SLIDER_BLUR, SLIDER_OPACITY -> g.requestCursor(CursorTypes.POINTING_HAND);
			case NONE -> {
				int leftX = this.winX + OUTER_PAD;
				int navW = Math.max(20, sidebarW - OUTER_PAD);
				int navY = this.winY + OUTER_PAD + 29;
				boolean overNav = false;
				for (int i = 0; i < TABS.length; i++) {
					if (isInside(mx, my, leftX, navY, navW, 22)) {
						overNav = true;
						break;
					}
					navY += 25;
				}
				int closeX = stageX + stageW - 28;
				boolean overClose = this.activeTab != null && isInside(mx, my, closeX, stageY + 5, 18, 18);
				if (overNav || overClose || this.bodyControlHovered) {
					g.requestCursor(CursorTypes.POINTING_HAND);
				}
			}
		}
	}

	private void updateCachedLabels() {
		UiLanguage lang = this.config.getLanguage();
		if (lang != this.cachedLabelLang) {
			this.cachedLabelLang = lang;
			this.cachedThemeLabels = I18n.themeLabels(lang);
			this.cachedCandLayoutLabels = I18n.candidateLayoutLabels(lang);
			this.cachedMemoryLabels = I18n.memoryModeLabels(lang);
		}
		int blurVal = this.config.getBlurStrength();
		if (blurVal != this.cachedBlurVal) {
			this.cachedBlurVal = blurVal;
			this.cachedBlurText = blurVal + "%";
		}
		int opacity = this.config.getBackdropOpacity();
		if (opacity != this.cachedOpacityVal) {
			this.cachedOpacityVal = opacity;
			this.cachedOpacityText = opacity + "%";
		}
		int code = this.config.getMenuKey();
		boolean isMouse = this.config.isMenuKeyMouse();
		if (code != this.cachedBindCode || isMouse != this.cachedBindMouse) {
			this.cachedBindCode = code;
			this.cachedBindMouse = isMouse;
			this.cachedBindName = KeyNames.formatBind(code, isMouse);
		}
	}

	private int computeAnimatedSidebarWidth() {
		int expandedW = clamp((int) (this.winW * 0.27f), 118, 148);
		return Math.round(COMPACT_SIDEBAR_W + (expandedW - COMPACT_SIDEBAR_W) * this.animSidebarExpand);
	}

	private void updateAnimations() {
		long now = System.nanoTime();
		float dt = Math.min(0.05f, Math.max(0f, (now - this.lastFrameNanos) * 1e-9f));
		this.lastFrameNanos = now;

		float openEase = 1f - (float) Math.exp(-22.0 * dt);
		float uiEase = 1f - (float) Math.exp(-20.0 * dt);
		float sidebarEase = 1f - (float) Math.exp(-18.0 * dt);

		this.animOpen += (1f - this.animOpen) * openEase;
		if (this.animOpen > 0.995f) {
			this.animOpen = 1f;
		}
		float targetExpand = this.winW >= COMPACT_THRESHOLD ? 1f : 0f;
		this.animSidebarExpand += (targetExpand - this.animSidebarExpand) * sidebarEase;
		if (Math.abs(targetExpand - this.animSidebarExpand) < 0.004f) {
			this.animSidebarExpand = targetExpand;
		}
		if (this.activeTab != null) {
			this.animTabIndex += (this.activeTab.ordinal() - this.animTabIndex) * uiEase;
		}
		this.animIme += ((this.config.isImeEnabled() ? 1f : 0f) - this.animIme) * uiEase;
		this.animBlur += ((this.config.isBackdropBlur() ? 1f : 0f) - this.animBlur) * uiEase;
		this.animBlurStrength += ((this.config.getBlurStrength() / 100f) - this.animBlurStrength) * uiEase;
		this.animOpacity += ((this.config.getBackdropOpacity() / 100f) - this.animOpacity) * uiEase;
	}

	private static void ensureDiagonalCursors() {
		if (resizeNwseCursor == null) {
			try {
				resizeNwseCursor = CursorType.createStandardCursor(GLFW.GLFW_RESIZE_NWSE_CURSOR, "imesupport_nwse", CursorTypes.RESIZE_ALL);
			} catch (Throwable ignored) {
				resizeNwseCursor = CursorTypes.RESIZE_ALL;
			}
		}
		if (resizeNeswCursor == null) {
			try {
				resizeNeswCursor = CursorType.createStandardCursor(GLFW.GLFW_RESIZE_NESW_CURSOR, "imesupport_nesw", CursorTypes.RESIZE_ALL);
			} catch (Throwable ignored) {
				resizeNeswCursor = CursorTypes.RESIZE_ALL;
			}
		}
	}

	private static float clamp01(float v) {
		return v <= 0f ? 0f : (v >= 1f ? 1f : v);
	}

	private static int scaleAlpha(int argb, float factor) {
		int a = (argb >>> 24) & 0xFF;
		int scaled = Math.min(255, Math.max(0, Math.round(a * factor)));
		return (scaled << 24) | (argb & 0x00FFFFFF);
	}

	private static int lerpArgb(int c0, int c1, float t) {
		int a = Math.round(((c0 >>> 24) & 0xFF) + (((c1 >>> 24) & 0xFF) - ((c0 >>> 24) & 0xFF)) * t);
		int r = Math.round(((c0 >>> 16) & 0xFF) + (((c1 >>> 16) & 0xFF) - ((c0 >>> 16) & 0xFF)) * t);
		int g = Math.round(((c0 >>> 8) & 0xFF) + (((c1 >>> 8) & 0xFF) - ((c0 >>> 8) & 0xFF)) * t);
		int b = Math.round((c0 & 0xFF) + ((c1 & 0xFF) - (c0 & 0xFF)) * t);
		return (a << 24) | (r << 16) | (g << 8) | b;
	}

	private static boolean isInside(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}
}
