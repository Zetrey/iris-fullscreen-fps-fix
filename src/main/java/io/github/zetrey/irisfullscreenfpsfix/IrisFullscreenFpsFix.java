package io.github.zetrey.irisfullscreenfpsfix;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Works around a permanent frame-rate regression that Iris + Sodium show on Minecraft 1.21.1
 * after the game window is resized (switching to fullscreen and back is the common trigger).
 *
 * <p>What was measured on the affected setup: after such a resize the GL command stream is
 * identical to before (same draw calls, same geometry, same shader programs, same framebuffer
 * attachments, same GL state, same CPU cost) yet world rendering - the passes that write into
 * Iris' g-buffer - costs roughly 50% more GPU time, permanently. Re-creating Iris' whole
 * rendering pipeline does <b>not</b> help, but destroying and re-creating Minecraft's main
 * render target buffers (which is what {@code RenderTarget#resize} does) fully restores it.</p>
 *
 * <p>So this mod simply repeats that rebuild once the window has settled after a resize, from a
 * quiet point in the frame instead of in the middle of the window-mode switch. See docs/ for the
 * full analysis.</p>
 */
@Mod(value = IrisFullscreenFpsFix.MOD_ID, dist = Dist.CLIENT)
@EventBusSubscriber(modid = IrisFullscreenFpsFix.MOD_ID, value = Dist.CLIENT)
public final class IrisFullscreenFpsFix {
	public static final String MOD_ID = "iris_fullscreen_fps_fix";
	public static final Logger LOG = LoggerFactory.getLogger("Iris Fullscreen FPS Fix");

	private static volatile boolean pending;
	private static volatile long lastResizeNanos;
	/** Set if a rebuild ever failed; the workaround then stays out of the way for the rest of the session. */
	private static boolean disabledAfterFailure;
	private static int rebuilds;

	/** Called from Minecraft#resizeDisplay (see mixin/MinecraftMixin). */
	public static void onDisplayResized() {
		lastResizeNanos = System.nanoTime();
		pending = true;
	}

	@SubscribeEvent
	public static void onClientSetup(FMLClientSetupEvent event) {
		FixConfig.load();
		LOG.info("enabled={} settle={}ms", FixConfig.enabled(), FixConfig.settleMillis());
	}

	@SubscribeEvent
	public static void onFrame(RenderFrameEvent.Pre event) {
		if (!pending || disabledAfterFailure || !FixConfig.enabled()) {
			return;
		}
		long now = System.nanoTime();
		if (now - lastResizeNanos < FixConfig.settleMillis() * 1_000_000L) {
			return;
		}
		pending = false;

		Minecraft minecraft = Minecraft.getInstance();
		RenderTarget main = minecraft.getMainRenderTarget();
		if (main == null) {
			return;
		}
		int width = main.width;
		int height = main.height;
		if (width <= 0 || height <= 0) {
			return;
		}
		long startNanos = System.nanoTime();
		try {
			// Destroy + re-create the main target's framebuffer and textures. This is exactly what
			// RenderTarget#resize performs; doing it here - after the window-mode switch, at the
			// start of a frame - restores the frame rate that the resize took away.
			main.resize(width, height, Minecraft.ON_OSX);
		} catch (RuntimeException e) {
			// An optional workaround must not take the game down: if the driver refuses the
			// allocation, log it once and stop trying, instead of half-rebuilding the target on
			// every subsequent frame. Errors (OutOfMemoryError and friends) are deliberately not
			// caught here - the game is not in a state to continue in that case.
			disabledAfterFailure = true;
			LOG.warn("Rebuild of the main render target at {}x{} failed; the workaround is disabled for this session",
				width, height, e);
			return;
		}
		rebuilds++;
		if (rebuilds <= 5 || FixConfig.verbose()) {
			double millis = (System.nanoTime() - startNanos) / 1_000_000.0;
			LOG.info("Rebuilt main render target at {}x{} in {} ms (rebuild #{})",
				width, height, String.format("%.2f", millis), rebuilds);
		}
	}
}
