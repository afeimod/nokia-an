#!/usr/bin/env python3
"""Exercise extracted Canvas GL callbacks with texture-storage/counting fakes.
Verifies dispatch, dimensions, locks and complete-source upload, not real EGL pixels.
"""
from pathlib import Path
import os
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'src/java/javax/microedition/lcdui/Canvas.java'


def method(source, signature):
    assert source.count(signature) == 1, signature
    start = source.index(signature)
    opening = source.index('{', start)
    depth, end = 1, opening + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]


HARNESS = r'''
import java.nio.*;
public final class CanvasGlUploadHostTest {
    private final Object bufferLock = new Object();
    private final Image offscreenCopy = new Image();
    private final Settings settings = new Settings();
    private PresentationPolicy presentationGraphics;
    private final LcdColorMatrix hostLcdColorMatrix = new LcdColorMatrix();
    private LcdColorMatrix getHostLcdColorTransform() { return hostLcdColorMatrix; }
    private boolean presentationBitmapFilter() { return settings.screenFilter; }
    private final FpsCounter fpsCounter = new FpsCounter();
    private String appliedFilterStatus;
    private boolean hostViewportOverride;
    private static final String TAG = "Canvas";
    __RENDERER_HEADER__
        __CREATED__
        __CREATE_RESOURCES__
        __UPDATE_RESOURCES__
        __CHANGED__
        __DRAW__
        __INIT_TEX__
        __UPDATE_SIZE__
    }
    interface TextureEglView { interface Renderer {} interface ReleasableRenderer extends Renderer {} }
    static class Bitmap {
        final int width, height;
        int pixel;
        Bitmap(int width, int height, int pixel) { this.width=width; this.height=height; this.pixel=pixel; }
        int getWidth() { return width; }
        int getHeight() { return height; }
    }
    static class Rect {
        final int width,height;
        Rect(int width,int height) { this.width=width; this.height=height; }
        int width() { return width; }
        int height() { return height; }
    }
    static class Image {
        static final Object RENDER_LOCK = new Object();
        Bitmap bitmap = new Bitmap(240,320,0x12345678);
        int activeWidth=240, activeHeight=320;
        Bitmap getRenderBitmap() { return bitmap; }
        Rect getPhysicalBounds() { return new Rect(activeWidth,activeHeight); }
    }
    static class Settings {
        int screenBackgroundColor,screenPadding;
        boolean screenFilter;
        Shader shader;
    }
    static class Shader { float[] values; }
    static class LcdColorMatrix {
        static final LcdColorMatrix IDENTITY = new LcdColorMatrix();
        int transformArgb(int value) { return value; }
    }
    static class Color { static final int BLACK=0xff000000; }
    static class SkinLayer { static SkinLayer getInstance() { return null; } boolean hasDisplayFrame() { return false; } }
    static class Log { static void w(String tag,String text,Throwable error) { throw new AssertionError(text,error); } }
    static class FpsCounter { int frames; void increment() { frames++; } }
    static class PresentationPolicy {}
    static class ShaderProgram {
        int uSetting=-1,uTextureUnit=0,uEkaTextureUnit=1,uPixelDelta=2;
        ShaderProgram(Shader shader, boolean rawHostFallback) {}
        void loadVbo(FloatBuffer vbo,int width,int height) {
            require(vbo.position()==0 && vbo.limit()==16,"legacy receives complete normalized quad");
        }
        void bind(LcdColorMatrix matrix) {
            require(matrix==LcdColorMatrix.IDENTITY,"TextureView legacy output leaves host LCD color to composition");
        }
        void release() {}
    }
    static class PresentationPostProcessor {
        PresentationPostProcessor(PresentationPolicy policy) {}
        void release() {}
        void setDisplayPixelScale(float x,float y) {}
        void setColorMatrix(LcdColorMatrix matrix) {
            require(matrix==LcdColorMatrix.IDENTITY,"TextureView postprocessing leaves host LCD color to composition");
        }
        void draw(int texture,int width,int height,int activeWidth,int activeHeight,FloatBuffer vbo,int vw,int vh) {
            require(texture==1 && width==allocatedWidth && height==allocatedHeight,"postprocessor receives uploaded source");
            require(activeWidth==owner.offscreenCopy.activeWidth && activeHeight==owner.offscreenCopy.activeHeight,
                    "postprocessor receives active dimensions");
            require(vbo.position()==0 && vbo.limit()==16,"postprocessor receives complete normalized quad");
            postDraws++; consume();
            boundTexture=99; // A postprocessor may bind its own textures before returning.
        }
        String getFallbackReason() { return null; }
        String getAppliedFilterChain() { return "fake"; }
    }
    static final int GL_BLEND=1, GL_DEPTH_TEST=2, GL_FRAMEBUFFER=3, GL_SCISSOR_TEST=4,
            GL_COLOR_BUFFER_BIT=5, GL_TEXTURE0=6, GL_TEXTURE_2D=7, GL_TEXTURE_MIN_FILTER=8,
            GL_TEXTURE_MAG_FILTER=9, GL_LINEAR=10, GL_NEAREST=11, GL_TRIANGLE_STRIP=12,
            GL_TEXTURE_WRAP_S=13, GL_TEXTURE_WRAP_T=14, GL_CLAMP_TO_EDGE=15;
    static void glClearColor(float a,float b,float c,float d) {}
    static void glDisable(int value) {}
    static void glEnable(int value) {}
    static void glDepthMask(boolean value) {}
    static void glUniform4fv(int location,int count,float[] values,int offset) {}
    static void glUniform2f(int location,float x,float y) {}
    static void glUniform1i(int location,int value) {}
    static void glViewport(int x,int y,int width,int height) {}
    static void glScissor(int x,int y,int width,int height) {}
    static void glBindFramebuffer(int target,int name) {}
    static void glClear(int bits) {}
    static void glActiveTexture(int texture) {}
    static void glBindTexture(int target,int texture) { boundTexture=texture; }
    static void glTexParameteri(int target,int name,int value) {}
    static void glGenTextures(int count,int[] names,int offset) { names[offset]=1; }
    static void glDrawArrays(int mode,int first,int count) { legacyDraws++; consume(); }
    static CanvasGlUploadHostTest owner;
    static int definitions,subimages,allocatedWidth,allocatedHeight,boundTexture,uploadedPixel,drawnPixel;
    static int legacyDraws,postDraws,checks;
    static boolean allocated;
    static void require(boolean ok,String label) { if (!ok) throw new AssertionError(label); }
    static void check(boolean ok,String label) { checks++; require(ok,label); }
    static void consume() { require(allocated,"draw has source storage"); drawnPixel=uploadedPixel; }
    static void newContext() { allocated=false; allocatedWidth=allocatedHeight=boundTexture=0; }
    static class GLUtils {
        static void common(int target,int level,Bitmap bitmap) {
            require(target==GL_TEXTURE_2D && level==0 && boundTexture==1,"upload binds source texture");
            require(Thread.holdsLock(owner.bufferLock) && Thread.holdsLock(Image.RENDER_LOCK),
                    "source upload holds both existing bitmap locks");
            uploadedPixel=bitmap.pixel;
        }
        static void texImage2D(int target,int level,Bitmap bitmap,int border) {
            common(target,level,bitmap); require(border==0,"zero upload border");
            definitions++; allocated=true; allocatedWidth=bitmap.width; allocatedHeight=bitmap.height;
        }
        static void texSubImage2D(int target,int level,int x,int y,Bitmap bitmap) {
            require(allocated,"subimage requires storage for this context");
            require(bitmap.width==allocatedWidth && bitmap.height==allocatedHeight,"subimage matches allocated dimensions");
            require(x==0 && y==0,"complete source uploads from origin");
            common(target,level,bitmap); subimages++;
        }
    }
    static int uploads() { return definitions+subimages; }
    static void draw(GLRenderer renderer,int expectedPixel) {
        int before=uploads(); renderer.onDrawFrame();
        check(uploads()==before+1,"each rendered frame uploads complete source");
        check(drawnPixel==expectedPixel,"draw consumes latest source contents");
    }
    static void resize(int width,int height,int pixel) {
        owner.offscreenCopy.bitmap=new Bitmap(width,height,pixel);
        owner.offscreenCopy.activeWidth=width; owner.offscreenCopy.activeHeight=height;
    }
    public static void main(String[] args) {
        owner=new CanvasGlUploadHostTest();
        GLRenderer renderer=owner.new GLRenderer();
        renderer.onDrawFrame();
        check(uploads()==0,"no context skips upload");
        newContext(); renderer.onSurfaceCreated();
        renderer.onDrawFrame();
        check(uploads()==0,"no viewport skips upload");
        renderer.onSurfaceChanged(720,960);
        draw(renderer,0x12345678);
        check(definitions==1 && subimages==0,"first frame defines source storage");
        owner.offscreenCopy.bitmap.pixel=0x55667788;
        draw(renderer,0x55667788);
        check(definitions==1 && subimages==1,"stable frame reuses source texture storage");
        for(int frame=0;frame<120;frame++) {
            owner.offscreenCopy.bitmap.pixel=frame;
            draw(renderer,frame);
        }
        check(definitions==1 && subimages==121,"stable sequence avoids repeated storage definitions");
        resize(240,320,0x11111111); draw(renderer,0x11111111);
        check(definitions==1 && subimages==122,"replacement bitmap at same dimensions reuses storage");
        owner.offscreenCopy.activeWidth=120; owner.offscreenCopy.activeHeight=240;
        draw(renderer,0x11111111);
        check(definitions==1 && subimages==123,"active bounds changes preserve physical texture storage");
        check(renderer.vbo.get(10)==0.5f && renderer.vbo.get(15)==0.75f,"active bounds retain texture coordinates");
        resize(480,320,0x22222222); draw(renderer,0x22222222);
        check(definitions==2,"width-only resize redefines storage");
        resize(480,640,0x33333333); draw(renderer,0x33333333);
        check(definitions==3,"height-only resize redefines storage");
        draw(renderer,0x33333333);
        check(definitions==3 && subimages==124,"resized storage remains reusable");
        resize(240,320,0x44444444); draw(renderer,0x44444444);
        check(definitions==4,"returning to previous dimensions redefines current storage");
        owner.presentationGraphics=new PresentationPolicy();
        draw(renderer,0x44444444); draw(renderer,0x44444444);
        check(definitions==4 && postDraws==2,"policy change keeps source storage and postprocessing path");
        owner.presentationGraphics=null; draw(renderer,0x44444444);
        check(definitions==4 && renderer.program!=null,"legacy fallback keeps source storage");
        int before=uploads();
        renderer.onSurfaceChanged(0,0); renderer.onDrawFrame();
        check(uploads()==before,"zero viewport skips upload");
        renderer.onSurfaceChanged(720,960);
        newContext(); renderer.onSurfaceCreated();
        draw(renderer,0x44444444);
        check(definitions==5,"new context redefines unchanged-size storage with reused texture name");
        draw(renderer,0x44444444);
        check(definitions==5 && subimages==128,"new context then reuses its own source storage");
        check(owner.fpsCounter.frames==uploads() && legacyDraws+postDraws==uploads(),"one presentation and FPS update per uploaded frame");
        System.out.println("Canvas GL source upload: "+checks+" checks passed (counting fake, no EGL)");
    }
}
'''

source = SOURCE.read_text()
header_start = source.index('private class GLRenderer implements TextureEglView.ReleasableRenderer {')
header_end = source.index('@Override', header_start)
code = HARNESS.replace('__RENDERER_HEADER__', source[header_start:header_end])
for token, signature in {
    '__CREATED__': 'public void onSurfaceCreated()',
    '__CREATE_RESOURCES__': 'private void createPresentationResources(PresentationPolicy policy)',
    '__UPDATE_RESOURCES__': 'private void updatePresentationResources()',
    '__CHANGED__': 'public void onSurfaceChanged(int width, int height)',
    '__DRAW__': 'public void onDrawFrame()',
    '__INIT_TEX__': 'private void initTex()',
    '__UPDATE_SIZE__': 'public void updateSize(float gl, float gt, float gr, float gb, float th, float tw)',
}.items():
    code = code.replace(token, method(source, signature))

java_home = os.environ.get('JAVA_HOME', os.environ.get('NOKIA_TEST_JAVA_HOME',
                           '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
variants = [('current', code, None)]
if '--verify-old-upload' in sys.argv:
    upload_start = code.index('if (bitmapWidth != sourceTextureWidth || bitmapHeight != sourceTextureHeight)')
    # Extract the complete conditional, including its else branch, from the production method.
    upload_end = code.index('GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, bitmap);', upload_start)
    upload_end = code.index('}', upload_end) + 1
    variants.extend([
        ('every-frame storage definition',
         code[:upload_start] + 'GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0);' + code[upload_end:],
         'stable frame reuses source texture storage'),
        ('missing context storage reset', code.replace('sourceTextureWidth = sourceTextureHeight = 0;', ''),
         'subimage requires storage for this context'),
        ('missed single-axis resize', code.replace('bitmapWidth != sourceTextureWidth || bitmapHeight != sourceTextureHeight',
                                                  'bitmapWidth != sourceTextureWidth && bitmapHeight != sourceTextureHeight'),
         'subimage matches allocated dimensions'),
    ])
with tempfile.TemporaryDirectory(prefix='nokia-gl-upload-') as directory:
    directory = Path(directory)
    harness = directory / 'CanvasGlUploadHostTest.java'
    for label, variant, expected_failure in variants:
        harness.write_text(variant)
        subprocess.run([str(Path(java_home)/'bin/javac'), '-d', str(directory), str(harness)], check=True)
        result = subprocess.run([str(Path(java_home)/'bin/java'), '-cp', str(directory), 'CanvasGlUploadHostTest'],
                                capture_output=True, text=True, timeout=30)
        if expected_failure:
            assert result.returncode != 0 and expected_failure in result.stderr, (label, result.stdout, result.stderr)
            print('Old GL upload baseline rejected as expected: ' + label)
        else:
            assert result.returncode == 0, result.stdout + result.stderr
            print(result.stdout, end='')
