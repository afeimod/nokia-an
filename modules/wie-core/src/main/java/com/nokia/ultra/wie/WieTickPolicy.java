package com.nokia.ultra.wie;

/** Small, deterministic host scheduling policy matching the reference APK's tick driver. */
public final class WieTickPolicy {
    private WieTickPolicy() {}

    /** Returns -1 for an immediate next tick; otherwise returns the bounded sleep in ms. */
    public static int nextDelayMs(long tickDurationMs, boolean inputPending, int sleepHintMs) {
        if (tickDurationMs >= 19 || inputPending) return -1;
        if (sleepHintMs < 0) return 4;
        return Math.min(16, sleepHintMs);
    }
}
