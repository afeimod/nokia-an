package com.nesstation.app.core.jni;

/** Raw JNI declarations kept at the original NesStation binary package. */
public final class NesNative {
    private NesNative() {}
    public static native boolean loadRom(String path);
    public static native void unload();
    public static native void reset(boolean hard);
    public static native void runFrame();
    public static native void setPad1(int bits);
    public static native void setPad2(int bits);
    public static native boolean saveState(int slot, String path);
    public static native boolean loadState(int slot, String path);
    public static native boolean getFrameBuffer(int[] pixels);
    public static native int readAudio(short[] samples);
    public static native int audioSampleRate();
    public static native void setPaths(String systemDir, String saveDir);
    public static native void setSaveName(String name);
    public static native String lastError();
    public static native int videoWidth();
    public static native int videoHeight();
    public static native void setVideoFilter(int filter);
    public static native void setHighQualityScaling(boolean enabled);
    public static native void setCoreOption(String key, String value);
    public static native void setRegion(int region);
    public static native double videoRefreshRate();
    public static native int diskCount();
    public static native int diskSide();
    public static native boolean diskInserted();
    public static native boolean setDiskInserted(boolean inserted);
    public static native boolean setDiskSide(int side);
}
