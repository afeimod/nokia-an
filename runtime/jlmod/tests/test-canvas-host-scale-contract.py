#!/usr/bin/env python3
"""Check axis-only Canvas geometry invalidation without Android or a device.

Extracts production setHostPresentationPixelScale and GLRenderer.updateSize;
runs them with the real PresentationPolicy.fitInHostPixels. A small queued Handler
fake and an instrumented updateSize stand-in expose whether the production setter
requests a refit before updating the physical buffer. The stand-in holds guest and
local View dimensions fixed and forwards the fitted bounds into the extracted
production quad writer. This is a host scheduling/geometry contract, not a complete
Canvas or Android Surface lifecycle test. A mutation removing the refit call must
retain the old, distorted quad; fixed production must update it.

Run: JAVA_HOME=/path/to/jdk python3 runtime/jlmod/tests/test-canvas-host-scale-contract.py
"""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]


def extract(source, signature):
    if source.count(signature) != 1:
        raise AssertionError("Expected one method: " + signature)
    start = source.index(signature)
    end = source.index("{", start) + 1
    depth = 1
    while depth and end < len(source):
        depth += (source[end] == "{") - (source[end] == "}")
        end += 1
    if depth:
        raise AssertionError("Unterminated method: " + signature)
    return source[start:end]


def tool(name):
    home = os.environ.get("JAVA_HOME")
    path = str(Path(home) / "bin" / name) if home else shutil.which(name)
    if not path or not Path(path).is_file():
        raise SystemExit("Set JAVA_HOME or put " + name + " on PATH")
    return path


HARNESS = r"""import java.nio.*;
import java.util.*;
import javax.microedition.lcdui.graphics.PresentationPolicy;
public final class CanvasHostScaleContract {
    static float[] hostPresentationPixelScale = {1f, 1f};
    static final Set<Canvas> liveCanvases = new LinkedHashSet<>();
    __SETTER__
    static final class Handler {
        final ArrayDeque<Runnable> queue = new ArrayDeque<>();
        void post(Runnable action) { queue.add(action); }
        void drain() { while (!queue.isEmpty()) queue.remove().run(); }
    }
    static final class Renderer {
        final FloatBuffer vbo = FloatBuffer.allocate(16);
        __QUAD__
    }
    static final class Canvas {
        boolean hostViewportOverride = true;
        int displayWidth = 240, displayHeight = 320;
        final int guestWidth = 240, guestHeight = 320;
        final Handler presentationHandler = new Handler();
        final Object paintEvent = new Object();
        final Renderer renderer = new Renderer();
        int refits, bufferUpdates, pointerCancels;
        void cancelPointerInput() { pointerCancels++; }
        // Instrumented seam: actual policy fit + extracted production quad writer.
        void updateSize() {
            refits++;
            float[] axes = hostPresentationPixelScale;
            int[] fit = PresentationPolicy.fitInHostPixels(guestWidth, guestHeight,
                    displayWidth, displayHeight, axes[0], axes[1]);
            float left = (displayWidth - fit[0]) / 2f;
            float top = (displayHeight - fit[1]) / 2f;
            renderer.updateSize(2f * left / displayWidth - 1f, 1f - 2f * top / displayHeight,
                    2f * (left + fit[0]) / displayWidth - 1f,
                    1f - 2f * (top + fit[1]) / displayHeight, 1f, 1f);
        }
        void updatePresentationSurfaceSize() { bufferUpdates++; }
    }
    static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
    public static void main(String[] args) {
        Canvas canvas = new Canvas();
        liveCanvases.add(canvas);
        canvas.updateSize();
        check(canvas.renderer.vbo.get(0) == -1f, "initial full-width quad");
        setHostPresentationPixelScale(2f, 1f);
        check(canvas.refits == 1 && canvas.bufferUpdates == 0, "updates queued on UI handler");
        canvas.presentationHandler.drain();
        check(canvas.displayWidth == 240 && canvas.displayHeight == 320,
                "local View dimensions held fixed");
        check(canvas.guestWidth == 240 && canvas.guestHeight == 320,
                "guest dimensions held fixed at instrumented seam");
        check(canvas.bufferUpdates == 1, "physical buffer refresh preserved");
        check(canvas.pointerCancels == 1, "old pointer paired before ancestor-axis refit");
        check(canvas.refits == (__MUTANT__ ? 1 : 2), "axis change refit count");
        check(canvas.renderer.vbo.get(0) == (__MUTANT__ ? -1f : -.5f)
                && canvas.renderer.vbo.get(8) == (__MUTANT__ ? 1f : .5f), "axis-only quad bounds");
        float physicalAspect = (canvas.renderer.vbo.get(8) - canvas.renderer.vbo.get(0))
                * canvas.displayWidth / 2f * 2f / canvas.displayHeight;
        check(physicalAspect == (__MUTANT__ ? 1.5f : .75f), "physical guest aspect");
        int refits = canvas.refits;
        setHostPresentationPixelScale(2f, 1f);
        check(canvas.presentationHandler.queue.isEmpty() && canvas.refits == refits,
                "unchanged axes do not schedule redundant work");
        setHostPresentationPixelScale(1f, 1f);
        canvas.presentationHandler.drain();
        check(canvas.renderer.vbo.get(0) == -1f && canvas.renderer.vbo.get(8) == 1f,
                "return to original axes");
        canvas.hostViewportOverride = false;
        refits = canvas.refits;
        setHostPresentationPixelScale(3f, 1f);
        canvas.presentationHandler.drain();
        check(canvas.refits == refits, "unhosted Canvas not refitted");
        canvas.hostViewportOverride = true;
        canvas.displayWidth = 0;
        setHostPresentationPixelScale(4f, 1f);
        canvas.presentationHandler.drain();
        check(canvas.refits == refits, "unmeasured Canvas not refitted");
        for (float value : new float[]{0f, -1f, Float.NaN, Float.POSITIVE_INFINITY}) {
            boolean rejected = false;
            try { setHostPresentationPixelScale(value, 1f); }
            catch (IllegalArgumentException expected) { rejected = true; }
            check(rejected, "invalid axes rejected");
        }
        System.out.println("__LABEL__: localView=240x320, axes=2x1, physicalAspect=" + physicalAspect);
    }
}
"""


def main():
    canvas = (ROOT / "src/java/javax/microedition/lcdui/Canvas.java").read_text()
    setter = extract(canvas, "public static void setHostPresentationPixelScale(float sx, float sy)")
    quad = extract(canvas, "public void updateSize(float gl, float gt, float gr, float gb, float th, float tw)")
    if setter.count("canvas.updateSize();") != 1:
        raise AssertionError("Expected exactly one production geometry refit call")
    policy = ROOT / "src/java/javax/microedition/lcdui/graphics/PresentationPolicy.java"
    with tempfile.TemporaryDirectory(prefix="nokia-host-scale-") as temporary:
        for mutant in (True, False):
            out = Path(temporary) / ("before" if mutant else "fixed")
            out.mkdir()
            source = HARNESS.replace("__SETTER__", setter.replace("canvas.updateSize();", "") if mutant else setter)
            source = source.replace("__QUAD__", quad).replace("__MUTANT__", "true" if mutant else "false")
            source = source.replace("__LABEL__", "before-mutant (expected stale quad)" if mutant else "fixed")
            harness = out / "CanvasHostScaleContract.java"
            harness.write_text(source)
            subprocess.run([tool("javac"), "-encoding", "UTF-8", "-d", str(out),
                            str(policy), str(harness)], check=True)
            subprocess.run([tool("java"), "-cp", str(out), "CanvasHostScaleContract"], check=True)
    print("PASS: production axis-change scheduling and quad contract; no Android lifecycle validation")


if __name__ == "__main__":
    main()
