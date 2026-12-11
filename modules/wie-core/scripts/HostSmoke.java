package com.nokia.ultra.wie;

import com.jjongjjongs.minimobile.NativeBridge;
import java.nio.file.Files;
import java.nio.file.Path;

/** Executes the real current JNI ABI on a host-native build, without Android views. */
public final class HostSmoke {
    private HostSmoke() {}

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) throw new IllegalArgumentException("usage: HostSmoke <data-root> <package.zip>...");
        for (int index = 1; index < args.length; index++) {
            Path game = Path.of(args[index]);
            Path data = Path.of(args[0], "fixture-" + index);
            Files.createDirectories(data);
            int frames = 0, ticks = 0, width = 0, height = 0;
            boolean coloured = false;
            try {
                String result = NativeBridge.nativeStart(Files.readAllBytes(game), data.toString(), "WIE host regression");
                require(NativeBridge.nativeRunning() != 0, "load failed: " + result);
                NativeBridge.nativeSetTouch(0);
                NativeBridge.nativeSetSpeed(1.0f);
                long deadline = System.nanoTime() + 5_000_000_000L;
                boolean pressed = false;
                while (System.nanoTime() < deadline && ticks < 10000) {
                    result = NativeBridge.nativeTick(8);
                    if (NativeBridge.nativeRunning() == 0) {
                        String error = NativeBridge.nativeLastError();
                        require(error.isEmpty() && result.isEmpty(), "guest stopped: " + result + " " + error);
                        break; // A fixture may deliberately exit after its OK command.
                    }
                    short[] frame = NativeBridge.nativeFrame();
                    if (frame != null && frame.length > 2) {
                        width = frame[0] & 0xffff;
                        height = frame[1] & 0xffff;
                        require(width > 0 && height > 0 && frame.length == 2 + width * height, "invalid RGB565 frame header");
                        for (int pixel = 2; pixel < frame.length; pixel++) coloured |= frame[pixel] != 0;
                        frames++;
                    }
                    // Wire 4 is OK in the reference ABI. Android KEYCODE 23 is invalid here.
                    if (!pressed && ticks >= 10 && frames > 0) {
                        NativeBridge.nativeKey(4, 1);
                        NativeBridge.nativeKey(4, 0);
                        pressed = true;
                    }
                    NativeBridge.nativeRenderAudio(256);
                    for (int packet = 0; packet < 64; packet++) {
                        byte[] output = NativeBridge.nativePollOutput();
                        if (output == null || output.length == 0) break;
                    }
                    ticks++;
                    int hint = NativeBridge.nativeSleepHintMs();
                    if (hint > 0) Thread.sleep(Math.min(hint, 16));
                }
                if (Boolean.getBoolean("wie.requireFrames"))
                    require(frames > 0 && coloured, "no non-black guest frame was published");
                require(NativeBridge.nativeLastError().isEmpty(), "runtime error: " + NativeBridge.nativeLastError());
                System.out.println("PASS " + game.getFileName() + ": " + ticks + " ticks, " + frames
                        + " frames, " + width + "x" + height + ", nonBlack=" + coloured
                        + ", JNI start/tick/audio/stop; keys=" + pressed);
            } finally {
                NativeBridge.nativeStop();
            }
        }
    }
}
