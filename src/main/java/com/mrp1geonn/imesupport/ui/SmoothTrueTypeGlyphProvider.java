package com.mrp1geonn.imesupport.ui;

import com.mojang.blaze3d.font.GlyphBitmap;
import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.font.UnbakedGlyph;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import it.unimi.dsi.fastutil.ints.IntSet;
import net.minecraft.client.gui.font.CodepointMap;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.font.glyphs.EmptyGlyph;
import net.minecraft.client.gui.font.providers.FreeTypeUtil;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.freetype.FT_Bitmap;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FT_GlyphSlot;
import org.lwjgl.util.freetype.FreeType;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

/**
 * Pixel-perfect 1:1 physical-resolution TrueType GlyphProvider using FreeType's Light Auto-Hinter
 * (FT_LOAD_TARGET_LIGHT + FT_RENDER_MODE_LIGHT) with physical-pixel-snapped advances.
 *
 * Why this gives razor-sharp, smooth, artifact-free text across Latin, Cyrillic, and CJK:
 * - Renders at exact 1:1 physical monitor pixels (oversample == guiScale) and snaps glyph advances
 *   and bearings to exact physical pixels, so vanilla FilterMode.NEAREST maps every FreeType
 *   anti-aliased pixel 1-to-1 onto the monitor with ZERO blur, ZERO dropped strokes, and ZERO
 *   neighbor-glyph bleeding lines (which FilterMode.LINEAR caused on FontTexture).
 * - FT_LOAD_TARGET_LIGHT aligns vertical baselines/x-heights cleanly while leaving horizontal curves
 *   and diagonals unhinted with full 256-level grayscale anti-aliasing (no harsh Windows hinting).
 * - Optional subtle horizontal FT_Outline_EmboldenXY turns Inter SemiBold into crisp Bold matching Bold CJK.
 */
public final class SmoothTrueTypeGlyphProvider implements GlyphProvider {
	// (FT_RENDER_MODE_LIGHT << 16) == FT_LOAD_TARGET_LIGHT (vertical-only light autohinting, smooth curves)
	private static final int LOAD_FLAGS =
			FreeType.FT_LOAD_NO_BITMAP | FreeType.FT_LOAD_FORCE_AUTOHINT | (FreeType.FT_RENDER_MODE_LIGHT << 16);

	private ByteBuffer fontMemory;
	private FT_Face face;
	private final int guiScale;
	private final long emboldenX;
	private final long emboldenY;
	private final CodepointMap<GlyphEntry> glyphs = new CodepointMap<>(GlyphEntry[]::new, GlyphEntry[][]::new);

	public SmoothTrueTypeGlyphProvider(
			ByteBuffer fontMemory,
			FT_Face face,
			float size,
			int guiScale,
			float emboldenRatio
	) {
		this.fontMemory = fontMemory;
		this.face = face;
		this.guiScale = Math.max(1, Math.min(4, guiScale));

		int pixelHeight = Math.max(9, Math.round(size * this.guiScale));
		// Subtle extra horizontal weight for Inter SemiBold -> crisp Bold, keeping vertical baseline untouched
		this.emboldenX = emboldenRatio > 0f ? Math.round(pixelHeight * emboldenRatio * 64.0f) : 0L;
		this.emboldenY = emboldenRatio > 0f ? Math.round(pixelHeight * (emboldenRatio * 0.5f) * 64.0f) : 0L;

		synchronized (FreeTypeUtil.LIBRARY_LOCK) {
			FreeType.FT_Set_Pixel_Sizes(face, 0, pixelHeight);
			try (MemoryStack stack = MemoryStack.stackPush()) {
				IntBuffer idxBuf = stack.mallocInt(1);
				int codepoint = (int) FreeType.FT_Get_First_Char(face, idxBuf);
				while (idxBuf.get(0) != 0) {
					this.glyphs.put(codepoint, new GlyphEntry(idxBuf.get(0)));
					codepoint = (int) FreeType.FT_Get_Next_Char(face, codepoint, idxBuf);
				}
			}
		}
	}

	@Override
	public UnbakedGlyph getGlyph(int codepoint) {
		GlyphEntry entry = this.glyphs.get(codepoint);
		if (entry == null) {
			return null;
		}
		if (entry.glyph != null) {
			return entry.glyph;
		}
		synchronized (FreeTypeUtil.LIBRARY_LOCK) {
			if (entry.glyph == null) {
				FT_Face f = validateFontOpen();
				entry.glyph = loadGlyph(f, entry.index);
			}
			return entry.glyph;
		}
	}

	private UnbakedGlyph loadGlyph(FT_Face f, int glyphIndex) {
		FT_GlyphSlot slot = renderGlyph(f, glyphIndex);
		if (slot == null) {
			return new EmptyGlyph(0f);
		}
		// Snap advance to nearest physical pixel so every subsequent glyph lands on exact monitor pixels!
		float advance = Math.round(FreeTypeUtil.x(slot.advance())) / (float) this.guiScale;
		FT_Bitmap bmp = slot.bitmap();
		int w = bmp.width();
		int h = bmp.rows();
		if (w <= 0 || h <= 0) {
			return new EmptyGlyph(advance);
		}

		float bearingLeft = slot.bitmap_left() / (float) this.guiScale;
		float bearingTop = slot.bitmap_top() / (float) this.guiScale;
		return new CrispGlyph(glyphIndex, w, h, bearingLeft, bearingTop, advance);
	}

	private FT_GlyphSlot renderGlyph(FT_Face f, int glyphIndex) {
		if (FreeType.FT_Load_Glyph(f, glyphIndex, LOAD_FLAGS) != 0) {
			return null;
		}
		FT_GlyphSlot slot = f.glyph();
		if (slot == null) {
			return null;
		}
		if ((this.emboldenX > 0L || this.emboldenY > 0L) && slot.format() == FreeType.FT_GLYPH_FORMAT_OUTLINE) {
			FreeType.FT_Outline_EmboldenXY(slot.outline(), this.emboldenX, this.emboldenY);
		}
		if (FreeType.FT_Render_Glyph(slot, FreeType.FT_RENDER_MODE_LIGHT) != 0) {
			return null;
		}
		return slot;
	}

	private FT_Face validateFontOpen() {
		if (this.fontMemory == null || this.face == null) {
			throw new IllegalStateException("SmoothTrueTypeGlyphProvider already closed");
		}
		return this.face;
	}

	@Override
	public IntSet getSupportedGlyphs() {
		return this.glyphs.keySet();
	}

	@Override
	public void close() {
		synchronized (FreeTypeUtil.LIBRARY_LOCK) {
			if (this.face != null) {
				FreeTypeUtil.checkError(FreeType.FT_Done_Face(this.face), "Deleting smooth face");
				this.face = null;
			}
			if (this.fontMemory != null) {
				MemoryUtil.memFree(this.fontMemory);
				this.fontMemory = null;
			}
		}
	}

	private static final class GlyphEntry {
		final int index;
		volatile UnbakedGlyph glyph;

		GlyphEntry(int index) {
			this.index = index;
		}
	}

	private final class CrispGlyph implements UnbakedGlyph {
		final int index;
		final int width;
		final int height;
		final float bearingLeft;
		final float bearingTop;
		final GlyphInfo info;

		CrispGlyph(int index, int width, int height, float bearingLeft, float bearingTop, float advance) {
			this.index = index;
			this.width = width;
			this.height = height;
			this.bearingLeft = bearingLeft;
			this.bearingTop = bearingTop;
			this.info = GlyphInfo.simple(advance);
		}

		@Override
		public GlyphInfo info() {
			return this.info;
		}

		@Override
		public BakedGlyph bake(UnbakedGlyph.Stitcher stitcher) {
			return stitcher.stitch(this.info, new GlyphBitmap() {
				@Override
				public int getPixelWidth() {
					return CrispGlyph.this.width;
				}

				@Override
				public int getPixelHeight() {
					return CrispGlyph.this.height;
				}

				@Override
				public float getOversample() {
					return (float) SmoothTrueTypeGlyphProvider.this.guiScale;
				}

				@Override
				public float getBearingLeft() {
					return CrispGlyph.this.bearingLeft;
				}

				@Override
				public float getBearingTop() {
					return CrispGlyph.this.bearingTop;
				}

				@Override
				public boolean isColored() {
					// Use RGBA8 (GUI_TEXT) with straight white RGB + FreeType alpha so vanilla's
					// GUI_TEXT_INTENSITY shader (.rrrr) doesn't square alpha on RGB (eliminates dark
					// OLED edge halos and uneven anti-aliasing across Dark/OLED/Light themes).
					return true;
				}

				@Override
				public void upload(int atlasX, int atlasY, GpuTexture texture) {
					try (NativeImage image = new NativeImage(NativeImage.Format.RGBA, CrispGlyph.this.width, CrispGlyph.this.height, false)) {
						// Pre-fill transparent white so RGB never bleeds black on filtered sampling
						image.fillRect(0, 0, CrispGlyph.this.width, CrispGlyph.this.height, 0x00FFFFFF);
						synchronized (FreeTypeUtil.LIBRARY_LOCK) {
							FT_Face f = validateFontOpen();
							FT_GlyphSlot slot = renderGlyph(f, CrispGlyph.this.index);
							if (slot != null) {
								FT_Bitmap bmp = slot.bitmap();
								int srcW = Math.min(bmp.width(), CrispGlyph.this.width);
								int srcH = Math.min(bmp.rows(), CrispGlyph.this.height);
								int pitch = Math.abs(bmp.pitch());
								if (srcW > 0 && srcH > 0 && pitch > 0 && bmp.pixel_mode() == FreeType.FT_PIXEL_MODE_GRAY) {
									ByteBuffer srcBuf = bmp.buffer(pitch * bmp.rows());
									if (srcBuf != null) {
										for (int y = 0; y < srcH; y++) {
											int srcRow = y * pitch;
											for (int x = 0; x < srcW; x++) {
												int val = srcBuf.get(srcRow + x) & 0xFF;
												if (val > 0) {
													image.setPixel(x, y, (val << 24) | 0x00FFFFFF);
												}
											}
										}
									}
								}
							}
						}
						RenderSystem.getDevice()
								.createCommandEncoder()
								.writeToTexture(texture, image, 0, 0, atlasX, atlasY, CrispGlyph.this.width, CrispGlyph.this.height, 0, 0);
					}
				}
			});
		}
	}
}
