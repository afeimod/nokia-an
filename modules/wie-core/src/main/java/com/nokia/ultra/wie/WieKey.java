package com.nokia.ultra.wie;

/**
 * Buttons accepted by the bundled reference NativeBridge.nativeKey ABI.
 * Codes are explicit JNI wire values, not Android KEYCODEs or Rust enum ordinals.
 * See scripts/verify-key-abi.py for checks against both bundled Rust libraries.
 */
public enum WieKey {
    UP("UP", 0, 4),
    DOWN("DOWN", 1, 5),
    LEFT("LEFT", 2, 6),
    RIGHT("RIGHT", 3, 7),
    OK("OK", 4, 3),
    SOFT_LEFT("SOFT_LEFT", 5, 2),
    SOFT_RIGHT("SOFT_RIGHT", 6, 12),
    CLEAR("CLEAR", 7, 21),
    NUM0("0", 8, 8),
    NUM1("1", 9, 1),
    NUM2("2", 10, 9),
    NUM3("3", 11, 14),
    NUM4("4", 12, 15),
    NUM5("5", 13, 0),
    NUM6("6", 14, 13),
    NUM7("7", 15, 16),
    NUM8("8", 16, 17),
    NUM9("9", 17, 18),
    STAR("*", 18, 19),
    HASH("#", 19, 20),
    CALL("CALL", 20, 10),
    END("END", 21, 11);

    public final String targetId;
    public final int nativeCode;
    public final int bitIndex;
    public final int bits;

    WieKey(String targetId, int nativeCode, int bitIndex) {
        this.targetId = targetId;
        this.nativeCode = nativeCode;
        this.bitIndex = bitIndex;
        this.bits = 1 << bitIndex;
    }
}
