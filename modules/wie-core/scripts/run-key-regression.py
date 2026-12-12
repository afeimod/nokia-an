#!/usr/bin/env python3
"""Run Korean key regressions with javac/java in a private temporary directory.

No Gradle/native build, device, game package, or user data is needed. The JVM
substitutes only Android types and NativeBridge's native boundary; mapping,
WieCore.input and WieNative.key are the production implementations.
"""
import argparse
from pathlib import Path
import subprocess
import sys
import tempfile

MODULE = Path(__file__).resolve().parents[1]
ROOT = MODULE.parents[1]

STUBS = {
    "android/graphics/Bitmap.java": '''package android.graphics;
public class Bitmap {
  public enum Config { ARGB_8888 }
  public static Bitmap createBitmap(int w, int h, Config c) { throw new AssertionError("No graphics in key test"); }
  public void setPixels(int[] p, int o, int s, int x, int y, int w, int h) { throw new AssertionError(); }
  public boolean isRecycled() { return false; }
  public void recycle() { throw new AssertionError(); }
}''',
    "android/graphics/Color.java": '''package android.graphics;
public class Color { public static int rgb(int r, int g, int b) { throw new AssertionError(); } }''',
    "android/os/Build.java": '''package android.os;
public class Build { public static final String MODEL = "key-regression"; }''',
    "com/jjongjjongs/minimobile/NativeBridge.java": '''package com.jjongjjongs.minimobile;
import java.util.ArrayList;
import java.util.List;
public final class NativeBridge {
  public static final List<String> keyEvents = new ArrayList<>();
  public static void nativeKey(int code, int pressed) { keyEvents.add(code + ":" + pressed); }
  public static int nativeRunning() { return 1; }
  public static int nativeExitedByTitle() { return 0; }
  public static String nativeLastError() { return ""; }
  public static String nativeStart(byte[] bytes, String dir, String model) { throw new AssertionError("No guest data"); }
  public static void nativeStop() { throw new AssertionError("No native runtime"); }
  public static String nativeTick(int n) { throw new AssertionError(); }
  public static short[] nativeFrame() { throw new AssertionError(); }
  public static byte[] nativeRenderAudio(int n) { throw new AssertionError(); }
  public static byte[] nativePollOutput() { throw new AssertionError(); }
  public static void nativeSetTouch(int n) { throw new AssertionError(); }
  public static void nativeSetSpeed(float n) { throw new AssertionError(); }
  public static int nativeSleepHintMs() { return -1; }
}''',
}


def run(args):
    subprocess.run([str(a) for a in args], cwd=ROOT, check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--junit", type=Path, help="Optional JUnit 4 jar to run the committed regression suites too")
    parser.add_argument("--hamcrest", type=Path, help="Hamcrest jar required with --junit")
    args = parser.parse_args()
    if bool(args.junit) != bool(args.hamcrest):
        parser.error("--junit and --hamcrest must be supplied together")
    run([sys.executable, MODULE / "scripts/verify-key-abi.py"])
    # TemporaryDirectory owns this exact newly-created path and only its own files.
    with tempfile.TemporaryDirectory(prefix="wie-key-regression-") as directory:
        work = Path(directory)
        sources = []
        for name, source in STUBS.items():
            file = work / name
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_text(source)
            sources.append(file)
        sources.extend(MODULE / "src/main/java/com/nokia/ultra/wie" / name for name in
                       ("WieKey.java", "WieCore.java", "WieNative.java", "WieSpeedPolicy.java", "WieTickPolicy.java", "ReferenceAudio.java"))
        sources.append(MODULE / "src/main/java/com/jjongjjongs/minimobile/MidiSynthBridge.java")
        sources.extend(ROOT / "app/src/main/java/com/nokia/ultra" / name for name in
                       ("PortableKeyMapping.java", "KeyMap.java", "HandsetModel.java"))
        sources.append(MODULE / "scripts/KeyAbiSmoke.java")
        classes = work / "classes"
        compile_args = ["javac", "-encoding", "UTF-8", "-d", classes]
        if args.junit:
            compile_args.extend(["-cp", args.junit.resolve()])
            sources.extend([ROOT / "app/src/test/java/com/nokia/ultra/PortableKeyMappingTest.java",
                            MODULE / "src/test/java/com/nokia/ultra/wie/WieCoreKeyMappingTest.java",
                            MODULE / "src/test/java/com/nokia/ultra/wie/WieSpeedPolicyTest.java",
                            MODULE / "src/test/java/com/nokia/ultra/wie/WieTickPolicyTest.java"])
        run([*compile_args, *sources])
        run(["java", "-cp", classes, "com.nokia.ultra.KeyAbiSmoke"])
        if args.junit:
            run(["java", "-cp", f"{classes}:{args.junit.resolve()}:{args.hamcrest.resolve()}",
                 "org.junit.runner.JUnitCore", "com.nokia.ultra.PortableKeyMappingTest",
                 "com.nokia.ultra.wie.WieCoreKeyMappingTest"])


if __name__ == "__main__":
    main()
