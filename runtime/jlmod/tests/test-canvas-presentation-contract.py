#!/usr/bin/env python3
"""Exercise the production Canvas quad producer with the real postprocessor on a host.

Run from any directory with JAVA_HOME pointing to a JDK, or javac/java on PATH:
    python3 runtime/jlmod/tests/test-canvas-presentation-contract.py

Extracts the actual Canvas.GLRenderer.updateSize method and onDrawFrame handoff,
compiles them with production PresentationPolicy/PostProcessor/Shaders, and records
calls through the existing deterministic GLES20 fake. The before/mutant removes
the post-write rewind and handoff normalization, and restores the consumer's old
remaining() guard. It must skip every draw; the fixed chain must emit six direct
and six two-pass draws.

This verifies a host GL call contract, not Android Surface lifecycle, shader pixel
execution, font/vector raster quality, or visual correctness on a device. Temporary
Java sources and classes live outside the repository and are automatically removed.
Source extraction fails closed when the relevant implementation contract changes.
"""
from pathlib import Path
import os
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
GRAPHICS = ROOT / "src/java/javax/microedition/lcdui/graphics"
TESTS = ROOT / "tests"


def method(source, signature):
    if source.count(signature) != 1:
        raise AssertionError("Expected one production method: " + signature)
    start = source.index(signature)
    opening = source.index("{", start)
    depth, end = 1, opening + 1
    while depth and end < len(source):
        depth += (source[end] == "{") - (source[end] == "}")
        end += 1
    if depth:
        raise AssertionError("Unterminated production method: " + signature)
    return source[start:end]


def replace_once(source, old, new):
    if source.count(old) != 1:
        raise AssertionError("Expected one mutation target: " + old)
    return source.replace(old, new, 1)


def java_tool(name):
    home = os.environ.get("JAVA_HOME")
    candidate = str(Path(home) / "bin" / name) if home else shutil.which(name)
    if not candidate or not Path(candidate).is_file():
        raise SystemExit("JDK unavailable: set JAVA_HOME or put " + name + " on PATH")
    return candidate


HARNESS = r"""import java.nio.*;
import android.opengl.GLES20;
import javax.microedition.lcdui.graphics.*;
public final class CanvasPresentationContract {
    private final FloatBuffer vbo = ByteBuffer.allocateDirect(64)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    __PRODUCER__
    private void handoff() { __HANDOFF__ }
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }
    public static void main(String[] args) {
        String[] filters = {"nearest", "linear", "sharp", "crt", "scanlines", "dot",
                "hq2x", "hq3x", "hq4x", "xbr2x", "xbr3x", "xbr4x"};
        int emitted = 0;
        for (String filter : filters) {
            GLES20.reset();
            CanvasPresentationContract canvas = new CanvasPresentationContract();
            PresentationPostProcessor pp = new PresentationPostProcessor(new PresentationPolicy(filter, 1));
            canvas.updateSize(-.75f, .75f, .75f, -.75f, 1f, 1f);
            check(canvas.vbo.position() == __POSITION__, filter + " producer position");
            // Match Canvas's absolute UV writes: these do not normalize buffer position.
            for (int i = 0; i < 4; i++) {
                canvas.vbo.put(i * 4 + 2, i >= 2 ? 1f : 0f);
                canvas.vbo.put(i * 4 + 3, (i & 1) != 0 ? 1f : 0f);
            }
            canvas.handoff();
            pp.draw(42, 240, 320, 240, 320, canvas.vbo, 720, 960);
            int expected = __BEFORE__ ? 0 : (filter.startsWith("hq") || filter.startsWith("xbr") ? 2 : 1);
            check(GLES20.draws.size() == expected, filter + " emitted draws");
            if (expected != 0) {
                GLES20.Draw first = GLES20.draws.get(0);
                GLES20.Draw last = GLES20.draws.get(expected - 1);
                check(first.texture == 42, filter + " original source texture");
                check(last.framebuffer == 0 && last.width == 720 && last.height == 960,
                        filter + " actual output viewport");
                check(last.quad[0] == -.75f && last.quad[1] == .75f
                        && last.quad[12] == .75f && last.quad[13] == -.75f,
                        filter + " original Canvas quad");
            }
            emitted += GLES20.draws.size();
            pp.release();
            check(GLES20.programs.isEmpty() && GLES20.shaders.isEmpty()
                    && GLES20.textures.isEmpty() && GLES20.framebuffers.isEmpty(),
                    filter + " resources released");
        }
        check(emitted == __TOTAL__, "aggregate draw count");
        System.out.println("__LABEL__: producerPosition=__POSITION__, filters=12, emittedDraws=" + emitted);
    }
}
"""


def main():
    canvas = (ROOT / "src/java/javax/microedition/lcdui/Canvas.java").read_text()
    producer = method(canvas, "public void updateSize(float gl, float gt, float gr, float gb, float th, float tw)")
    draw = method(canvas, "public void onDrawFrame(GL10 gl)")
    matches = re.findall(r"vbo\.position\(0\);\s*vbo\.limit\(16\);", draw)
    if len(matches) != 1:
        raise AssertionError("Expected one complete production Canvas quad handoff")
    handoff = matches[0]
    rewinds = list(re.finditer(r"\bvertex_bg\.rewind\(\);", producer))
    if len(rewinds) != 2:
        raise AssertionError("Expected producer rewind before and after quad writes")
    last_rewind = rewinds[-1]
    mutant_producer = producer[:last_rewind.start()] + producer[last_rewind.end():]
    pp = (GRAPHICS / "PresentationPostProcessor.java").read_text()
    mutant_pp = replace_once(pp, "vertices.limit() < 16", "vertices.remaining() < 16")
    tools = {name: java_tool(name) for name in ("javac", "java")}
    common = [GRAPHICS / (name + ".java") for name in ("PresentationPolicy", "PresentationShaders", "PresentationRenderPlan", "LcdColorMatrix", "LcdColorUniforms")]
    common += sorted((TESTS / "presentation-stubs").rglob("*.java"))
    with tempfile.TemporaryDirectory(prefix="nokia-canvas-contract-") as temporary:
        for before in (True, False):
            label = "before-mutant (expected no draw)" if before else "fixed"
            out = Path(temporary) / ("before" if before else "fixed")
            out.mkdir()
            source = HARNESS
            for token, value in {
                "__PRODUCER__": mutant_producer if before else producer,
                "__HANDOFF__": "" if before else handoff,
                "__POSITION__": "16" if before else "0",
                "__BEFORE__": "true" if before else "false",
                "__TOTAL__": "0" if before else "18",
                "__LABEL__": label,
            }.items():
                source = source.replace(token, value)
            harness = out / "CanvasPresentationContract.java"
            harness.write_text(source)
            processor = out / "PresentationPostProcessor.java"
            processor.write_text(mutant_pp if before else pp)
            subprocess.run([tools["javac"], "-encoding", "UTF-8", "-d", str(out),
                            *map(str, common), str(processor), str(harness)], check=True)
            subprocess.run([tools["java"], "-cp", str(out), "CanvasPresentationContract"], check=True)
    print("PASS: Canvas presentation host GL call contract; no Android/GPU pixel validation")


if __name__ == "__main__":
    main()
