package ru.playsoftware.j2meloader.config;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Metadata-only native Canvas detection. Does not infer a screen from icons or artwork. */
public final class MidletResolutionPolicy {
	public static final int MIN_DIMENSION = 64;
	public static final int MAX_DIMENSION = 1280;
	private static final int MAX_METADATA_CHARS = 256 * 1024;
	private static final Pattern SIZE = Pattern.compile("(?<![0-9.+-])([0-9]{2,4})\\s*[xX×,]\\s*([0-9]{2,4})(?![0-9.])");
	private static final String[] SIZE_KEYS = {
			"nokia-midlet-original-display-size", "nokia-midlet-original-screen-size",
			"sonyericsson-java-display-size", "sonyericsson-java-screen-size", "semc-screen-size",
			"midlet-display-size", "midlet-screen-size", "midlet-resolution", "midlet-native-resolution",
			"j2me-display-size", "j2me-screen-size", "microedition-display-size", "display-size", "screen-size",
			"screen-resolution", "nokia-midlet-display-size", "nokia-midlet-target-display-size"
	};
	private static final String[] AXIS_PREFIXES = {
			"nokia-midlet-original-display-", "sonyericsson-java-display-",
			"midlet-display-", "midlet-screen-", "j2me-screen-", "display-", "screen-"
	};
	private static final String[] ORIENTATION_KEYS = {
			"nokia-midlet-app-orientation", "sonyericsson-java-orientation", "midlet-orientation",
			"midlet-screenmode", "midlet-screen-mode", "screen-orientation", "j2me-orientation"
	};

	private MidletResolutionPolicy() {}

	/** Immutable evidence, including whether dimensions were declared or are a compatibility fallback. */
	public static final class Detection {
		public final int width, height;
		public final boolean declared;
		public final String source;
		private final int orientation; // 0 unspecified, 1 portrait, 2 landscape
		private Detection(int width, int height, boolean declared, String source, int orientation) {
			this.width = width; this.height = height; this.declared = declared; this.source = source;
			this.orientation = orientation;
		}
		public int[] dimensions() { return new int[]{width, height}; }
		/** Orientation metadata is a host-presentation hint; it never changes logical width/height. */
		public String orientationHint() {
			return orientation == 2 ? "landscape" : orientation == 1 ? "portrait" : "";
		}
	}

	/** Only an explicit per-game user action creates this persisted marker; null means automatic. */
	public static final class CustomSize {
		public final int width, height;
		public CustomSize(int width, int height) {
			if (!validSize(width, height)) throw new IllegalArgumentException("Logical resolution must be 64..1280");
			this.width = width; this.height = height;
		}
	}

	public static boolean validSize(int width, int height) {
		return width >= MIN_DIMENSION && width <= MAX_DIMENSION
				&& height >= MIN_DIMENSION && height <= MAX_DIMENSION;
	}

	/** Also validates deserialized markers: malformed saved dimensions revert to auto. */
	public static boolean isAutomatic(CustomSize custom) {
		return custom == null || !validSize(custom.width, custom.height);
	}

	public static int[] effectiveSize(Detection detected, CustomSize custom) {
		return isAutomatic(custom) ? detected.dimensions() : new int[]{custom.width, custom.height};
	}

	/** Replace only the compatibility fallback dimensions; declared metadata remains authoritative. */
	public static Detection withFallback(Detection detection, int width, int height) {
		if (detection == null || detection.declared || !validSize(width, height)) return detection;
		if ((detection.orientation == 2 && width < height)
				|| (detection.orientation == 1 && width > height)) {
			int swap = width; width = height; height = swap;
		}
		return new Detection(width, height, false, detection.source, detection.orientation);
	}

	public static int[] parseSize(String value) {
		if (value == null) return null;
		Matcher match = SIZE.matcher(value);
		if (!match.find()) return null;
		int width = Integer.parseInt(match.group(1)), height = Integer.parseInt(match.group(2));
		// Multiple pairs describe a capability list, not one native display.
		if (match.find() || !validSize(width, height)) return null;
		return new int[]{width, height};
	}

	public static Detection detect(Map<String, String> attributes, String title) {
		Map<String, String> attrs = new LinkedHashMap<>();
		if (attributes != null) for (Map.Entry<String, String> entry : attributes.entrySet()) {
			if (entry.getKey() != null && entry.getValue() != null)
				attrs.put(entry.getKey().trim().toLowerCase(Locale.ROOT), entry.getValue().trim());
		}
		int[] size = null;
		String source = null;
		for (String key : SIZE_KEYS) if ((size = parseSize(attrs.get(key))) != null) { source = key; break; }
		if (size == null) for (String prefix : AXIS_PREFIXES) {
			int width = parseAxis(attrs.get(prefix + "width")), height = parseAxis(attrs.get(prefix + "height"));
			if (validSize(width, height)) { size = new int[]{width, height}; source = prefix + "width/height"; break; }
		}
		if (size == null) {
			size = parseSize(attrs.get("midlet-name"));
			if (size != null) source = "midlet-name";
		}
		if (size == null && (size = parseSize(title)) != null) source = "title";
		boolean declared = size != null;
		if (size == null) { size = new int[]{240, 320}; source = "fallback"; }
		int declaredOrientation = 0;
		for (String key : ORIENTATION_KEYS) {
			String orientation = attrs.get(key);
			if (orientation == null) continue;
			boolean landscape = "landscape".equalsIgnoreCase(orientation);
			boolean portrait = "portrait".equalsIgnoreCase(orientation);
			if (!landscape && !portrait) continue; // auto/sensor and lists do not declare an orientation
			declaredOrientation = landscape ? 2 : 1;
			// Upstream JL-Mod treats declared display size as the MIDlet's logical
			// coordinate system. Orientation is separate metadata and must not rewrite
			// those coordinates: some JARs ship stale/contradictory orientation tags.
			// Only orient the compatibility fallback when no game size was declared.
			if (!declared && ((landscape && size[0] < size[1]) || (portrait && size[0] > size[1]))) {
				int swap = size[0]; size[0] = size[1]; size[1] = swap;
			}
			source += ";" + key;
			break;
		}
		return new Detection(size[0], size[1], declared, source, declaredOrientation);
	}

	private static int parseAxis(String value) {
		if (value == null || !value.matches("[0-9]{2,4}")) return 0;
		return Integer.parseInt(value);
	}

	/** Installer merges JAD attributes into converted.dex.conf; they override the original JAR manifest. */
	public static Detection detectInstalled(File appDir, String title) {
		Map<String, String> attributes = new LinkedHashMap<>();
		try (ZipFile jar = new ZipFile(new File(appDir, "res.jar"))) {
			ZipEntry entry = jar.getEntry("META-INF/MANIFEST.MF");
			if (entry != null) try (InputStream input = jar.getInputStream(entry)) { attributes.putAll(readAttributes(input)); }
		} catch (IOException ignored) { /* Converted descriptor may still supply complete metadata. */ }
		try (InputStream input = new FileInputStream(new File(appDir, "converted.dex.conf"))) {
			attributes.putAll(readAttributes(input));
		} catch (IOException ignored) { /* Explicit fallback when metadata is missing/unreadable. */ }
		return detect(attributes, title);
	}

	/** Bounded UTF-8 manifest/JAD reader; unfolds standard continuation lines and ignores named sections. */
	public static Map<String, String> readAttributes(InputStream input) throws IOException {
		BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
		Map<String, String> attrs = new LinkedHashMap<>();
		String previous = null;
		int chars = 0;
		StringBuilder line = new StringBuilder();
		// Read character by character so an untrusted single line cannot allocate without a bound.
		for (int c; (c = reader.read()) != -1;) {
			if (++chars > MAX_METADATA_CHARS) throw new IOException("MIDlet metadata exceeds limit");
			if (c == '\r') continue;
			if (c != '\n') { line.append((char)c); continue; }
			String text = line.toString(); line.setLength(0);
			if (text.isEmpty()) break;
			previous = addAttribute(attrs, previous, text);
		}
		if (line.length() > 0) addAttribute(attrs, previous, line.toString());
		return Collections.unmodifiableMap(attrs);
	}

	private static String addAttribute(Map<String, String> attrs, String previous, String line) {
		if (line.charAt(0) == '\ufeff') line = line.substring(1);
		if (line.startsWith(" ") && previous != null) {
			attrs.put(previous, attrs.get(previous) + line.substring(1));
			return previous;
		}
		int colon = line.indexOf(':');
		if (colon <= 0) return null;
		String key = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
		attrs.put(key, line.substring(colon + 1).trim());
		return key;
	}
}
