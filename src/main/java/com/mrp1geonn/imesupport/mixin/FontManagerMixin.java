package com.mrp1geonn.imesupport.mixin;

import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.platform.Window;
import com.mrp1geonn.imesupport.IMESupportClient;
import com.mrp1geonn.imesupport.config.UiLanguage;
import com.mrp1geonn.imesupport.ui.SmoothTrueTypeGlyphProvider;
import com.mrp1geonn.imesupport.ui.UiFonts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.font.FontManager;
import net.minecraft.client.gui.font.FontOption;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.providers.FreeTypeUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.util.profiling.ProfilerFiller;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FreeType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Registers IME Support's private UI fonts STRICTLY inside FontManager.apply() without EVER modifying
 * vanilla `minecraft:default` (vanilla chat, signs, items, Force Unicode Font, and font resource packs
 * remain 100% untouched):
 *
 * - Registers three regional bold UI FontSets (`imesupport:ui_bold_jp`, `imesupport:ui_bold_zh`,
 *   `imesupport:ui_bold_ko`) used exclusively by IME Support's settings window and IME overlay.
 * - All three share the exact same open SmoothTrueTypeGlyphProvider instances (zero duplicate FT_Faces,
 *   instant 0ms language switching, 1:1 physical-pixel FreeType Light Auto-Hinter).
 */
@Mixin(FontManager.class)
public abstract class FontManagerMixin {
	@Shadow @Final private Map<Identifier, FontSet> fontSets;
	@Shadow @Final private List<GlyphProvider> providersToClose;

	@Shadow
	protected abstract FontSet createFontSet(Identifier id, List<GlyphProvider.Conditional> providers, Set<FontOption> options);

	@Shadow
	private static Set<FontOption> getFontOptions(Options options) {
		throw new AssertionError();
	}

	@Unique
	private enum CjkScript {
		JP,
		ZH_SC,
		ZH_TC,
		KO
	}

	@Unique
	private record FontSpec(Path path, String[] familyHints, String[] styleHints) {
	}

	@Unique
	private record LoadedFaceKey(Path path, long faceIndex) {
	}

	@Inject(method = "apply", at = @At("TAIL"))
	private void imesupport$registerCustomFonts(
			@Coerce Object preparation,
			ProfilerFiller profiler,
			CallbackInfo ci
	) {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.options == null) {
			return;
		}
		FontSet defaultSet = this.fontSets.get(Minecraft.DEFAULT_FONT);
		if (defaultSet == null) {
			return;
		}
		List<GlyphProvider.Conditional> vanillaProviders = List.copyOf(((FontSetAccessor) defaultSet).imesupport$getAllProviders());
		Set<FontOption> options = getFontOptions(mc.options);

		Window window = mc.getWindow();
		int scale = window != null ? Math.max(1, Math.min(4, window.getGuiScale())) : 2;
		CjkScript primaryScript = resolvePrimaryCjkScript(mc);

		// Open private bold UI providers ONCE and share them across JP / ZH / KO FontSets (never touches minecraft:default!)
		GlyphProvider interSmooth = loadResourceSmoothProvider("/assets/imesupport/font/inter_semibold.ttf", 9.0f, scale, 0.022f);
		if (interSmooth == null) {
			return;
		}
		this.providersToClose.add(interSmooth);

		Map<CjkScript, GlyphProvider> boldByScript = loadSharedBoldCjkProviders(primaryScript, 9.3f, scale);
		for (GlyphProvider p : boldByScript.values()) {
			if (!this.providersToClose.contains(p)) {
				this.providersToClose.add(p);
			}
		}

		CjkScript zhPreferred = (primaryScript == CjkScript.ZH_TC) ? CjkScript.ZH_TC : CjkScript.ZH_SC;
		registerRegionalUiFont(UiFonts.BOLD_ID_JP, interSmooth, boldByScript, List.of(CjkScript.JP, zhPreferred, CjkScript.KO), vanillaProviders, options);
		registerRegionalUiFont(UiFonts.BOLD_ID_ZH, interSmooth, boldByScript, List.of(zhPreferred, CjkScript.JP, CjkScript.KO), vanillaProviders, options);
		registerRegionalUiFont(UiFonts.BOLD_ID_KO, interSmooth, boldByScript, List.of(CjkScript.KO, CjkScript.JP, zhPreferred), vanillaProviders, options);

		UiFonts.clearCache();
	}

	@Unique
	private void registerRegionalUiFont(
			Identifier fontId,
			GlyphProvider interSmooth,
			Map<CjkScript, GlyphProvider> boldByScript,
			List<CjkScript> order,
			List<GlyphProvider.Conditional> vanillaProviders,
			Set<FontOption> options
	) {
		List<GlyphProvider.Conditional> combined = new ArrayList<>(1 + order.size() + vanillaProviders.size());
		combined.add(new GlyphProvider.Conditional(interSmooth, FontOption.Filter.ALWAYS_PASS));
		List<GlyphProvider> added = new ArrayList<>(order.size());
		for (CjkScript script : order) {
			GlyphProvider p = boldByScript.get(script);
			if (p != null && !added.contains(p)) {
				added.add(p);
				combined.add(new GlyphProvider.Conditional(p, FontOption.Filter.ALWAYS_PASS));
			}
		}
		combined.addAll(vanillaProviders);

		FontSet uiFontSet = createFontSet(fontId, combined, options);
		FontSet previous = this.fontSets.put(fontId, uiFontSet);
		if (previous != null) {
			previous.close();
		}
	}

	@Unique
	private static CjkScript resolvePrimaryCjkScript(Minecraft mc) {
		UiLanguage uiLang = IMESupportClient.getActiveLanguage();
		String mcLang = (mc != null && mc.options != null && mc.options.languageCode != null)
				? mc.options.languageCode.toLowerCase(Locale.ROOT)
				: "";

		if (uiLang == UiLanguage.ZH) {
			if (mcLang.startsWith("zh_tw") || mcLang.startsWith("zh_hk") || mcLang.startsWith("lzh")) {
				return CjkScript.ZH_TC;
			}
			return CjkScript.ZH_SC;
		}
		if (uiLang == UiLanguage.KO) {
			return CjkScript.KO;
		}
		if (uiLang == UiLanguage.JA) {
			return CjkScript.JP;
		}
		if (mcLang.startsWith("zh_tw") || mcLang.startsWith("zh_hk") || mcLang.startsWith("lzh")) {
			return CjkScript.ZH_TC;
		}
		if (mcLang.startsWith("zh")) {
			return CjkScript.ZH_SC;
		}
		if (mcLang.startsWith("ko")) {
			return CjkScript.KO;
		}
		return CjkScript.JP;
	}

	/**
	 * Opens at most one bold SmoothTrueTypeGlyphProvider per CJK region (JP, ZH, KO),
	 * deduplicating identical (path, faceIndex) entries so shared TTC files aren't opened twice.
	 */
	@Unique
	private static Map<CjkScript, GlyphProvider> loadSharedBoldCjkProviders(CjkScript primary, float size, int guiScale) {
		Map<CjkScript, GlyphProvider> map = new EnumMap<>(CjkScript.class);
		Map<LoadedFaceKey, GlyphProvider> dedup = new HashMap<>(4);
		CjkScript zhScript = (primary == CjkScript.ZH_TC) ? CjkScript.ZH_TC : CjkScript.ZH_SC;
		List<CjkScript> targets = List.of(CjkScript.JP, zhScript, CjkScript.KO);

		for (CjkScript script : targets) {
			FontSpec spec = findSingleScriptSpec(script);
			if (spec == null) {
				continue;
			}
			GlyphProvider provider = loadDiskSmoothProvider(spec, size, guiScale, dedup);
			if (provider != null) {
				map.put(script, provider);
			}
		}
		return map;
	}

	@Unique
	private static FontSpec findSingleScriptSpec(CjkScript script) {
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		if (os.contains("win")) {
			String winDir = System.getenv("WINDIR");
			if (winDir == null || winDir.isEmpty()) {
				winDir = "C:\\Windows";
			}
			Path fontsDir = Path.of(winDir, "Fonts");
			return switch (script) {
				case JP -> firstExisting(fontsDir, null, null, "YuGothB.ttc", "meiryob.ttc", "BIZ-UDGothicB.ttc", "YuGothM.ttc", "meiryo.ttc", "msgothic.ttc");
				case ZH_SC -> firstExisting(fontsDir, null, null, "msyhbd.ttc", "msyh.ttc", "msyh.ttf", "simhei.ttf");
				case ZH_TC -> firstExisting(fontsDir, null, null, "msjhbd.ttc", "msjh.ttc", "msyhbd.ttc", "msyh.ttc");
				case KO -> firstExisting(fontsDir, null, null, "malgunbd.ttf", "malgun.ttf");
			};
		} else if (os.contains("mac") || os.contains("darwin")) {
			Path sysFonts = Path.of("/System/Library/Fonts");
			Path supplemental = Path.of("/System/Library/Fonts/Supplemental");
			Path libFonts = Path.of("/Library/Fonts");
			return switch (script) {
				case JP -> {
					FontSpec hiragino = firstExisting(sysFonts,
							null,
							new String[]{"w6", "semibold", "bold"},
							"ヒラギノ角ゴシック W6.ttc", "ヒラギノ角ゴシック W5.ttc", "ヒラギノ角ゴシック W4.ttc", "Hiragino Sans GB.ttc", "PingFang.ttc");
					yield hiragino != null ? hiragino : firstExisting(supplemental, null, null, "Arial Unicode.ttf");
				}
				case ZH_SC -> {
					String[] fam = new String[]{"pingfang sc", "sc"};
					String[] sty = new String[]{"semibold", "medium", "bold"};
					FontSpec direct = firstExisting(sysFonts, fam, sty, "PingFang.ttc", "Hiragino Sans GB.ttc", "STHeiti Medium.ttc");
					if (direct != null) {
						yield direct;
					}
					Path macPingFang = findMacAssetFont("PingFang.ttc");
					if (macPingFang != null) {
						yield new FontSpec(macPingFang, fam, sty);
					}
					yield firstExisting(libFonts, fam, sty, "PingFang.ttc", "NotoSansCJKsc-Bold.otf", "NotoSansCJKsc-Regular.otf");
				}
				case ZH_TC -> {
					String[] fam = new String[]{"pingfang tc", "tc"};
					String[] sty = new String[]{"semibold", "medium", "bold"};
					FontSpec direct = firstExisting(sysFonts, fam, sty, "PingFang.ttc", "STHeiti Medium.ttc");
					if (direct != null) {
						yield direct;
					}
					Path macPingFang = findMacAssetFont("PingFang.ttc");
					if (macPingFang != null) {
						yield new FontSpec(macPingFang, fam, sty);
					}
					yield firstExisting(libFonts, fam, sty, "PingFang.ttc");
				}
				case KO -> firstExisting(sysFonts,
						new String[]{"gothic neo"},
						new String[]{"semibold", "bold", "medium"},
						"AppleSDGothicNeo.ttc");
			};
		} else {
			String[] regionHints = switch (script) {
				case JP -> new String[]{"cjk jp", "jp"};
				case ZH_SC -> new String[]{"cjk sc", "sc"};
				case ZH_TC -> new String[]{"cjk tc", "tc"};
				case KO -> new String[]{"cjk kr", "kr"};
			};
			String[] weightHints = new String[]{"bold", "semibold", "medium"};
			String home = System.getProperty("user.home", "");
			String userFonts = (home != null && !home.isEmpty()) ? (home + "/.local/share/fonts/") : "";
			String[] linuxCandidates = {
					"/usr/share/fonts/noto-cjk/NotoSansCJK-Bold.ttc",
					"/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc",
					"/usr/share/fonts/google-noto-cjk/NotoSansCJK-Bold.ttc",
					"/usr/share/fonts/google-noto-sans-cjk-fonts/NotoSansCJK-Bold.ttc",
					"/usr/share/fonts/google-noto-sans-cjk-vf-fonts/NotoSansCJK-VF.otf.ttc",
					userFonts + "NotoSansCJK-Bold.ttc",
					"/usr/share/fonts/noto-cjk/NotoSansCJK-Medium.ttc",
					"/usr/share/fonts/opentype/noto/NotoSansCJK-Medium.ttc",
					"/usr/share/fonts/google-noto-cjk/NotoSansCJK-Medium.ttc",
					"/usr/share/fonts/google-noto-sans-cjk-fonts/NotoSansCJK-Medium.ttc",
					"/usr/share/fonts/noto-cjk/NotoSansCJK-Regular.ttc",
					"/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
					"/usr/share/fonts/truetype/noto/NotoSansCJK-Regular.ttc",
					"/usr/share/fonts/google-noto-sans-cjk-fonts/NotoSansCJK-Regular.ttc",
					userFonts + "NotoSansCJK-Regular.ttc",
					"/usr/share/fonts/wqy-zenhei/wqy-zenhei.ttc",
					"/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc",
					"/usr/share/fonts/wqy-microhei/wqy-microhei.ttc",
					"/usr/share/fonts/truetype/wqy/wqy-microhei.ttc"
			};
			return firstExistingAbs(regionHints, weightHints, linuxCandidates);
		}
	}

	@Unique
	private static Path findMacAssetFont(String fileName) {
		String[] assetRoots = {
				"/System/Library/AssetsV2/com_apple_MobileAsset_Font7",
				"/System/Library/AssetsV2/com_apple_MobileAsset_Font8"
		};
		for (String rootStr : assetRoots) {
			Path root = Path.of(rootStr);
			if (!Files.isDirectory(root)) {
				continue;
			}
			try (Stream<Path> dirs = Files.list(root)) {
				for (Path entry : (Iterable<Path>) dirs::iterator) {
					Path candidate = entry.resolve("AssetData").resolve(fileName);
					if (Files.isReadable(candidate)) {
						return candidate;
					}
				}
			} catch (Throwable ignored) {
			}
		}
		return null;
	}

	@Unique
	private static FontSpec firstExisting(Path dir, String[] familyHints, String[] styleHints, String... fileNames) {
		for (String name : fileNames) {
			Path p = dir.resolve(name);
			if (Files.isReadable(p)) {
				return new FontSpec(p, familyHints, styleHints);
			}
		}
		return null;
	}

	@Unique
	private static FontSpec firstExistingAbs(String[] familyHints, String[] styleHints, String... absPaths) {
		for (String raw : absPaths) {
			Path p = Path.of(raw);
			if (Files.isReadable(p)) {
				return new FontSpec(p, familyHints, styleHints);
			}
		}
		return null;
	}

	@Unique
	private static GlyphProvider loadDiskSmoothProvider(
			FontSpec spec,
			float size,
			int guiScale,
			Map<LoadedFaceKey, GlyphProvider> dedup
	) {
		Path fontPath = spec.path();
		FT_Face face = null;
		ByteBuffer sentinel = null;
		try {
			String absPath = fontPath.toAbsolutePath().toString();
			long bestIndex;
			synchronized (FreeTypeUtil.LIBRARY_LOCK) {
				long lib = FreeTypeUtil.getLibrary();
				bestIndex = selectBestFaceIndex(lib, absPath, spec.familyHints(), spec.styleHints());
				LoadedFaceKey key = new LoadedFaceKey(fontPath.toAbsolutePath().normalize(), bestIndex);
				GlyphProvider existing = dedup.get(key);
				if (existing != null) {
					return existing;
				}
				try (MemoryStack stack = MemoryStack.stackPush()) {
					PointerBuffer faceOut = stack.mallocPointer(1);
					int err = FreeType.FT_New_Face(lib, absPath, bestIndex, faceOut);
					if (err != 0) {
						return null;
					}
					face = FT_Face.create(faceOut.get());
				}
				int cmErr = FreeType.FT_Select_Charmap(face, FreeType.FT_ENCODING_UNICODE);
				if (cmErr != 0) {
					FreeType.FT_Done_Face(face);
					face = null;
					return null;
				}
			}
			sentinel = MemoryUtil.memAlloc(1);
			GlyphProvider provider = new SmoothTrueTypeGlyphProvider(sentinel, face, size, guiScale, 0.0f);
			dedup.put(new LoadedFaceKey(fontPath.toAbsolutePath().normalize(), bestIndex), provider);
			return provider;
		} catch (Throwable t) {
			IMESupportClient.LOGGER.warn("Skipped system CJK font {}: {}", fontPath.getFileName(), t.getMessage());
			if (sentinel != null) {
				MemoryUtil.memFree(sentinel);
			}
			if (face != null) {
				synchronized (FreeTypeUtil.LIBRARY_LOCK) {
					FreeType.FT_Done_Face(face);
				}
			}
			return null;
		}
	}

	@Unique
	private static long selectBestFaceIndex(long lib, String absPath, String[] familyHints, String[] styleHints) {
		if ((familyHints == null || familyHints.length == 0) && (styleHints == null || styleHints.length == 0)) {
			return 0L;
		}
		long bestIdx = 0L;
		int bestScore = Integer.MIN_VALUE;
		try (MemoryStack stack = MemoryStack.stackPush()) {
			PointerBuffer faceOut = stack.mallocPointer(1);
			if (FreeType.FT_New_Face(lib, absPath, 0L, faceOut) != 0) {
				return 0L;
			}
			FT_Face first = FT_Face.create(faceOut.get());
			long numFaces;
			try {
				numFaces = Math.min(first.num_faces(), 24L);
				bestScore = scoreFace(first, familyHints, styleHints);
			} finally {
				FreeType.FT_Done_Face(first);
			}
			if (numFaces <= 1L) {
				return 0L;
			}
			for (long idx = 1L; idx < numFaces; idx++) {
				faceOut.put(0, 0L);
				if (FreeType.FT_New_Face(lib, absPath, idx, faceOut) != 0) {
					continue;
				}
				FT_Face probe = FT_Face.create(faceOut.get());
				try {
					int score = scoreFace(probe, familyHints, styleHints);
					if (score > bestScore) {
						bestScore = score;
						bestIdx = idx;
					}
				} finally {
					FreeType.FT_Done_Face(probe);
				}
			}
		} catch (Throwable ignored) {
			return 0L;
		}
		return bestIdx;
	}

	@Unique
	private static int scoreFace(FT_Face face, String[] familyHints, String[] styleHints) {
		String fam = face.family_nameString();
		String sty = face.style_nameString();
		String famLow = fam != null ? fam.toLowerCase(Locale.ROOT) : "";
		String styLow = sty != null ? sty.toLowerCase(Locale.ROOT) : "";

		int score = 0;
		if (famLow.startsWith("@")) {
			score -= 1000;
		}
		if (styLow.contains("italic") || styLow.contains("oblique")) {
			score -= 500;
		}
		if (familyHints != null) {
			for (int i = 0; i < familyHints.length; i++) {
				if (famLow.contains(familyHints[i])) {
					score += (familyHints.length - i) * 30;
					break;
				}
			}
		}
		if (styleHints != null) {
			for (int i = 0; i < styleHints.length; i++) {
				if (styLow.contains(styleHints[i])) {
					score += (styleHints.length - i) * 20;
					break;
				}
			}
		}
		return score;
	}

	@Unique
	private static GlyphProvider loadResourceSmoothProvider(
			String resourcePath,
			float size,
			int guiScale,
			float emboldenRatio
	) {
		ByteBuffer buffer = null;
		FT_Face face = null;
		try (InputStream in = IMESupportClient.class.getResourceAsStream(resourcePath)) {
			if (in == null) {
				IMESupportClient.LOGGER.warn("Missing font resource: {}", resourcePath);
				return null;
			}
			buffer = TextureUtil.readResource(in);
			synchronized (FreeTypeUtil.LIBRARY_LOCK) {
				try (MemoryStack stack = MemoryStack.stackPush()) {
					PointerBuffer faceOut = stack.mallocPointer(1);
					FreeTypeUtil.assertError(
							FreeType.FT_New_Memory_Face(FreeTypeUtil.getLibrary(), buffer, 0L, faceOut),
							"Initializing font face"
					);
					face = FT_Face.create(faceOut.get());
				}
				String format = FreeType.FT_Get_Font_Format(face);
				if (!"TrueType".equals(format)) {
					throw new IllegalStateException("Unexpected font format: " + format);
				}
				FreeTypeUtil.assertError(
						FreeType.FT_Select_Charmap(face, FreeType.FT_ENCODING_UNICODE),
						"Find unicode charmap"
				);
			}
			return new SmoothTrueTypeGlyphProvider(buffer, face, size, guiScale, emboldenRatio);
		} catch (Throwable t) {
			IMESupportClient.LOGGER.error("Failed to load TrueType font {}", resourcePath, t);
			if (face != null) {
				synchronized (FreeTypeUtil.LIBRARY_LOCK) {
					FreeType.FT_Done_Face(face);
				}
			}
			if (buffer != null) {
				MemoryUtil.memFree(buffer);
			}
			return null;
		}
	}
}
