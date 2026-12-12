package com.nokia.ultra.wie;

import android.graphics.Bitmap;

/**
 * Small Java facade for the native WIE runtime. All methods must be called
 * from one HandlerThread; PortableGameView's engine thread satisfies this.
 */
public final class WieCore implements AutoCloseable {
    private static final WieKey[] KEYS = WieKey.values();
    private static final int VALID_KEY_MASK;
    static {
        int mask = 0;
        for (WieKey key : KEYS) mask |= key.bits;
        VALID_KEY_MASK = mask;
    }

    private static final int MAX_AUDIO_SCRATCH_SAMPLES = 16 * 1024;

    private boolean loaded;
    private int width;
    private int height;
    private int pressedBits;
    private int[] pixels;
    private short[] monoAudioScratch;
    private Bitmap bitmap;
    private String packagePath;
    private String dataDir;
    private float simulationSpeed = 1.0f;
    private int workBudgetMs = WieSpeedPolicy.DEFAULT_WORK_BUDGET_MS;
    private String lastError = "";

    /**
     * Loads a package path and uses dataDir for persistent guest files and RMS.
     * Returns false and records {@link #getLastError()} on failure.
     */
    public boolean load(String zip, String dataDir, int requestedWidth, int requestedHeight) {
        close();
        if (!WieNative.load(zip, dataDir, requestedWidth, requestedHeight)) {
            loaded = false;
            lastError = WieNative.lastError();
            return false;
        }
        width = WieNative.width();
        height = WieNative.height();
        if (width <= 0 || height <= 0) {
            lastError = "WIE returned invalid framebuffer size: " + width + "x" + height;
            WieNative.close();
            return false;
        }
        long pixelCount = (long) width * (long) height;
        if (pixelCount <= 0L || pixelCount > Integer.MAX_VALUE) {
            lastError = "WIE returned invalid framebuffer size: " + width + "x" + height;
            WieNative.close();
            return false;
        }
        pixels = new int[(int) pixelCount];
        bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        pressedBits = 0;
        loaded = true;
        packagePath = zip;
        this.dataDir = dataDir;
        WieNative.setWorkBudgetMs(workBudgetMs);
        WieNative.setSpeed(simulationSpeed);
        lastError = "";
        return true;
    }

    public void setWorkBudgetMs(int milliseconds) {
        workBudgetMs = WieSpeedPolicy.normalizeWorkBudgetMs(milliseconds);
        if (loaded) WieNative.setWorkBudgetMs(workBudgetMs);
    }

    public int workBudgetMs() { return workBudgetMs; }

    public void setSimulationSpeed(float speed) {
        simulationSpeed = WieSpeedPolicy.toSpeed(WieSpeedPolicy.fromSpeed(speed));
        if (loaded) WieNative.setSpeed(simulationSpeed);
    }

    /** Native scheduler hint; -1 means the guest is not sleeping on a timer. */
    public int sleepHintMs() {
        return loaded ? WieNative.sleepHintMs() : -1;
    }

    /** Runs the reference's separate 20ms MIDI rendering pump. */
    public void pumpMidi() {
        if (loaded) WieNative.pumpMidi();
    }

    /** Advances one guest frame and captures any runtime error. */
    public void tick() {
        if (!loaded || !WieNative.isRunning()) return;
        WieNative.tick();
        updateError();
    }

    /** Whether the loaded guest is still executing, including between UI frames. */
    public boolean isRunning() { return loaded && WieNative.isRunning(); }

    /** True only when this guest ended itself without a native runtime error. */
    public boolean exitedByTitle() { return loaded && WieNative.exitedByTitle(); }

    /**
     * Applies the current libretro joypad bitmask. Each changed bit becomes a
     * key down/up event; unchanged bits do not generate repeat events.
     */
    public void input(int libretroBits) {
        if (!loaded) return;
        if (!WieNative.isRunning()) { pressedBits = 0; return; }
        applyInput(libretroBits, WieNative::key);
        updateError();
    }

    interface KeySink { void key(int nativeCode, boolean down); }

    /** Shared transition path; the runtime sink forwards each wire code to nativeKey unchanged. */
    void applyInput(int libretroBits, KeySink sink) {
        int nextBits = libretroBits & VALID_KEY_MASK;
        int changed = pressedBits ^ nextBits;
        for (WieKey key : KEYS) {
            if ((changed & key.bits) != 0) {
                sink.key(key.nativeCode, (nextBits & key.bits) != 0);
            }
        }
        pressedBits = nextBits;
    }

    /** Copies the current native image into a reused ARGB_8888 Bitmap. */
    public Bitmap frame() {
        if (!loaded) return null;
        if (!WieNative.isRunning()) return bitmap; // Keep the title's final instruction screen.
        WieNative.getFrameBuffer(pixels);
        updateError();
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
        return bitmap;
    }

    public int width() {
        return loaded ? WieNative.width() : 0;
    }

    public int height() {
        return loaded ? WieNative.height() : 0;
    }

    public String getLastError() {
        return lastError;
    }

    /**
     * Reads PCM into the host engine's stereo buffer and returns stereo frames.
     * Native PCM remains interleaved; mono samples are duplicated to both sides.
     */
    public int readAudio(short[] samples) {
        if (!loaded || samples == null) {
            return 0;
        }
        int channels = WieNative.audioChannelCount();
        if (channels == 2) {
            int frameCount = WieNative.readAudio(samples);
            updateError();
            return frameCount;
        }
        if (channels != 1) {
            return 0;
        }

        int frameCapacity = Math.min(samples.length / 2, MAX_AUDIO_SCRATCH_SAMPLES / 2);
        if (frameCapacity == 0) {
            return 0;
        }
        int scratchLength = frameCapacity;
        if (monoAudioScratch == null || monoAudioScratch.length != scratchLength) {
            monoAudioScratch = new short[scratchLength];
        }
        int frameCount = WieNative.readAudio(monoAudioScratch);
        updateError();
        frameCount = Math.max(0, Math.min(frameCount, frameCapacity));
        for (int frame = 0; frame < frameCount; frame++) {
            short value = monoAudioScratch[frame];
            int sampleIndex = frame * 2;
            samples[sampleIndex] = value;
            samples[sampleIndex + 1] = value;
        }
        return frameCount;
    }

    public int audioSampleRate() {
        return loaded ? WieNative.audioSampleRate() : 0;
    }

    public int audioChannelCount() {
        return loaded ? WieNative.audioChannelCount() : 0;
    }

    public boolean midiAudioSupported() {
        return WieNative.midiAudioSupported();
    }

    /** WIE has no save-state API; guest persistence comes from its RMS/filesystem. */
    public boolean supportsSaveState() {
        return false;
    }

    /**
     * Native display size is fixed at load time. Close and load again to apply
     * a new size after the host view changes dimensions.
     */
    public boolean reset(int newWidth, int newHeight) {
        String currentPackage = packagePath;
        String currentDataDir = dataDir;
        if (currentPackage == null || currentDataDir == null) {
            lastError = "Load a WIE package before resetting the runtime";
            return false;
        }
        return load(currentPackage, currentDataDir, newWidth, newHeight);
    }

    @Override
    public void close() {
        if (loaded) {
            input(0);
        }
        WieNative.close();
        if (bitmap != null && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
        loaded = false;
        width = 0;
        height = 0;
        pressedBits = 0;
        pixels = null;
        bitmap = null;
        lastError = "";
    }

    private void updateError() {
        String nativeError = WieNative.lastError();
        if (nativeError != null && !nativeError.isEmpty()) {
            lastError = nativeError;
        }
    }
}
