package com.mrp1geonn.imesupport.ui.gpu;

import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mrp1geonn.imesupport.IMESupportClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.CachedOrthoProjectionMatrixBuffer;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.PostChainConfig;
import net.minecraft.client.renderer.UniformValue;
import net.minecraft.resources.Identifier;
import org.joml.Vector2f;
import org.joml.Vector4f;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Ultra-lightweight downsampled backdrop blur with smooth 0..100% (1% precision) strength control,
 * using ONLY vanilla Minecraft shaders (`minecraft:core/screenquad`, `minecraft:post/blit`,
 * `minecraft:post/box_blur`) — zero Fabric API, zero custom GLSL shaders.
 */
public final class FastBackdropBlur {
	private static final Identifier CHAIN_ID = Identifier.fromNamespaceAndPath(IMESupportClient.MOD_ID, "fast_blur");
	private static final Identifier TARGET_A = Identifier.fromNamespaceAndPath(IMESupportClient.MOD_ID, "blur_a");
	private static final Identifier TARGET_B = Identifier.fromNamespaceAndPath(IMESupportClient.MOD_ID, "blur_b");

	private static final Identifier SHADER_QUAD = Identifier.withDefaultNamespace("core/screenquad");
	private static final Identifier SHADER_BLIT = Identifier.withDefaultNamespace("post/blit");
	private static final Identifier SHADER_BOX_BLUR = Identifier.withDefaultNamespace("post/box_blur");

	private static PostChain postChain;
	private static CachedOrthoProjectionMatrixBuffer projectionBuffer;
	private static int lastBuiltW = -1;
	private static int lastBuiltH = -1;
	private static float lastBuiltRadius = -1f;
	private static boolean failed;

	private FastBackdropBlur() {
	}

	public static boolean process(Minecraft mc, GraphicsResourceAllocator allocator, int strengthPercent) {
		if (strengthPercent <= 0) {
			return true; // 0% strength -> skip blur completely (0 GPU cost)
		}
		if (failed || mc == null || allocator == null) {
			return false;
		}
		try {
			int clamped = Math.max(1, Math.min(100, strengthPercent));
			double t = clamped / 100.0;
			// Smooth continuous curve: ~1.5px subtle frost at 1%, ~11px at 50%, ~30px heavy frosted glass at 100%
			double effectiveRadius = 0.0008 + Math.pow(t, 1.55) * 0.015;
			float radius = (2.0 / effectiveRadius <= 640.0) ? 2.0f : 1.0f;
			int downW = Math.max(128, Math.min(960, (int) Math.round(radius / effectiveRadius)));
			int downH = Math.max(72, Math.round(downW * 9.0f / 16.0f));

			if (postChain == null || downW != lastBuiltW || downH != lastBuiltH || radius != lastBuiltRadius) {
				if (postChain != null) {
					try {
						postChain.close();
					} catch (Throwable ignored) {
					}
					postChain = null;
				}
				if (projectionBuffer == null) {
					projectionBuffer = new CachedOrthoProjectionMatrixBuffer("imesupport_blur", 0.1f, 1000.0f, false);
				}
				postChain = PostChain.load(
						buildConfig(downW, downH, radius),
						mc.getTextureManager(),
						LevelTargetBundle.MAIN_TARGETS,
						CHAIN_ID,
						projectionBuffer
				);
				lastBuiltW = downW;
				lastBuiltH = downH;
				lastBuiltRadius = radius;
			}
			postChain.process(mc.getMainRenderTarget(), allocator);
			return true;
		} catch (Throwable t) {
			failed = true;
			IMESupportClient.LOGGER.warn("FastBackdropBlur unavailable, falling back to vanilla blur: {}", t.getMessage());
			close();
			return false;
		}
	}

	public static void close() {
		if (postChain != null) {
			try {
				postChain.close();
			} catch (Throwable ignored) {
			}
			postChain = null;
		}
		if (projectionBuffer != null) {
			try {
				projectionBuffer.close();
			} catch (Throwable ignored) {
			}
			projectionBuffer = null;
		}
		lastBuiltW = -1;
		lastBuiltH = -1;
		lastBuiltRadius = -1f;
	}

	private static PostChainConfig buildConfig(int downW, int downH, float radius) {
		PostChainConfig.InternalTarget smallTarget = new PostChainConfig.InternalTarget(
				Optional.of(downW),
				Optional.of(downH),
				false,
				0
		);
		Map<Identifier, PostChainConfig.InternalTarget> targets = Map.of(
				TARGET_A, smallTarget,
				TARGET_B, smallTarget
		);

		List<UniformValue> blitUniforms = List.of(new UniformValue.Vec4Uniform(new Vector4f(1.0f, 1.0f, 1.0f, 1.0f)));
		List<UniformValue> blurH = List.of(
				new UniformValue.Vec2Uniform(new Vector2f(1.0f, 0.0f)),
				new UniformValue.FloatUniform(radius)
		);
		List<UniformValue> blurV = List.of(
				new UniformValue.Vec2Uniform(new Vector2f(0.0f, 1.0f)),
				new UniformValue.FloatUniform(radius)
		);

		List<PostChainConfig.Pass> passes = List.of(
				new PostChainConfig.Pass(
						SHADER_QUAD,
						SHADER_BLIT,
						List.of(new PostChainConfig.TargetInput("In", PostChain.MAIN_TARGET_ID, false, true)),
						TARGET_A,
						Map.of("BlitConfig", blitUniforms)
				),
				new PostChainConfig.Pass(
						SHADER_QUAD,
						SHADER_BOX_BLUR,
						List.of(new PostChainConfig.TargetInput("In", TARGET_A, false, true)),
						TARGET_B,
						Map.of("BlurConfig", blurH)
				),
				new PostChainConfig.Pass(
						SHADER_QUAD,
						SHADER_BOX_BLUR,
						List.of(new PostChainConfig.TargetInput("In", TARGET_B, false, true)),
						TARGET_A,
						Map.of("BlurConfig", blurV)
				),
				new PostChainConfig.Pass(
						SHADER_QUAD,
						SHADER_BLIT,
						List.of(new PostChainConfig.TargetInput("In", TARGET_A, false, true)),
						PostChain.MAIN_TARGET_ID,
						Map.of("BlitConfig", blitUniforms)
				)
		);

		return new PostChainConfig(targets, passes);
	}
}
