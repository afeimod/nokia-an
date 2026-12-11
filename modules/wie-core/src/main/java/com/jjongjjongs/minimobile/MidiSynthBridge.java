package com.jjongjjongs.minimobile;

/** MIDI JNI declarations provided by the matching reference APK libwie_midi.so. */
public final class MidiSynthBridge {
  static { System.loadLibrary("wie_midi"); }
  private MidiSynthBridge() {}
  public static native boolean nativeAvailable();
  private static native byte[] nativeHandle(byte[] event);
  private static native byte[] nativeRender(int frames);
  private static native void nativeReset();
  public static byte[] handle(byte[] event) { return nativeHandle(event); }
  public static byte[] render(int frames) { return nativeRender(frames); }
  public static void reset() { nativeReset(); }
}
