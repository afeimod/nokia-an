#!/usr/bin/env python3
"""Production LCD matrices, final-pass contract, and actual host Mesa GLES pixel checks.

No Android Surface acquisition/device GPU coverage is claimed. All generated files live in /tmp.
"""
from pathlib import Path
import ctypes as C
import importlib.util
import os
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[3]
TESTS = ROOT / 'runtime/jlmod/tests'
GRAPHICS = ROOT / 'runtime/jlmod/src/java/javax/microedition/lcdui/graphics'
APP = ROOT / 'app/src/main/java/com/nokia/ultra'
JDK = Path(os.environ.get('JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
FILTERS = ['nearest', 'linear', 'sharp', 'hq2x', 'hq3x', 'hq4x',
           'xbr2x', 'xbr3x', 'xbr4x', 'scanlines', 'dot', 'crt']

EXPORTER = r'''
import java.nio.file.*;
import javax.microedition.lcdui.graphics.*;
import com.nokia.ultra.LcdContentColor;
public class ExportLcdColors {
 public static void main(String[] args) throws Exception {
  Path out=Path.of(args[0]);
  Files.writeString(out.resolve("vertex.glsl"),PresentationShaders.vertex());
  StringBuilder matrices=new StringBuilder(),luts=new StringBuilder();
  for(String key:args[1].split(",")) {
   String source=PresentationShaders.fragment(key,false,false);
   Files.writeString(out.resolve(key+".glsl"),source);
   Files.writeString(out.resolve(key+"-lcd.glsl"),LcdColorMatrix.wrapFragment(source));
   Files.writeString(out.resolve(key+"-oes-lcd.glsl"),LcdColorMatrix.wrapFragment(PresentationShaders.fragment(key,true,true)));
   if(key.startsWith("hq")) {
    var buffer=PresentationShaders.lookupRgba(key);byte[] data=new byte[buffer.remaining()];buffer.get(data);
    Files.write(out.resolve(key+".lut"),data);
    luts.append(key).append('|').append(PresentationShaders.lookupWidth()).append('|')
      .append(PresentationShaders.lookupHeight(key)).append('\n');
   }
  }
  for(String style:new String[]{"original","grayscale","low-color","green","amber","nokia"})
   for(int strength:new int[]{0,50,75,100}) {
    matrices.append(style).append('|').append(strength).append('|');
    for(float value:LcdContentColor.matrix(style,strength)) matrices.append(value).append(',');
    matrices.append('\n');
   }
  Files.writeString(out.resolve("matrices.txt"),matrices.toString());
  Files.writeString(out.resolve("luts.txt"),luts.toString());
  String legacy=Files.readString(Path.of(args[2]));
  Files.writeString(out.resolve("legacy-lcd.glsl"),LcdColorMatrix.wrapFragment(legacy));
 }
}
'''


def main():
    # Viewport excludes Surface-containing branches; mode 2 colors only its onDraw framebuffer.
    canvas = (ROOT / 'runtime/jlmod/src/java/javax/microedition/lcdui/Canvas.java').read_text()
    view_draw = canvas.split('public void onDraw(android.graphics.Canvas canvas)', 1)[1].split('public Single<Bitmap>', 1)[0]
    assert 'beginLcdContentLayer(canvas)' in view_draw and 'restoreToCount(lcdLayer)' in view_draw
    surface_draw = canvas.split('private boolean repaintScreen()', 1)[1].split('public final void serviceRepaints()', 1)[0]
    assert surface_draw.index('beginLcdContentLayer(canvas)') < surface_draw.index('g.clear(')
    assert surface_draw.index('g.drawImage(') < surface_draw.index('canvas.restoreToCount(') < surface_draw.index('surface.unlockCanvasAndPost(')
    sis = (APP / 'SisPresentationView.java').read_text()
    assert 'extends TextureView' in sis and '.setColorMatrix(' not in sis
    with tempfile.TemporaryDirectory(prefix='nokia-lcd-color-test-') as temporary:
        out = Path(temporary)
        helper = out / 'ExportLcdColors.java'
        helper.write_text(EXPORTER)
        sources = [GRAPHICS / (name + '.java') for name in (
            'PresentationPolicy', 'PresentationShaders', 'PresentationRenderPlan',
            'PresentationPostProcessor', 'LcdColorMatrix', 'LcdColorUniforms')]
        sources += sorted((TESTS / 'presentation-stubs').rglob('*.java'))
        sources += [APP / 'LcdScreenFilter.java', APP / 'LcdContentColor.java',
                    TESTS / 'LcdColorMatrixTest.java', helper]
        subprocess.run([str(JDK / 'bin/javac'), '-encoding', 'UTF-8', '-d', str(out), *map(str, sources)], check=True)
        subprocess.run([str(JDK / 'bin/java'), '-cp', str(out), 'LcdColorMatrixTest'], check=True)
        subprocess.run([str(JDK / 'bin/java'), '-cp', str(out), 'ExportLcdColors', str(out), ','.join(FILTERS),
                        str(ROOT / 'runtime/jlmod/src/assets/shaders/simple.fsh')], check=True)
        spec = importlib.util.spec_from_file_location('presentation_pixels', TESTS / 'test-presentation-shaders.py')
        pixels = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(pixels)
        gl = pixels.GL()
        gl.g.glUniform4fv.argtypes = [C.c_int, C.c_int, C.POINTER(C.c_float)]
        gl.g.glUniform4fv.restype = None
        programs = []
        checks = 0
        matrices = {}
        for line in (out / 'matrices.txt').read_text().splitlines():
            style, strength, values = line.split('|')
            matrices[style, int(strength)] = [float(v) for v in values.split(',') if v]
        luts = {}
        for line in (out / 'luts.txt').read_text().splitlines():
            key, width, height = line.split('|')
            luts[key] = int(width), int(height), (out / (key + '.lut')).read_bytes()
        try:
            source = pixels.pixels(8, 8, lambda x, y: ((x * 73 + y * 19) % 256,
                (x * 13 + y * 59) % 256, (x * 43 + y * 7) % 256, 255))
            vertex = (out / 'vertex.glsl').read_text()
            for key in FILTERS + ['legacy']:
                legacy = key == 'legacy'
                v = (ROOT / 'runtime/jlmod/src/assets/shaders/simple.vsh').read_text() if legacy else vertex
                original_source = (ROOT / 'runtime/jlmod/src/assets/shaders/simple.fsh').read_text() if legacy else (out / (key + '.glsl')).read_text()
                original = gl.compile(v, original_source)
                wrapped = gl.compile(v, (out / (key + '-lcd.glsl')).read_text())
                programs += [original, wrapped]
                # Compile only: host OES extension cannot validate Android SurfaceTexture acquisition.
                if not legacy and gl.info['oes_external_supported']:
                    oes = gl.compile(vertex, (out / (key + '-oes-lcd.glsl')).read_text())
                    programs.append(oes)
                kwargs = dict(lut=luts.get(key), linear=key == 'linear')
                baseline = gl.draw(original, source, 8, 8, 24, 24, **kwargs)
                cases = [('original', 100), ('amber', 75)]
                if key == 'nearest': cases += [(style, strength) for style in ('grayscale','low-color','green','amber','nokia') for strength in (0,50,100)]
                for style, strength in cases:
                    matrix = matrices[style, strength]
                    gl.g.glUseProgram(wrapped)
                    for row in range(5):
                        name = 'u_lcdBias' if row == 4 else 'u_lcdRow' + str(row)
                        values = [matrix[r * 5 + 4] / 255 for r in range(4)] if row == 4 else matrix[row * 5:row * 5 + 4]
                        gl.g.glUniform4fv(gl.g.glGetUniformLocation(wrapped, name.encode()), 1, (C.c_float * 4)(*values))
                    actual = gl.draw(wrapped, source, 8, 8, 24, 24, **kwargs)
                    expected = bytearray()
                    for offset in range(0, len(baseline), 4):
                        color = baseline[offset:offset + 4]
                        for row in range(4):
                            value = sum(matrix[row * 5 + col] * color[col] for col in range(4)) + matrix[row * 5 + 4]
                            expected.append(max(0, min(255, round(value))))
                    error = max(abs(a - b) for a, b in zip(actual, expected))
                    assert error <= 2, (key, style, strength, error)
                    checks += 1
            print('LCD actual GLES pixels:', checks, 'comparisons passed; renderer:', gl.info['renderer'])
            print('PASS: Java Surface/content-only View layer / SIS identity contracts. Android device composition remains untested.')
        finally:
            for program in programs: gl.g.glDeleteProgram(program)
            gl.close()


if __name__ == '__main__':
    main()
