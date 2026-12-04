package io.github.zetrey.irisfullscreenfpsfix;

import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

/** Tiny properties file so the workaround can be toggled without rebuilding (used for A/B testing). */
public final class FixConfig {
	private static final String FILE_NAME = "iris-fullscreen-fps-fix.properties";

	private static boolean enabled = true;
	private static long settleMillis = 250L;
	private static boolean verbose = false;

	private FixConfig() {
	}

	public static boolean enabled() {
		return enabled;
	}

	public static long settleMillis() {
		return settleMillis;
	}

	public static boolean verbose() {
		return verbose;
	}

	public static void load() {
		Path path = FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
		Properties props = new Properties();
		if (Files.exists(path)) {
			try (var in = Files.newBufferedReader(path)) {
				props.load(in);
			} catch (IOException e) {
				IrisFullscreenFpsFix.LOG.warn("Could not read {}", path, e);
			}
		}
		enabled = Boolean.parseBoolean(props.getProperty("enabled", "true").trim());
		verbose = Boolean.parseBoolean(props.getProperty("verbose", "false").trim());
		try {
			settleMillis = Math.max(0L, Long.parseLong(props.getProperty("settleMillis", "250").trim()));
		} catch (NumberFormatException e) {
			IrisFullscreenFpsFix.LOG.warn("Invalid settleMillis, using 250", e);
			settleMillis = 250L;
		}
		if (!Files.exists(path)) {
			try {
				Files.createDirectories(path.getParent());
				Files.write(path, List.of(
					"# Iris Fullscreen FPS Fix",
					"# Set enabled=false to turn the workaround off (handy for A/B testing).",
					"enabled=true",
					"# How long (in milliseconds) the window size has to stay unchanged before the main",
					"# render target is rebuilt. Raise it if you resize windows very slowly.",
					"settleMillis=250",
					"# Log every rebuild instead of only the first five.",
					"verbose=false"
				));
			} catch (IOException e) {
				IrisFullscreenFpsFix.LOG.warn("Could not write {}", path, e);
			}
		}
	}
}
