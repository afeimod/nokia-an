import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import ru.playsoftware.j2meloader.config.MidletResolutionPolicy;
import ru.playsoftware.j2meloader.config.MidletResolutionPolicy.CustomSize;
import ru.playsoftware.j2meloader.config.MidletResolutionPolicy.Detection;

/** Focused host tests: javac/java with Gson; no Android runtime or Gradle build needed. */
public final class MidletResolutionPolicyTest {
    private static int checks;
    private static final Gson GSON = new Gson();
    // Same persisted marker contract as ProfileModel, excluding its Android UI dependencies.
    private static final class Profile {
        @SerializedName("ScreenWidth") int width;
        @SerializedName("ScreenHeight") int height;
        @SerializedName("InlineCanvasResolution") CustomSize custom;
    }
    private static void check(boolean condition) {
        checks++;
        if (!condition) throw new AssertionError("check " + checks);
    }
    private static void size(int width, int height, int[] actual) {
        check(Arrays.equals(new int[]{width, height}, actual));
    }
    private static Detection detect(String key, String value) {
        return MidletResolutionPolicy.detect(Collections.singletonMap(key, value), "Game");
    }
    private static void parsing() {
        for (String separator : new String[]{"x", "X", "×", ","}) {
            size(320, 240, MidletResolutionPolicy.parseSize(" 320 " + separator + " 240 "));
        }
        for (String invalid : new String[]{null, "", "0x320", "63x320", "240x1281", "240x99999999",
                "99999240x320", "240x32000000", "240x320,320x240", "240", "-1x320", "-240x320",
                "+240x320", "240.0x320", "240x320.5", "no screen"}) {
            check(MidletResolutionPolicy.parseSize(invalid) == null);
        }
        size(64, 1280, MidletResolutionPolicy.parseSize("64x1280"));
        for (String key : new String[]{"Nokia-MIDlet-Original-Display-Size", "SonyEricsson-Java-Display-Size",
                "SonyEricsson-Java-Screen-Size", "MIDlet-Display-Size", "MIDlet-Screen-Size",
                "MIDlet-Resolution", "J2ME-Screen-Size", "Nokia-MIDlet-Target-Display-Size"}) {
            Detection result = detect(key, "176,220");
            size(176, 220, result.dimensions());
            check(result.declared);
        }
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("Nokia-MIDlet-Target-Display-Size", "360x640");
        attrs.put("Nokia-MIDlet-Original-Display-Size", "176x208");
        attrs.put("MIDlet-Name", "Game 480x800");
        size(176, 208, MidletResolutionPolicy.detect(attrs, "Host 320x240").dimensions());
        attrs.put("Nokia-MIDlet-Original-Display-Size", "bad");
        size(360, 640, MidletResolutionPolicy.detect(attrs, "Host 320x240").dimensions());
        attrs.clear(); attrs.put(" mIDLET-Screen-WIDTH ", "320"); attrs.put("midlet-screen-height", "240");
        size(320, 240, MidletResolutionPolicy.detect(attrs, null).dimensions());
        size(176, 220, MidletResolutionPolicy.detect(null, "Game [176x220]").dimensions());
        Detection unknown = MidletResolutionPolicy.detect(
                Collections.singletonMap("MIDlet-Icon", "480x800.png"), "Unknown");
        size(240, 320, unknown.dimensions()); check(!unknown.declared); check("fallback".equals(unknown.source));
        Detection hostFallback = MidletResolutionPolicy.withFallback(unknown, 360, 640);
        size(360, 640, hostFallback.dimensions()); check(!hostFallback.declared);
        size(360, 640, MidletResolutionPolicy.effectiveSize(hostFallback, null));
        Detection declaredFallback = MidletResolutionPolicy.withFallback(
                detect("MIDlet-Screen-Size", "240x320"), 360, 640);
        size(240, 320, declaredFallback.dimensions()); check(declaredFallback.declared);
        Detection invalidFallback = MidletResolutionPolicy.withFallback(unknown, 32, 640);
        size(240, 320, invalidFallback.dimensions());
        size(240, 320, detect("MIDlet-Description", "Icon 480x800").dimensions());
    }
    private static void orientations() {
        for (String key : new String[]{"Nokia-MIDlet-App-Orientation", "SonyEricsson-Java-Orientation",
                "MIDlet-Orientation", "MIDlet-ScreenMode"}) {
            Map<String, String> attrs = new LinkedHashMap<>();
            attrs.put("MIDlet-Screen-Size", "240x320"); attrs.put(key, "Landscape");
            // Declared MIDlet coordinates stay authoritative; orientation tags must not
            // reinterpret or transpose the logical raster.
            size(240, 320, MidletResolutionPolicy.detect(attrs, null).dimensions());
            check("landscape".equals(MidletResolutionPolicy.detect(attrs, null).orientationHint()));
            attrs.put("MIDlet-Screen-Size", "320x240");
            size(320, 240, MidletResolutionPolicy.detect(attrs, null).dimensions());
            attrs.put(key, "portrait");
            Detection portrait = MidletResolutionPolicy.detect(attrs, null);
            size(320, 240, portrait.dimensions());
            check("portrait".equals(portrait.orientationHint()));
        }
        Detection orientedFallback = detect("Nokia-MIDlet-App-Orientation", "landscape");
        size(320, 240, orientedFallback.dimensions()); check(!orientedFallback.declared);
        Detection orientedHostFallback = MidletResolutionPolicy.withFallback(orientedFallback, 360, 640);
        size(640, 360, orientedHostFallback.dimensions());
        check(!orientedHostFallback.declared);
        size(640, 360, MidletResolutionPolicy.withFallback(orientedHostFallback, 360, 640).dimensions());
        size(360, 640, MidletResolutionPolicy.withFallback(
                detect("MIDlet-Orientation", "portrait"), 640, 360).dimensions());
        size(208, 176, MidletResolutionPolicy.withFallback(
                detect("MIDlet-Orientation", "auto"), 208, 176).dimensions());
        size(320, 240, MidletResolutionPolicy.effectiveSize(
                orientedHostFallback, new CustomSize(320, 240)));
        size(240, 320, detect("MIDlet-Orientation", "landscape,portrait").dimensions());
        size(240, 320, detect("MIDlet-Orientation", "auto").dimensions());
        size(640, 360, detect("MIDlet-Screen-Size", "640x360").dimensions());
    }
    private static Map<String, String> read(String value) throws IOException {
        return MidletResolutionPolicy.readAttributes(new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8)));
    }
    private static void metadata() throws Exception {
        Map<String, String> attrs = read("\ufeffMIDlet-Name: Test\r\nNokia-MIDlet-Original-Display-Size: 320,\r\n 240\r\n\r\nName: icon.png\r\nMIDlet-Screen-Size: 800x480\r\n");
        size(320, 240, MidletResolutionPolicy.detect(attrs, null).dimensions());
        check(!attrs.containsKey("midlet-screen-size"));
        Path app = Files.createTempDirectory("midlet-resolution-metadata-");
        try {
            try (OutputStream file = Files.newOutputStream(app.resolve("res.jar")); ZipOutputStream jar = new ZipOutputStream(file)) {
                jar.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
                jar.write("Manifest-Version: 1.0\nMIDlet-Screen-Size: 176x208\n\n".getBytes(StandardCharsets.UTF_8));
                jar.closeEntry();
                jar.putNextEntry(new ZipEntry("icon320x240.png")); jar.write(new byte[]{1,2,3}); jar.closeEntry();
            }
            size(176, 208, MidletResolutionPolicy.detectInstalled(app.toFile(), null).dimensions());
            Files.write(app.resolve("converted.dex.conf"), "MIDlet-Screen-Size: 360x640\nSonyEricsson-Java-Orientation: landscape\n".getBytes(StandardCharsets.UTF_8));
            size(360, 640, MidletResolutionPolicy.detectInstalled(app.toFile(), null).dimensions());
            Files.write(app.resolve("converted.dex.conf"), new byte[300000]);
            size(176, 208, MidletResolutionPolicy.detectInstalled(app.toFile(), null).dimensions());
        } finally {
            Files.deleteIfExists(app.resolve("converted.dex.conf")); Files.deleteIfExists(app.resolve("res.jar")); Files.delete(app);
        }
        try {
            read(new String(new char[300000]).replace('\0', 'x'));
            throw new AssertionError("Unbounded metadata accepted");
        } catch (IOException expected) { checks++; }
    }
    private static Profile reload(Path file) throws IOException {
        return GSON.fromJson(new String(Files.readAllBytes(file), StandardCharsets.UTF_8), Profile.class);
    }
    private static void save(Path file, Profile profile) throws IOException {
        Files.write(file, GSON.toJson(profile).getBytes(StandardCharsets.UTF_8));
    }
    private static void isolation() throws Exception {
        Detection gameA = detect("MIDlet-Screen-Size", "176x208"), gameB = detect("MIDlet-Screen-Size", "640x360");
        Path dir = Files.createTempDirectory("midlet-resolution-profiles-");
        Path pathA = dir.resolve("game-a.json"), pathB = dir.resolve("game-b.json");
        try {
            // Legacy global-seeded dimensions are not evidence of an explicit per-game choice.
            Profile a = GSON.fromJson("{\"ScreenWidth\":480,\"ScreenHeight\":800}", Profile.class);
            Profile b = GSON.fromJson("{\"ScreenWidth\":480,\"ScreenHeight\":800}", Profile.class);
            check(MidletResolutionPolicy.isAutomatic(a.custom));
            size(176, 208, MidletResolutionPolicy.effectiveSize(gameA, a.custom));
            size(640, 360, MidletResolutionPolicy.effectiveSize(gameB, b.custom));
            a.custom = new CustomSize(320, 240); save(pathA, a); save(pathB, b);
            a = reload(pathA); b = reload(pathB);
            check(!MidletResolutionPolicy.isAutomatic(a.custom)); check(MidletResolutionPolicy.isAutomatic(b.custom));
            size(320, 240, MidletResolutionPolicy.effectiveSize(gameA, a.custom));
            size(640, 360, MidletResolutionPolicy.effectiveSize(gameB, b.custom));
            b.custom = new CustomSize(360, 640); save(pathB, b);
            size(320, 240, MidletResolutionPolicy.effectiveSize(gameA, reload(pathA).custom));
            a.custom = null; save(pathA, a);
            check(MidletResolutionPolicy.isAutomatic(reload(pathA).custom));
            size(176, 208, MidletResolutionPolicy.effectiveSize(gameA, reload(pathA).custom));
            size(360, 640, MidletResolutionPolicy.effectiveSize(gameB, reload(pathB).custom));
            Profile corrupt = GSON.fromJson("{\"InlineCanvasResolution\":{\"width\":0,\"height\":9000}}", Profile.class);
            check(MidletResolutionPolicy.isAutomatic(corrupt.custom));
            size(640, 360, MidletResolutionPolicy.effectiveSize(gameB, corrupt.custom));
            int[] result = MidletResolutionPolicy.effectiveSize(gameB, null); result[0] = 1;
            size(640, 360, gameB.dimensions());
        } finally { Files.deleteIfExists(pathA); Files.deleteIfExists(pathB); Files.delete(dir); }
        try { new CustomSize(63, 320); throw new AssertionError("Invalid override accepted"); }
        catch (IllegalArgumentException expected) { checks++; }
    }
    public static void main(String[] args) throws Exception {
        parsing(); orientations(); metadata(); isolation();
        System.out.println("MidletResolutionPolicyTest: " + checks + " checks passed");
    }
}
