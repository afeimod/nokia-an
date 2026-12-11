# Host JNI smoke evidence

Command:

```sh
WIE_SOURCE=/root/mini /root/nokia/modules/wie-core/scripts/run-host-smoke.sh
```

The script selected the host library at `/root/mini/target/debug/build/wie_android/910fda5e647e904c/out/libwie_android.so`, compiled the module's unmodified `WieNative.java` with `HostSmoke.java`, and invoked the KTF and LGT fixtures on the host JVM.

Exact stdout:

```text
PASS KTF (load, dimensions, framebuffer, key down/up, 100 ticks, audio drain)
PASS LGT (load, dimensions, framebuffer, key down/up, 100 ticks, audio drain)
```

This checks host JNI integration for those fixture paths. It does not test the Android ABI libraries or device GPU/audio backends.
