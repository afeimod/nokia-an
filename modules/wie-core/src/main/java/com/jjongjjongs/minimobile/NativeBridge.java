package com.jjongjjongs.minimobile;

/** Compatibility declaration for the JNI ABI shipped in the user-provided reference APK. */
public final class NativeBridge {
  static { System.loadLibrary("wie_android"); }
  private NativeBridge() {}

  public static native String nativeStart(byte[] packageBytes, String runtimeDirectory, String deviceModel);
  public static native String nativeTick(int instructionBudget);
  public static native short[] nativeFrame();
  /** WIE reference wire code (0..21); see WieKey. Android KEYCODEs are incompatible. */
  public static native void nativeKey(int wieKeyCode, int pressed);
  public static native void nativePointer(int action, int x, int y);
  public static native void nativeSetSpeed(float speed);
  /** Returns the reference core's current native-sleep hint in milliseconds. */
  public static native int nativeSleepHintMs();
  public static native void nativeSetTouch(int enabled);
  public static native String nativeLastError();
  /** Read-only package/container summary from the same native loader. */
  public static native String nativeInspect(byte[] packageBytes);
  public static native String nativeLog();
  public static native long nativeGuestProgress();
  public static native int nativeRunning();
  /** A stopped guest requested its own exit; this is not a runtime fault. */
  public static native int nativeExitedByTitle();
  public static native void nativeStop();
  public static native byte[] nativeRenderAudio(int stereoFrames);
  public static native byte[] nativePollOutput();
}
