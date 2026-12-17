package com.mrp1geonn.imesupport.ui.gpu;

import com.mojang.blaze3d.platform.NativeImage;
import com.mrp1geonn.imesupport.IMESupportClient;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.InputStream;

/**
 * High-DPI 256x128 GPU UI atlas (128 KB VRAM when open, 0 B when unloaded).
 *
 * Optimizations:
 * - Transparent texels pre-filled with 0x00FFFFFF so FilterMode.LINEAR never creates grey fringes on Light theme.
 * - 42x42 HiDPI analytical-SDF SVG icons (4.4x more pixels than 20x20) stay razor-sharp even at 4K / GUI scale 4.
 * - 4-way quadrant symmetry in SDF baking cuts startup math by 4x.
 * - Includes 4x4 solid white swatch so hairlines batch inside the single GUI_TEXTURED + ATLAS_ID draw call.
 * - 1-quad 24x24 SDF circles & 3-quad pills cut draw calls by ~60%.
 */
public final class UiGpuAtlas {
	public static final Identifier ATLAS_ID = Identifier.fromNamespaceAndPath(IMESupportClient.MOD_ID, "ui_gpu_atlas");
	public static final int ATLAS_W = 256;
	public static final int ATLAS_H = 128;

	// High-DPI 9-slice SDF specs (generous transparent-white gutters around every sprite)
	private static final SliceSpec LARGE_FILL = new SliceSpec(2, 2, 24, 4);     // [2..53] x [2..53]
	private static final SliceSpec LARGE_BORDER = new SliceSpec(58, 2, 24, 4);  // [58..109] x [2..53]
	private static final SliceSpec SMALL_FILL = new SliceSpec(2, 58, 16, 4);    // [2..37] x [58..93]

	// 1-quad anti-aliased 24x24 SDF circle sprite (circles, toggle knobs, slider thumb, pill caps)
	private static final int CIRCLE_U = 44;                                     // [44..67] x [58..81]
	private static final int CIRCLE_V = 58;
	private static final int CIRCLE_SIZE = 24;

	// 4x4 solid white swatch at (74, 58); sample inner 2x2 at (75, 59) so hairlines batch with ATLAS_ID
	private static final int SOLID_U = 75;
	private static final int SOLID_V = 59;

	public enum Icon {
		GENERAL("general.svg", 116, 4),        // [116..157] x [4..45]
		APPEARANCE("appearance.svg", 162, 4),  // [162..203] x [4..45]
		PERFORMANCE("performance.svg", 208, 4),// [208..249] x [4..45]
		ABOUT("about.svg", 116, 54),           // [116..157] x [54..95]
		CLOSE("close.svg", 162, 54),           // [162..203] x [54..95]
		RESIZE("resize.svg", 208, 54);         // [208..249] x [54..95]

		final String fileName;
		final int u;
		final int v;
		static final int SIZE = 42;

		Icon(String fileName, int u, int v) {
			this.fileName = fileName;
			this.u = u;
			this.v = v;
		}
	}

	private UiGpuAtlas() {
	}

	static NativeImage buildAtlasImage() {
		NativeImage img = new NativeImage(NativeImage.Format.RGBA, ATLAS_W, ATLAS_H, false);
		// Pre-fill transparent WHITE so bilinear sampling never blends black into Light-theme edges
		img.fillRect(0, 0, ATLAS_W, ATLAS_H, 0x00FFFFFF);

		bakeRoundedSliceSymmetric(img, LARGE_FILL, false, 0f);
		bakeRoundedSliceSymmetric(img, LARGE_BORDER, true, 2.0f);
		bakeRoundedSliceSymmetric(img, SMALL_FILL, false, 0f);
		bakeCircleSymmetric(img, CIRCLE_U, CIRCLE_V, CIRCLE_SIZE);
		img.fillRect(74, 58, 4, 4, 0xFFFFFFFF);

		for (Icon icon : Icon.values()) {
			String resourcePath = "/assets/" + IMESupportClient.MOD_ID + "/icons/" + icon.fileName;
			try (InputStream in = UiGpuAtlas.class.getResourceAsStream(resourcePath)) {
				if (in != null) {
					SvgRasterizer.rasterizeIntoAtlas(in, img, icon.u, icon.v, Icon.SIZE);
				} else {
					IMESupportClient.LOGGER.warn("Missing SVG icon resource: {}", resourcePath);
				}
			} catch (IOException e) {
				IMESupportClient.LOGGER.warn("Failed to rasterize SVG icon {}", icon.fileName, e);
			}
		}

		return img;
	}

	private static void bakeCircleSymmetric(NativeImage img, int ox, int oy, int size) {
		int halfInt = size / 2;
		float half = size * 0.5f;
		float radius = half - 0.75f;
		for (int y = 0; y < halfInt; y++) {
			float py = (y + 0.5f) - half;
			int mirrorY = size - 1 - y;
			for (int x = 0; x < halfInt; x++) {
				float px = (x + 0.5f) - half;
				float sdf = (float) Math.sqrt(px * px + py * py) - radius;
				float cov = clamp01(0.5f - sdf);
				if (cov > 0.002f) {
					int argb = (Math.min(255, Math.max(0, Math.round(cov * 255f))) << 24) | 0x00FFFFFF;
					int mirrorX = size - 1 - x;
					img.setPixel(ox + x, oy + y, argb);
					img.setPixel(ox + mirrorX, oy + y, argb);
					img.setPixel(ox + x, oy + mirrorY, argb);
					img.setPixel(ox + mirrorX, oy + mirrorY, argb);
				}
			}
		}
	}

	private static void bakeRoundedSliceSymmetric(NativeImage img, SliceSpec spec, boolean borderOnly, float borderThickness) {
		int total = spec.totalSize();
		int halfInt = total / 2;
		float half = total * 0.5f;
		float boxHalf = half - 0.5f;
		float radius = spec.corner - 0.5f;

		for (int y = 0; y < halfInt; y++) {
			float py = (y + 0.5f) - half;
			int mirrorY = total - 1 - y;
			for (int x = 0; x < halfInt; x++) {
				float px = (x + 0.5f) - half;
				float qx = Math.abs(px) - (boxHalf - radius);
				float qy = Math.abs(py) - (boxHalf - radius);
				float outX = Math.max(qx, 0f);
				float outY = Math.max(qy, 0f);
				float sdf = (float) Math.sqrt(outX * outX + outY * outY) + Math.min(Math.max(qx, qy), 0f) - radius;

				float coverage;
				if (borderOnly) {
					float ringDist = Math.abs(sdf + borderThickness * 0.5f) - borderThickness * 0.5f;
					coverage = clamp01(0.5f - ringDist);
				} else {
					coverage = clamp01(0.5f - sdf);
				}

				if (coverage > 0.002f) {
					int argb = (Math.min(255, Math.max(0, Math.round(coverage * 255f))) << 24) | 0x00FFFFFF;
					int mirrorX = total - 1 - x;
					img.setPixel(spec.x + x, spec.y + y, argb);
					img.setPixel(spec.x + mirrorX, spec.y + y, argb);
					img.setPixel(spec.x + x, spec.y + mirrorY, argb);
					img.setPixel(spec.x + mirrorX, spec.y + mirrorY, argb);
				}
			}
		}
	}

	private static float clamp01(float v) {
		return v <= 0f ? 0f : (v >= 1f ? 1f : v);
	}

	public static void drawRoundedRect(GuiGraphics g, int x, int y, int w, int h, int radius, int argb) {
		if (w <= 0 || h <= 0 || (argb >>> 24) == 0) {
			return;
		}
		SliceSpec spec = radius >= 10 ? LARGE_FILL : SMALL_FILL;
		drawNineSlice(g, spec, x, y, w, h, radius, argb, true);
	}

	public static void drawRoundedBorder(GuiGraphics g, int x, int y, int w, int h, int radius, int argb) {
		if (w <= 0 || h <= 0 || (argb >>> 24) == 0) {
			return;
		}
		drawNineSlice(g, LARGE_BORDER, x, y, w, h, radius, argb, false);
	}

	public static void drawCircle(GuiGraphics g, int x, int y, int size, int argb) {
		if (size <= 0 || (argb >>> 24) == 0) {
			return;
		}
		g.blit(
				RenderPipelines.GUI_TEXTURED,
				ATLAS_ID,
				x, y,
				CIRCLE_U, CIRCLE_V,
				size, size,
				CIRCLE_SIZE, CIRCLE_SIZE,
				ATLAS_W, ATLAS_H,
				argb
		);
	}

	/**
	 * Fast-path pill renderer: 1 quad for circles (w == h), 3 quads for horizontal or vertical pills.
	 */
	public static void drawPill(GuiGraphics g, int x, int y, int w, int h, int argb) {
		if (w <= 0 || h <= 0 || (argb >>> 24) == 0) {
			return;
		}
		if (w == h) {
			drawCircle(g, x, y, w, argb);
			return;
		}
		if (w > h) {
			int r = h / 2;
			int midW = w - r * 2;
			int half = CIRCLE_SIZE / 2;
			if (r > 0) {
				g.blit(RenderPipelines.GUI_TEXTURED, ATLAS_ID, x, y, CIRCLE_U, CIRCLE_V, r, h, half, CIRCLE_SIZE, ATLAS_W, ATLAS_H, argb);
			}
			if (midW > 0) {
				g.blit(RenderPipelines.GUI_TEXTURED, ATLAS_ID, x + r, y, CIRCLE_U + half - 1, CIRCLE_V, midW, h, 2, CIRCLE_SIZE, ATLAS_W, ATLAS_H, argb);
			}
			if (r > 0) {
				g.blit(RenderPipelines.GUI_TEXTURED, ATLAS_ID, x + w - r, y, CIRCLE_U + half, CIRCLE_V, r, h, half, CIRCLE_SIZE, ATLAS_W, ATLAS_H, argb);
			}
			return;
		}
		if (w <= 3) {
			drawHairline(g, x, y, w, h, argb);
			return;
		}
		int r = w / 2;
		int midH = h - r * 2;
		int half = CIRCLE_SIZE / 2;
		g.blit(RenderPipelines.GUI_TEXTURED, ATLAS_ID, x, y, CIRCLE_U, CIRCLE_V, w, r, CIRCLE_SIZE, half, ATLAS_W, ATLAS_H, argb);
		if (midH > 0) {
			g.blit(RenderPipelines.GUI_TEXTURED, ATLAS_ID, x, y + r, CIRCLE_U, CIRCLE_V + half - 1, w, midH, CIRCLE_SIZE, 2, ATLAS_W, ATLAS_H, argb);
		}
		g.blit(RenderPipelines.GUI_TEXTURED, ATLAS_ID, x, y + h - r, CIRCLE_U, CIRCLE_V + half, w, r, CIRCLE_SIZE, half, ATLAS_W, ATLAS_H, argb);
	}

	/**
	 * Draws a hairline/solid quad using the atlas's 2x2 solid white swatch so it batches
	 * into the same GPU draw call as rounded rects, pills, and icons.
	 */
	public static void drawHairline(GuiGraphics g, int x, int y, int w, int h, int argb) {
		if (w <= 0 || h <= 0 || (argb >>> 24) == 0) {
			return;
		}
		g.blit(RenderPipelines.GUI_TEXTURED, ATLAS_ID, x, y, SOLID_U, SOLID_V, w, h, 2, 2, ATLAS_W, ATLAS_H, argb);
	}

	public static void drawIcon(GuiGraphics g, Icon icon, int x, int y, int size, int argb) {
		if (size <= 0 || (argb >>> 24) == 0) {
			return;
		}
		g.blit(
				RenderPipelines.GUI_TEXTURED,
				ATLAS_ID,
				x, y,
				icon.u, icon.v,
				size, size,
				Icon.SIZE, Icon.SIZE,
				ATLAS_W, ATLAS_H,
				argb
		);
	}

	private static void drawNineSlice(
			GuiGraphics g,
			SliceSpec spec,
			int x, int y, int w, int h,
			int requestedRadius,
			int argb,
			boolean drawCenter
	) {
		int r = Math.max(0, Math.min(requestedRadius, Math.min(w / 2, h / 2)));
		int midW = w - r * 2;
		int midH = h - r * 2;

		int c = spec.corner;
		int midU = spec.x + c + 1;
		int midV = spec.y + c + 1;
		int midSample = spec.middle - 2;
		int rightU = spec.x + c + spec.middle;
		int bottomV = spec.y + c + spec.middle;

		if (r > 0) {
			g.blit(RenderPipelines.GUI_TEXTURED, ATLAS_ID, x, y, spec.x, spec.y, r, r, c, c, ATLAS_W, ATLAS_H, argb);
			g.blit(RenderPipelines.GUI_TEXTURED, ATLAS_ID, x + w - r, y, rightU, spec.y, r, r, c, c, ATLAS_W, ATLAS_H, argb);
			g.blit(RenderPipelines.GUI_TEXTURED, ATLAS_ID, x, y + h - r, spec.x, bottomV, r, r, c, c, ATLAS_W, ATLAS_H, argb);
			g.blit(RenderPipelines.GUI_TEXTURED, ATLAS_ID, x + w - r, y + h - r, rightU, bottomV, r, r, c, c, ATLAS_W, ATLAS_H, argb);
		}

		if (midW > 0 && r > 0) {
			g.blit(RenderPipelines.GUI_TEXTURED, ATLAS_ID, x + r, y, midU, spec.y, midW, r, midSample, c, ATLAS_W, ATLAS_H, argb);
			g.blit(RenderPipelines.GUI_TEXTURED, ATLAS_ID, x + r, y + h - r, midU, bottomV, midW, r, midSample, c, ATLAS_W, ATLAS_H, argb);
		}
		if (midH > 0 && r > 0) {
			g.blit(RenderPipelines.GUI_TEXTURED, ATLAS_ID, x, y + r, spec.x, midV, r, midH, c, midSample, ATLAS_W, ATLAS_H, argb);
			g.blit(RenderPipelines.GUI_TEXTURED, ATLAS_ID, x + w - r, y + r, rightU, midV, r, midH, c, midSample, ATLAS_W, ATLAS_H, argb);
		}

		if (drawCenter && midW > 0 && midH > 0) {
			g.blit(RenderPipelines.GUI_TEXTURED, ATLAS_ID, x + r, y + r, midU, midV, midW, midH, midSample, midSample, ATLAS_W, ATLAS_H, argb);
		}
	}

	private record SliceSpec(int x, int y, int corner, int middle) {
		int totalSize() {
			return corner * 2 + middle;
		}
	}
}
