package com.nokia.ultra.wie;

/** Per-title simulation-clock speed values shared by settings and the reference WIE core. */
public final class WieSpeedPolicy {
    public static final int MIN_TENTHS = 1;
    public static final int MAX_TENTHS = 40;
    public static final int DEFAULT_TENTHS = 10;
    public static final int[] PRESET_TENTHS = {5, 10, 15, 20, 30, 40};
    public static final int MIN_WORK_BUDGET_MS = 1;
    public static final int MAX_WORK_BUDGET_MS = 20;
    public static final int DEFAULT_WORK_BUDGET_MS = 20;

    private WieSpeedPolicy() {}

    public static int normalizeWorkBudgetMs(int milliseconds) {
        return Math.max(MIN_WORK_BUDGET_MS, Math.min(MAX_WORK_BUDGET_MS, milliseconds));
    }

    public static int normalizeTenths(int tenths) {
        return Math.max(MIN_TENTHS, Math.min(MAX_TENTHS, tenths));
    }

    public static int fromSpeed(float speed) {
        if (!Float.isFinite(speed)) return DEFAULT_TENTHS;
        return normalizeTenths(Math.round(speed * 10));
    }

    public static float toSpeed(int tenths) {
        return normalizeTenths(tenths) / 10.0f;
    }
}
