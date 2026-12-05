package com.nokia.ultra;

/** Pure Java selection policy for one subscription; no cross-SIM or strongest-radio fallback. */
final class CellularSignalPolicy {
  enum Radio {
    UNKNOWN,
    GSM,
    WCDMA,
    TD_SCDMA,
    CDMA,
    LTE,
    NR
  }

  static final class Reading {
    final Radio radio;
    final int level;
    final boolean valid;

    Reading(Radio radio, int level, boolean valid) {
      this.radio = radio;
      this.level = level;
      this.valid = valid;
    }
  }

  private CellularSignalPolicy() {}

  static int normalize(int level) {
    return level >= 0 && level <= 4 ? level : -1;
  }

  static int select(int systemLevel, Radio servingRadio, Iterable<Reading> readings) {
    int normalizedSystem = normalize(systemLevel);
    if (servingRadio == null || servingRadio == Radio.UNKNOWN || readings == null) {
      return normalizedSystem;
    }
    int matching = -1;
    boolean validNr = false;
    for (Reading reading : readings) {
      if (reading == null || !reading.valid || normalize(reading.level) < 0) continue;
      if (reading.radio == Radio.NR) validNr = true;
      if (reading.radio == servingRadio && matching < 0) matching = reading.level;
    }
    // LTE registration with an NR measurement can be NSA. Only Android knows the carrier's
    // LTE-as-primary policy here; neither choosing the strongest radio nor forcing NR is valid.
    if (servingRadio == Radio.LTE && validNr && normalizedSystem >= 0) return normalizedSystem;
    // Levels still come from Android's carrier/OEM calculation; only select the serving radio.
    // Zero is a real observation and must never be replaced with stronger bars.
    return matching >= 0 ? matching : normalizedSystem;
  }

  static boolean cacheIsFresh(long observedAtMs, long nowMs) {
    return observedAtMs >= 0 && nowMs >= observedAtMs && nowMs - observedAtMs <= 15_000L;
  }

  static Radio radioForNetworkType(int networkType) {
    // Stable public TelephonyManager.NETWORK_TYPE_* values, kept Android-free for tests.
    switch (networkType) {
      case 1:
      case 2:
      case 16:
        return Radio.GSM; // GPRS, EDGE, GSM
      case 3:
      case 8:
      case 9:
      case 10:
      case 15:
        return Radio.WCDMA;
      case 17:
        return Radio.TD_SCDMA;
      case 4:
      case 5:
      case 6:
      case 7:
      case 12:
      case 14:
        return Radio.CDMA;
      case 13:
      case 19:
        return Radio.LTE; // LTE, LTE_CA
      case 20:
        return Radio.NR;
      default:
        return Radio.UNKNOWN; // Includes IWLAN: Wi-Fi cannot provide mobile bars.
    }
  }
}
