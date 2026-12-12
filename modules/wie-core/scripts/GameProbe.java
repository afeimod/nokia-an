package com.nokia.ultra.wie;

import com.jjongjjongs.minimobile.NativeBridge;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;

/** Real current-core diagnostics. Frame/PCM evidence is recorded without Android substitutes. */
public final class GameProbe {
    public static void main(String[] args) throws Exception {
        Path game = Path.of(args[0]), output = Path.of(args[1]);
        int seconds = Integer.parseInt(args[2]);
        // Optional startMs:wireKey:durationMs entries replace the default OK pulses.
        // An explicit empty schedule records startup without navigating the game.
        String schedule = args.length > 3 ? args[3] : null;
        java.util.List<long[]> presses = new java.util.ArrayList<>();
        if (schedule != null && !schedule.isEmpty()) for (String item : schedule.split(",")) {
            String[] fields = item.split(":");
            if (fields.length != 3) throw new IllegalArgumentException("startMs:wireKey:durationMs");
            long at = Long.parseLong(fields[0]), wire = Long.parseLong(fields[1]), duration = Long.parseLong(fields[2]);
            if (at < 0 || wire < 0 || wire > 21 || duration < 1) throw new IllegalArgumentException(item);
            presses.add(new long[] { at, wire, duration });
        }
        Files.createDirectories(output);
        Files.writeString(output.resolve("inspect.txt"), NativeBridge.nativeInspect(Files.readAllBytes(game)));
        String started = NativeBridge.nativeStart(Files.readAllBytes(game), output.resolve("data").toString(), "KTF2 regression");
        Files.writeString(output.resolve("start.txt"), started);
        if (NativeBridge.nativeRunning() == 0) throw new IllegalStateException(started + NativeBridge.nativeLastError());
        NativeBridge.nativeSetTouch(0);
        NativeBridge.nativeSetSpeed(1.0f);
        AtomicBoolean active = new AtomicBoolean(true);
        AtomicLong nonZero = new AtomicLong(), audioBytes = new AtomicLong(), audioPeak = new AtomicLong();
        ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        Thread audio = new Thread(() -> {
            long next = System.nanoTime();
            while (active.get()) {
                byte[] samples = NativeBridge.nativeRenderAudio(256);
                if (samples != null) {
                    audioBytes.addAndGet(samples.length);
                    pcm.writeBytes(samples);
                    for (int i = 0; i + 1 < samples.length; i += 2) {
                        int sample = (short)((samples[i] & 255) | (samples[i + 1] << 8));
                        if (sample != 0) nonZero.incrementAndGet();
                        audioPeak.accumulateAndGet(Math.abs(sample), Math::max);
                    }
                }
                next += 256L * 1_000_000_000L / 44100;
                long remaining = next - System.nanoTime();
                if (remaining > 0) try { Thread.sleep(remaining / 1_000_000, (int)(remaining % 1_000_000)); }
                catch (InterruptedException e) { break; }
            }
        }, "probe-audio");
        audio.start();
        int frames = 0, ticks = 0, key = -1, packetCount = 0;
        int[] opcodes = new int[256];
        Set<Integer> frameHashes = new HashSet<>();
        long begin = System.nanoTime(), snapshot = 0;
        String error = "";
        try {
            while ((System.nanoTime() - begin) / 1e9 < seconds && NativeBridge.nativeRunning() != 0) {
                long ms = (System.nanoTime() - begin) / 1_000_000L;
                // Sustain a real press for 160 ms, spaced two seconds apart, then
                // tick through release. Zero-time down/up can vanish in polled guest input.
                int phase = (int)(ms % 2000);
                int planned = schedule == null && ms >= 3000 && phase < 160 ? 4 : -1;
                for (long[] press : presses) if (ms >= press[0] && ms < press[0] + press[2]) {
                    planned = (int) press[1];
                    break;
                }
                if (planned != key) {
                    if (key >= 0) NativeBridge.nativeKey(key, 0);
                    if (planned >= 0) NativeBridge.nativeKey(planned, 1);
                    System.out.println("input " + ms + " ms: " + key + " -> " + planned);
                    key = planned;
                }
                String result = NativeBridge.nativeTick(8);
                if (!result.isEmpty()) error = result;
                short[] frame = NativeBridge.nativeFrame();
                if (frame != null && frame.length > 2) {
                    int width = frame[0] & 65535, height = frame[1] & 65535;
                    if (width * height + 2 != frame.length) throw new IllegalStateException("bad frame");
                    frames++;
                    int hash = java.util.Arrays.hashCode(frame);
                    frameHashes.add(hash);
                    if (ms >= snapshot) {
                        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
                            int pixel = frame[2 + y * width + x] & 65535;
                            int r = pixel >> 11, g = (pixel >> 5) & 63, b = pixel & 31;
                            image.setRGB(x, y, ((r << 3 | r >> 2) << 16) | ((g << 2 | g >> 4) << 8) | (b << 3 | b >> 2));
                        }
                        ImageIO.write(image, "png", output.resolve(String.format("frame-%05d.png", ms)).toFile());
                        snapshot = ms + 2000;
                    }
                }
                for (int i = 0; i < 64; i++) {
                    byte[] packet = NativeBridge.nativePollOutput();
                    if (packet == null || packet.length == 0) break;
                    opcodes[packet[0] & 255]++; packetCount++;
                }
                ticks++;
                int hint = NativeBridge.nativeSleepHintMs();
                if (hint > 0) Thread.sleep(Math.min(hint, 16));
            }
            String report = "{\n  \"ticks\": " + ticks + ",\n  \"frames\": " + frames
                + ",\n  \"distinctFrames\": " + frameHashes.size() + ",\n  \"running\": " + (NativeBridge.nativeRunning() != 0)
                + ",\n  \"exitedByTitle\": " + (NativeBridge.nativeExitedByTitle() != 0)
                + ",\n  \"guestProgress\": " + NativeBridge.nativeGuestProgress()
                + ",\n  \"audioBytes\": " + audioBytes.get() + ",\n  \"nonZeroPcmSamples\": " + nonZero.get()
                + ",\n  \"audioPeak\": " + audioPeak.get() + ",\n  \"packets\": " + packetCount
                + ",\n  \"opcodes\": " + java.util.Arrays.toString(opcodes) + "\n}\n";
            Files.writeString(output.resolve("result.json"), report);
            Files.writeString(output.resolve("error.txt"), error + "\n" + NativeBridge.nativeLastError());
            Files.writeString(output.resolve("native.log"), NativeBridge.nativeLog());
            System.out.println(game.getFileName() + "\n" + report);
        } finally {
            active.set(false); audio.join(2000);
            Files.write(output.resolve("audio.pcm"), pcm.toByteArray());
            NativeBridge.nativeStop();
        }
    }
}
