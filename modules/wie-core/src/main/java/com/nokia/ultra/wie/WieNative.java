package com.nokia.ultra.wie;

import android.graphics.Color;
import android.os.Build;
import com.jjongjjongs.minimobile.MidiSynthBridge;
import com.jjongjjongs.minimobile.NativeBridge;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Adapter for the native ABI carried by the user-supplied Mini Mobile reference APK.
 * Guest tick/poll runs on PortableGameView's emulation HandlerThread; nativeRenderAudio is
 * deliberately pulled concurrently by its dedicated reference-style PCM pump.
 */
public final class WieNative {
    private static volatile int tickBudgetMs = WieSpeedPolicy.DEFAULT_WORK_BUDGET_MS;
    private static final int SAMPLE_RATE = 44_100;
    private static final int CHANNELS = 2;
    private static final int MAX_FRAME_PIXELS = 2_097_152;
    private static final ReferenceAudio referenceAudio = new ReferenceAudio(SAMPLE_RATE);
    private static volatile boolean midiEventsReceived;
    private static final ReferenceAudio.MidiSynth midiSynth = new ReferenceAudio.MidiSynth() {
        private Boolean available;
        public synchronized boolean available() {
            if (available == null) {
                try { available = MidiSynthBridge.nativeAvailable(); }
                catch (RuntimeException | LinkageError failure) { available = false; }
            }
            return available;
        }
        public synchronized byte[] handle(byte[] event) {
            if (!available()) return null;
            try { return MidiSynthBridge.handle(event); }
            catch (RuntimeException | LinkageError failure) { available = false; return null; }
        }
        public synchronized byte[] render(int durationMs) {
            if (!available()) return null;
            try { return MidiSynthBridge.render(durationMs); }
            catch (RuntimeException | LinkageError failure) { available = false; return null; }
        }
        public synchronized void reset() {
            midiEventsReceived = false;
            // Current WIE renders SMAF/MIDI natively. An optional legacy synth
            // must never prevent the core from starting or stop its PCM pump.
            if (Boolean.TRUE.equals(available)) {
                try { MidiSynthBridge.reset(); }
                catch (RuntimeException | LinkageError failure) { available = false; }
            }
        }
    };
    private static int width;
    private static int height;
    private static volatile boolean loaded;
    private static volatile boolean exitedByTitle;
    private static boolean nativeStarted;
    private static volatile String lastError = "";

    private WieNative() {}

    /** The reference bridge expects the complete LGT archive, including app_info. */
    private static byte[] readPackageBytes(File packageFile) throws IOException {
        long size = packageFile.length();
        if (size <= 0 || size > 128L * 1024 * 1024) throw new IOException("WIE package size is invalid: " + size);
        try (InputStream input = new FileInputStream(packageFile)) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream((int) size);
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) bytes.write(buffer, 0, read);
            return bytes.toByteArray();
        }
    }

    /** Starts the reference runtime with the complete carrier package bytes. */
    public static boolean load(String zip, String dataDir, int requestedWidth, int requestedHeight) {
        close();
        if (zip == null || dataDir == null || requestedWidth <= 0 || requestedHeight <= 0) {
            lastError = "Invalid WIE package path, data path, or screen size";
            return false;
        }
        try {
            File runtime = new File(dataDir);
            if (!runtime.exists() && !runtime.mkdirs()) throw new IOException("Cannot create WIE data directory: " + runtime);
            byte[] packageBytes = readPackageBytes(new File(zip));
            width = requestedWidth;
            height = requestedHeight;
            String startError = NativeBridge.nativeStart(packageBytes,
                    runtime.getAbsolutePath(), Build.MODEL == null ? "" : Build.MODEL);
            nativeStarted = true;
            if (NativeBridge.nativeRunning() == 0) {
                lastError = nonEmpty(NativeBridge.nativeLastError(), startError, "Reference WIE runtime refused to start");
                NativeBridge.nativeStop();
                nativeStarted = false;
                width = height = 0;
                return false;
            }
            referenceAudio.reset(midiSynth);
            NativeBridge.nativeSetTouch(0);
            NativeBridge.nativeSetSpeed(1.0f);
            loaded = true;
            lastError = "";
            return true;
        } catch (IOException | RuntimeException | LinkageError failure) {
            lastError = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            try { NativeBridge.nativeStop(); } catch (Throwable ignored) { }
            nativeStarted = false;
            loaded = false;
            return false;
        }
    }

    public static void setSpeed(float speed) {
        if (!loaded) { lastError = "WIE runtime is not loaded"; return; }
        float bounded = WieSpeedPolicy.toSpeed(WieSpeedPolicy.fromSpeed(speed));
        NativeBridge.nativeSetSpeed(bounded);
    }

    public static int sleepHintMs() {
        if (!loaded) return -1;
        return NativeBridge.nativeSleepHintMs();
    }

    public static void setWorkBudgetMs(int milliseconds) {
        tickBudgetMs = WieSpeedPolicy.normalizeWorkBudgetMs(milliseconds);
    }

    public static int workBudgetMs() { return tickBudgetMs; }

    public static void pumpMidi() {
        if (loaded && midiEventsReceived) referenceAudio.renderMidiSlice(midiSynth);
    }

    public static void tick() {
        if (!loaded) return; // Preserve the last terminal status until close/load.
        String result = NativeBridge.nativeTick(tickBudgetMs);
        drainReferencePackets();
        if (NativeBridge.nativeRunning() == 0) recordStopped(result, "WIE guest stopped");
    }

    /** Sends a reference JNI wire code from WieKey, never an Android KEYCODE. */
    public static void key(int key, boolean down) {
        if (!loaded) return;
        NativeBridge.nativeKey(key, down ? 1 : 0);
        if (NativeBridge.nativeRunning() == 0) recordStopped("", "WIE guest stopped after key event");
    }

    /** Read native termination before nativeStop resets its title-exit flag. */
    private static void recordStopped(String result, String fallback) {
        String error = NativeBridge.nativeLastError();
        boolean titleExit = NativeBridge.nativeExitedByTitle() != 0;
        // An explicit error always wins; an empty result alone is not proof of
        // normal completion. Initialisation may deliberately exit once and keep
        // its new data for the player's next launch.
        exitedByTitle = titleExit && (error == null || error.trim().isEmpty())
                && (result == null || result.trim().isEmpty());
        lastError = exitedByTitle ? "" : nonEmpty(error, result, fallback);
        loaded = false;
    }

    public static boolean isRunning() { return loaded; }
    public static boolean exitedByTitle() { return exitedByTitle; }

    /** Reference RGB565 frames contain width and height in the first two shorts. */
    public static void getFrameBuffer(int[] argb) {
        if (!loaded) return;
        if (argb == null) { lastError = "WIE framebuffer is unavailable"; return; }
        if (argb.length < width * height) { lastError = "WIE output framebuffer is undersized"; return; }
        short[] frame = NativeBridge.nativeFrame();
        if (!setDimensions(frame)) return; // Reference bridge may return no newly-published frame; retain last image.
        int outputWidth = width, outputHeight = height;
        int sourceWidth = frame[0] & 0xffff, sourceHeight = frame[1] & 0xffff;
        for (int y = 0; y < outputHeight; y++) {
            int sourceY = (int) ((long) y * sourceHeight / outputHeight);
            for (int x = 0; x < outputWidth; x++) {
                int sourceX = (int) ((long) x * sourceWidth / outputWidth);
                int pixel = frame[2 + sourceY * sourceWidth + sourceX] & 0xffff;
                int r = (pixel >>> 11) & 0x1f;
                int g = (pixel >>> 5) & 0x3f;
                int b = pixel & 0x1f;
                argb[y * outputWidth + x] = Color.rgb((r << 3) | (r >>> 2), (g << 2) | (g >>> 4), (b << 3) | (b >>> 2));
            }
        }
    }

    public static int width() { return loaded ? width : 0; }
    public static int height() { return loaded ? height : 0; }
    public static int audioSampleRate() { return loaded ? SAMPLE_RATE : 0; }
    public static int audioChannelCount() { return loaded ? CHANNELS : 0; }
    public static boolean midiAudioSupported() {
        return midiSynth.available();
    }

    /** Pulls native PCM16 stereo plus the reference packet audio queue. */
    public static int readAudio(short[] samples) {
        if (!loaded || samples == null || samples.length < 2) return 0;
        int requested = Math.min(1024, samples.length / 2);
        byte[] direct = NativeBridge.nativeRenderAudio(requested);
        int directFrames = direct == null ? 0 : Math.min(requested, (direct.length & ~3) / 4);
        int mixedFrames = referenceAudio.read(samples, requested);
        for (int frame = 0; frame < directFrames; frame++) {
            int offset = frame * 2;
            samples[offset] = saturate(samples[offset] + pcm16(direct, frame * 4));
            samples[offset + 1] = saturate(samples[offset + 1] + pcm16(direct, frame * 4 + 2));
        }
        return Math.max(directFrames, mixedFrames);
    }

    public static String lastError() { return lastError == null ? "" : lastError; }

    public static void close() {
        if (nativeStarted) {
            try { NativeBridge.nativeStop(); }
            finally { referenceAudio.reset(midiSynth); }
        }
        nativeStarted = false;
        loaded = false;
        exitedByTitle = false;
        width = height = 0;
        referenceAudio.reset(midiSynth);
    }

    private static int pcm16(byte[] data, int offset) {
        return pcm16(data[offset], data[offset + 1]);
    }

    private static short saturate(int value) {
        return (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, value));
    }

    private static short pcm16(byte low, byte high) {
        return (short) ((low & 0xff) | (high << 8));
    }

    private static boolean setDimensions(short[] frame) {
        if (frame == null || frame.length < 3) return false;
        int w = frame[0] & 0xffff, h = frame[1] & 0xffff;
        long pixels = (long) w * h;
        return w > 0 && h > 0 && pixels <= MAX_FRAME_PIXELS && frame.length == pixels + 2;
    }

    private static String nonEmpty(String... values) {
        for (String value : values) if (value != null && !value.trim().isEmpty()) return value;
        return "WIE runtime failed without a diagnostic";
    }

    private static void drainReferencePackets() {
        for (int i = 0; i < 64; i++) {
            byte[] packet = NativeBridge.nativePollOutput();
            if (packet == null || packet.length == 0) break;
            int kind = packet[0] & 0xff;
            if ((kind == 2 && packet.length < ReferenceAudio.HEADER_BYTES) || (kind >= 3 && kind <= 7))
                midiEventsReceived = true;
            referenceAudio.accept(packet, midiSynth, null);
        }
    }
}
