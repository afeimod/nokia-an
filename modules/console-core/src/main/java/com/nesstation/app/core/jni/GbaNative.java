package com.nesstation.app.core.jni;
public final class GbaNative {
 private GbaNative() {}
 public static native boolean loadRom(String path); public static native void unload(); public static native void flushSave(); public static native void reset(boolean hard); public static native void runFrame();
 public static native void setPad1(int bits); public static native void setPad2(int bits); public static native boolean saveState(int slot,String path); public static native boolean loadState(int slot,String path);
 public static native boolean getFrameBuffer(int[] pixels); public static native int readAudio(short[] samples); public static native int audioSampleRate(); public static native double videoRefreshRate(); public static native void setPaths(String systemDir,String saveDir); public static native void setSaveName(String name); public static native String lastError();
 public static native int videoWidth(); public static native int videoHeight(); public static native void setVideoFilter(int filter); public static native void setHighQualityScaling(boolean enabled); public static native void setCoreOption(String key,String value); public static native void setRegion(int region);
}
