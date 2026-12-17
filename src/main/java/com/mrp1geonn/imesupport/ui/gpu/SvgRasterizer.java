package com.mrp1geonn.imesupport.ui.gpu;

import com.mojang.blaze3d.platform.NativeImage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zero-dependency, analytical-SDF SVG rasterizer with bounding-box culling for crisp monochrome UI icons.
 * Supports viewBox, &lt;line&gt;, &lt;circle&gt;, &lt;rect&gt; (with rx), &lt;polyline&gt;, and &lt;path&gt;.
 */
public final class SvgRasterizer {
	private static final Pattern TAG_PATTERN = Pattern.compile("<(svg|line|circle|rect|polyline|path)\\b([^>]*)>");
	private static final Pattern ATTR_PATTERN = Pattern.compile("([a-zA-Z0-9_-]+)\\s*=\\s*\"([^\"]*)\"");
	private static final Pattern NUMBER_PATTERN = Pattern.compile("[-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?");

	private SvgRasterizer() {
	}

	public static void rasterizeIntoAtlas(
			InputStream svgStream,
			NativeImage atlas,
			int dstX,
			int dstY,
			int dstSize
	) throws IOException {
		String svg = new String(svgStream.readAllBytes(), StandardCharsets.UTF_8);
		float viewMinX = 0f;
		float viewMinY = 0f;
		float viewW = 24f;
		float viewH = 24f;

		List<Shape> shapes = new ArrayList<>(8);
		Map<String, String> attrs = new HashMap<>(8);

		Matcher tagMatcher = TAG_PATTERN.matcher(svg);
		while (tagMatcher.find()) {
			String tag = tagMatcher.group(1);
			parseAttrs(tagMatcher.group(2), attrs);

			if ("svg".equals(tag)) {
				String vb = attrs.get("viewBox");
				if (vb != null) {
					float[] nums = parseNumbers(vb);
					if (nums.length >= 4 && nums[2] > 0f && nums[3] > 0f) {
						viewMinX = nums[0];
						viewMinY = nums[1];
						viewW = nums[2];
						viewH = nums[3];
					}
				}
				continue;
			}

			String fillAttr = attrs.get("fill");
			boolean hasFill = fillAttr != null && !fillAttr.isEmpty() && !"none".equalsIgnoreCase(fillAttr);
			float strokeWidth = parseFloat(attrs.get("stroke-width"), hasFill ? 0f : 1.8f);

			switch (tag) {
				case "line" -> {
					float x1 = parseFloat(attrs.get("x1"), 0f);
					float y1 = parseFloat(attrs.get("y1"), 0f);
					float x2 = parseFloat(attrs.get("x2"), 0f);
					float y2 = parseFloat(attrs.get("y2"), 0f);
					shapes.add(new SegmentShape(x1, y1, x2, y2, strokeWidth));
				}
				case "circle" -> {
					float cx = parseFloat(attrs.get("cx"), 0f);
					float cy = parseFloat(attrs.get("cy"), 0f);
					float r = parseFloat(attrs.get("r"), 0f);
					shapes.add(new CircleShape(cx, cy, r, strokeWidth, hasFill));
				}
				case "rect" -> {
					float x = parseFloat(attrs.get("x"), 0f);
					float y = parseFloat(attrs.get("y"), 0f);
					float w = parseFloat(attrs.get("width"), 0f);
					float h = parseFloat(attrs.get("height"), 0f);
					float rx = parseFloat(attrs.get("rx"), 0f);
					shapes.add(new RoundRectShape(x, y, w, h, rx, strokeWidth, hasFill));
				}
				case "polyline" -> {
					String pts = attrs.get("points");
					if (pts != null) {
						float[] nums = parseNumbers(pts);
						for (int i = 0; i + 3 < nums.length; i += 2) {
							shapes.add(new SegmentShape(nums[i], nums[i + 1], nums[i + 2], nums[i + 3], strokeWidth));
						}
					}
				}
				case "path" -> {
					String d = attrs.get("d");
					if (d != null && !d.isEmpty()) {
						parsePathSegments(d, strokeWidth, shapes);
					}
				}
				default -> {
				}
			}
		}

		float scale = Math.min(dstSize / viewW, dstSize / viewH);
		float aa = 1.05f / scale;
		int shapeCount = shapes.size();

		for (int py = 0; py < dstSize; py++) {
			float vy = viewMinY + ((py + 0.5f) / dstSize) * viewH;
			for (int px = 0; px < dstSize; px++) {
				float vx = viewMinX + ((px + 0.5f) / dstSize) * viewW;
				float coverage = 0f;
				for (int i = 0; i < shapeCount; i++) {
					float c = shapes.get(i).coverage(vx, vy, aa);
					if (c > coverage) {
						coverage = c;
					}
				}
				if (coverage > 0.002f) {
					int alpha = Math.min(255, Math.max(0, Math.round(coverage * 255f)));
					atlas.setPixel(dstX + px, dstY + py, (alpha << 24) | 0x00FFFFFF);
				}
			}
		}
	}

	private static void parseAttrs(String attrText, Map<String, String> out) {
		out.clear();
		Matcher m = ATTR_PATTERN.matcher(attrText);
		while (m.find()) {
			out.put(m.group(1), m.group(2));
		}
	}

	private static void parsePathSegments(String d, float strokeWidth, List<Shape> out) {
		int i = 0;
		int len = d.length();
		float cx = 0f;
		float cy = 0f;
		float startX = 0f;
		float startY = 0f;
		char cmd = 0;

		while (i < len) {
			i = skipSeparators(d, i);
			if (i >= len) {
				break;
			}
			char ch = d.charAt(i);
			if (Character.isLetter(ch)) {
				cmd = ch;
				i++;
			}
			if (cmd == 'Z' || cmd == 'z') {
				if (cx != startX || cy != startY) {
					out.add(new SegmentShape(cx, cy, startX, startY, strokeWidth));
					cx = startX;
					cy = startY;
				}
				cmd = 0;
				continue;
			}
			switch (cmd) {
				case 'M', 'm' -> {
					float[] p = readFloats(d, i, 2);
					if (p == null) return;
					i = (int) p[2];
					float nx = (cmd == 'm') ? cx + p[0] : p[0];
					float ny = (cmd == 'm') ? cy + p[1] : p[1];
					cx = nx;
					cy = ny;
					startX = nx;
					startY = ny;
					cmd = (cmd == 'm') ? 'l' : 'L';
				}
				case 'L', 'l' -> {
					float[] p = readFloats(d, i, 2);
					if (p == null) return;
					i = (int) p[2];
					float nx = (cmd == 'l') ? cx + p[0] : p[0];
					float ny = (cmd == 'l') ? cy + p[1] : p[1];
					out.add(new SegmentShape(cx, cy, nx, ny, strokeWidth));
					cx = nx;
					cy = ny;
				}
				case 'H', 'h' -> {
					float[] p = readFloats(d, i, 1);
					if (p == null) return;
					i = (int) p[1];
					float nx = (cmd == 'h') ? cx + p[0] : p[0];
					out.add(new SegmentShape(cx, cy, nx, cy, strokeWidth));
					cx = nx;
				}
				case 'V', 'v' -> {
					float[] p = readFloats(d, i, 1);
					if (p == null) return;
					i = (int) p[1];
					float ny = (cmd == 'v') ? cy + p[0] : p[0];
					out.add(new SegmentShape(cx, cy, cx, ny, strokeWidth));
					cy = ny;
				}
				case 'Q', 'q' -> {
					float[] p = readFloats(d, i, 4);
					if (p == null) return;
					i = (int) p[4];
					float x1 = (cmd == 'q') ? cx + p[0] : p[0];
					float y1 = (cmd == 'q') ? cy + p[1] : p[1];
					float x2 = (cmd == 'q') ? cx + p[2] : p[2];
					float y2 = (cmd == 'q') ? cy + p[3] : p[3];
					flattenQuad(cx, cy, x1, y1, x2, y2, strokeWidth, out);
					cx = x2;
					cy = y2;
				}
				case 'C', 'c' -> {
					float[] p = readFloats(d, i, 6);
					if (p == null) return;
					i = (int) p[6];
					float x1 = (cmd == 'c') ? cx + p[0] : p[0];
					float y1 = (cmd == 'c') ? cy + p[1] : p[1];
					float x2 = (cmd == 'c') ? cx + p[2] : p[2];
					float y2 = (cmd == 'c') ? cy + p[3] : p[3];
					float x3 = (cmd == 'c') ? cx + p[4] : p[4];
					float y3 = (cmd == 'c') ? cy + p[5] : p[5];
					flattenCubic(cx, cy, x1, y1, x2, y2, x3, y3, strokeWidth, out);
					cx = x3;
					cy = y3;
				}
				default -> i++;
			}
		}
	}

	private static void flattenQuad(
			float x0, float y0, float x1, float y1, float x2, float y2,
			float strokeWidth, List<Shape> out
	) {
		final int steps = 10;
		float px = x0;
		float py = y0;
		for (int s = 1; s <= steps; s++) {
			float t = (float) s / steps;
			float mt = 1f - t;
			float nx = mt * mt * x0 + 2f * mt * t * x1 + t * t * x2;
			float ny = mt * mt * y0 + 2f * mt * t * y1 + t * t * y2;
			out.add(new SegmentShape(px, py, nx, ny, strokeWidth));
			px = nx;
			py = ny;
		}
	}

	private static void flattenCubic(
			float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3,
			float strokeWidth, List<Shape> out
	) {
		final int steps = 12;
		float px = x0;
		float py = y0;
		for (int s = 1; s <= steps; s++) {
			float t = (float) s / steps;
			float mt = 1f - t;
			float mt2 = mt * mt;
			float t2 = t * t;
			float nx = mt2 * mt * x0 + 3f * mt2 * t * x1 + 3f * mt * t2 * x2 + t2 * t * x3;
			float ny = mt2 * mt * y0 + 3f * mt2 * t * y1 + 3f * mt * t2 * y2 + t2 * t * y3;
			out.add(new SegmentShape(px, py, nx, ny, strokeWidth));
			px = nx;
			py = ny;
		}
	}

	private static int skipSeparators(String s, int i) {
		int len = s.length();
		while (i < len) {
			char c = s.charAt(i);
			if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == ',') {
				i++;
			} else {
				break;
			}
		}
		return i;
	}

	private static float[] readFloats(String s, int start, int count) {
		float[] result = new float[count + 1];
		int pos = start;
		int len = s.length();
		for (int k = 0; k < count; k++) {
			pos = skipSeparators(s, pos);
			if (pos >= len) {
				return null;
			}
			int begin = pos;
			if (s.charAt(pos) == '+' || s.charAt(pos) == '-') {
				pos++;
			}
			boolean hasDot = false;
			while (pos < len) {
				char c = s.charAt(pos);
				if (c >= '0' && c <= '9') {
					pos++;
				} else if (c == '.' && !hasDot) {
					hasDot = true;
					pos++;
				} else if ((c == 'e' || c == 'E') && pos > begin) {
					pos++;
					if (pos < len && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) {
						pos++;
					}
				} else {
					break;
				}
			}
			if (pos == begin || (pos == begin + 1 && (s.charAt(begin) == '+' || s.charAt(begin) == '-'))) {
				return null;
			}
			result[k] = Float.parseFloat(s.substring(begin, pos));
		}
		result[count] = pos;
		return result;
	}

	private static float parseFloat(String value, float fallback) {
		if (value == null || value.isEmpty()) {
			return fallback;
		}
		try {
			return Float.parseFloat(value.trim());
		} catch (NumberFormatException ignored) {
			return fallback;
		}
	}

	private static float[] parseNumbers(String text) {
		Matcher m = NUMBER_PATTERN.matcher(text);
		List<Float> list = new ArrayList<>();
		while (m.find()) {
			list.add(Float.parseFloat(m.group()));
		}
		float[] arr = new float[list.size()];
		for (int i = 0; i < arr.length; i++) {
			arr[i] = list.get(i);
		}
		return arr;
	}

	private static float smoothCoverage(float signedDist, float aa) {
		float v = 0.5f - signedDist / aa;
		if (v <= 0f) return 0f;
		if (v >= 1f) return 1f;
		return v;
	}

	private interface Shape {
		float coverage(float x, float y, float aa);
	}

	private static final class SegmentShape implements Shape {
		private final float x1, y1, dx, dy, lenSq, halfStroke;
		private final float minX, minY, maxX, maxY;

		SegmentShape(float x1, float y1, float x2, float y2, float strokeWidth) {
			this.x1 = x1;
			this.y1 = y1;
			this.dx = x2 - x1;
			this.dy = y2 - y1;
			this.lenSq = dx * dx + dy * dy;
			this.halfStroke = strokeWidth * 0.5f;
			float pad = this.halfStroke + 1.5f;
			this.minX = Math.min(x1, x2) - pad;
			this.minY = Math.min(y1, y2) - pad;
			this.maxX = Math.max(x1, x2) + pad;
			this.maxY = Math.max(y1, y2) + pad;
		}

		@Override
		public float coverage(float x, float y, float aa) {
			if (x < minX || x > maxX || y < minY || y > maxY) {
				return 0f;
			}
			float px = x - x1;
			float py = y - y1;
			float t = lenSq > 1e-6f ? Math.max(0f, Math.min(1f, (px * dx + py * dy) / lenSq)) : 0f;
			float ex = px - t * dx;
			float ey = py - t * dy;
			float dist = (float) Math.sqrt(ex * ex + ey * ey) - halfStroke;
			return smoothCoverage(dist, aa);
		}
	}

	private static final class CircleShape implements Shape {
		private final float cx, cy, r, halfStroke;
		private final boolean fill;

		CircleShape(float cx, float cy, float r, float strokeWidth, boolean fill) {
			this.cx = cx;
			this.cy = cy;
			this.r = r;
			this.halfStroke = strokeWidth * 0.5f;
			this.fill = fill;
		}

		@Override
		public float coverage(float x, float y, float aa) {
			float dx = x - cx;
			float dy = y - cy;
			float bound = r + halfStroke + aa;
			if (Math.abs(dx) > bound || Math.abs(dy) > bound) {
				return 0f;
			}
			float sdf = (float) Math.sqrt(dx * dx + dy * dy) - r;
			if (fill) {
				return smoothCoverage(sdf, aa);
			}
			return smoothCoverage(Math.abs(sdf) - halfStroke, aa);
		}
	}

	private static final class RoundRectShape implements Shape {
		private final float cx, cy, halfW, halfH, rx, halfStroke;
		private final boolean fill;

		RoundRectShape(float x, float y, float w, float h, float rx, float strokeWidth, boolean fill) {
			this.cx = x + w * 0.5f;
			this.cy = y + h * 0.5f;
			this.halfW = w * 0.5f;
			this.halfH = h * 0.5f;
			this.rx = Math.min(rx, Math.min(halfW, halfH));
			this.halfStroke = strokeWidth * 0.5f;
			this.fill = fill;
		}

		@Override
		public float coverage(float x, float y, float aa) {
			float qx = Math.abs(x - cx) - (halfW - rx);
			float qy = Math.abs(y - cy) - (halfH - rx);
			float outX = Math.max(qx, 0f);
			float outY = Math.max(qy, 0f);
			float sdf = (float) Math.sqrt(outX * outX + outY * outY) + Math.min(Math.max(qx, qy), 0f) - rx;
			if (fill) {
				return smoothCoverage(sdf, aa);
			}
			return smoothCoverage(Math.abs(sdf) - halfStroke, aa);
		}
	}
}
