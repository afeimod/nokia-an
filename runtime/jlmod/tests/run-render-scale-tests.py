#!/usr/bin/env python3
"""Compile real Image/Graphics and pure policy tests with small host fakes; no Gradle/SDK.
The fake verifies backing dimensions, matrix/clip/state and pixel transfers, not Android
font raster quality, shader execution, or native M3G/Micro3D rendering.
"""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
stubs = {
    'android/graphics/Color.java': '''package android.graphics; public class Color { public static final int WHITE=-1, BLACK=0xff000000, TRANSPARENT=0; }''',
    'android/graphics/Rect.java': '''package android.graphics;
public class Rect { public int left,top,right,bottom; public Rect(){} public Rect(int l,int t,int r,int b){set(l,t,r,b);} public Rect(Rect r){set(r);}
public void set(int l,int t,int r,int b){left=l;top=t;right=r;bottom=b;} public void set(Rect r){set(r.left,r.top,r.right,r.bottom);}
public int width(){return right-left;} public int height(){return bottom-top;} public boolean intersect(Rect r){return intersect(r.left,r.top,r.right,r.bottom);}
public boolean intersect(int l,int t,int r,int b){if(left<r&&right>l&&top<b&&bottom>t){set(Math.max(left,l),Math.max(top,t),Math.min(right,r),Math.min(bottom,b));return true;}return false;} }''',
    'android/graphics/RectF.java': '''package android.graphics; public class RectF {public float left,top,right,bottom; public RectF(){} public RectF(float l,float t,float r,float b){set(l,t,r,b);} public void set(float l,float t,float r,float b){left=l;top=t;right=r;bottom=b;} public float width(){return right-left;} public float height(){return bottom-top;} }''',
    'android/graphics/Matrix.java': '''package android.graphics; public class Matrix {public void preRotate(float a){} public void preScale(float a,float b){} public void postTranslate(float x,float y){} public void mapRect(RectF r){} }''',
    'android/graphics/Path.java': '''package android.graphics; public class Path {public void reset(){} public void moveTo(float x,float y){} public void lineTo(float x,float y){} public void close(){} }''',
    'android/graphics/DashPathEffect.java': '''package android.graphics; public class DashPathEffect {public DashPathEffect(float[] a,float p){} }''',
    'android/graphics/Paint.java': '''package android.graphics; public class Paint {public enum Style {STROKE,FILL} public enum Align {LEFT,RIGHT,CENTER} private int color=0xff000000; public void setStyle(Style s){} public void setAntiAlias(boolean b){} public void setStrokeWidth(float f){} public void setPathEffect(DashPathEffect d){} public void setTextAlign(Align a){} public void setColor(int c){color=c;} public int getColor(){return color;} public void setARGB(int a,int r,int g,int b){color=a<<24|r<<16|g<<8|b;} }''',
    'android/graphics/Bitmap.java': '''package android.graphics;
public class Bitmap {private static int nextGeneration; private int generation=++nextGeneration; public int getGenerationId(){return generation;} public void setPixel(int x,int y,int c){pixels[y*w+x]=c;generation=++nextGeneration;} public static int maxAllocationPixels=Integer.MAX_VALUE; public enum Config {ARGB_8888} final int w,h; final int[] pixels; Bitmap(int w,int h){if((long)w*h>maxAllocationPixels)throw new OutOfMemoryError("fake allocation cap");this.w=w;this.h=h;pixels=new int[w*h];} public int getWidth(){return w;} public int getHeight(){return h;} public int pixel(int x,int y){return pixels[y*w+x];}
public static Bitmap createBitmap(int w,int h,Config c){return new Bitmap(w,h);} public static Bitmap createBitmap(int[] p,int w,int h,Config c){Bitmap b=new Bitmap(w,h);System.arraycopy(p,0,b.pixels,0,w*h);return b;}
public static Bitmap createBitmap(Bitmap b,int x,int y,int w,int h){return createBitmap(b,x,y,w,h,null,false);} public static Bitmap createBitmap(Bitmap b,int x,int y,int w,int h,Matrix m,boolean f){Bitmap c=new Bitmap(w,h); for(int j=0;j<h;j++)for(int i=0;i<w;i++)c.pixels[j*w+i]=b.pixel(x+i,y+j); return c;}
public static Bitmap createScaledBitmap(Bitmap b,int w,int h,boolean f){Bitmap c=new Bitmap(w,h);for(int j=0;j<h;j++)for(int i=0;i<w;i++)c.pixels[j*w+i]=b.pixel(i*b.w/w,j*b.h/h);return c;}
public Bitmap copy(Config c,boolean m){return createBitmap(pixels,w,h,c);} public void eraseColor(int c){java.util.Arrays.fill(pixels,c);} public void recycle(){} public void prepareToDraw(){} public void getPixels(int[] p,int off,int stride,int x,int y,int w,int h){for(int j=0;j<h;j++)System.arraycopy(pixels,(y+j)*this.w+x,p,off+j*stride,w);} }''',
    'android/graphics/Canvas.java': '''package android.graphics;
public class Canvas {Bitmap b; float sx=1,sy=1,tx,ty; Rect clip=new Rect(); public static float lastTextScale; public static boolean preserveBitmapClip; public Canvas(Bitmap b){this.b=b;clip.set(0,0,b.w,b.h);} public int getWidth(){return b.getWidth();} public int getHeight(){return b.getHeight();}
public void setBitmap(Bitmap value){b=value;if(b!=null&&!preserveBitmapClip)clip.set(0,0,b.w,b.h);} public void setMatrix(Matrix m){sx=sy=1;tx=ty=0;} public void scale(float x,float y){sx*=x;sy*=y;} public void translate(float x,float y){tx+=x*sx;ty+=y*sy;}
public void clipRect(float l,float t,float r,float d){if(!clip.intersect(Math.round(l*sx+tx),Math.round(t*sy+ty),Math.round(r*sx+tx),Math.round(d*sy+ty)))clip.set(0,0,0,0);} public void clipRect(Rect r){clipRect(r.left,r.top,r.right,r.bottom);} public void getClipBounds(Rect r){if(clip.width()<=0||clip.height()<=0)r.set(0,0,0,0);else r.set(Math.round((clip.left-tx)/sx),Math.round((clip.top-ty)/sy),Math.round((clip.right-tx)/sx),Math.round((clip.bottom-ty)/sy));}
public void drawRect(float l,float t,float r,float d,Paint p){int a=Math.max(clip.left,Math.round(l*sx+tx)),z=Math.min(clip.right,Math.round(r*sx+tx)),v=Math.max(clip.top,Math.round(t*sy+ty)),q=Math.min(clip.bottom,Math.round(d*sy+ty)); for(int y=v;y<q;y++)for(int x=a;x<z;x++)b.pixels[y*b.w+x]=p.getColor();}
public void drawBitmap(Bitmap src,Rect from,RectF dest,Paint p){int l=Math.round(dest.left*sx+tx),t=Math.round(dest.top*sy+ty),r=Math.round(dest.right*sx+tx),d=Math.round(dest.bottom*sy+ty);for(int y=Math.max(t,clip.top);y<Math.min(d,clip.bottom);y++)for(int x=Math.max(l,clip.left);x<Math.min(r,clip.right);x++)b.pixels[y*b.w+x]=src.pixel(from.left+(x-l)*from.width()/(r-l),from.top+(y-t)*from.height()/(d-t));}
public void drawBitmap(Bitmap src,Rect from,Rect dest,Paint p){drawBitmap(src,from,new RectF(dest.left,dest.top,dest.right,dest.bottom),p);} public void drawBitmap(int[] p,int off,int stride,float x,float y,int w,int h,boolean alpha,Paint paint){Bitmap s=new Bitmap(w,h);for(int j=0;j<h;j++)System.arraycopy(p,off+j*stride,s.pixels,j*w,w);drawBitmap(s,new Rect(0,0,w,h),new RectF(x,y,x+w,y+h),paint);}
public void drawText(String s,float x,float y,Paint p){lastTextScale=sx;} public void drawText(String s,int start,int end,float x,float y,Paint p){lastTextScale=sx;} public void drawText(char[] s,int off,int len,float x,float y,Paint p){lastTextScale=sx;}
public void drawPath(Path path,Paint p){} public void drawLine(float a,float c,float d,float e,Paint p){} public void drawArc(RectF r,float a,float z,boolean c,Paint p){} public void drawRoundRect(RectF r,float x,float y,Paint p){} public void save(){} public void restore(){} public void concat(Matrix m){} }''',
    'android/util/Log.java': '''package android.util; public class Log {public static int w(String t,String m){return 0;} }''',
    'javax/microedition/lcdui/Font.java': '''package javax.microedition.lcdui; import android.graphics.Paint; public class Font {final Paint paint=new Paint(); final float ascent=-8,descent=2; public static Font getDefaultFont(){return new Font();} }''',
    'javax/microedition/lcdui/TextureResources.java': '''package javax.microedition.lcdui; import android.graphics.Bitmap; public class TextureResources {public static final int MAX_EDGE=8192,MAX_RESOURCE_BYTES=32*1024*1024; public static final long MAX_PIXELS=16L*1024*1024; private static volatile int requested=1; public static int renderScale(){return requested;} public static void setRenderScale(int n){RenderScalePolicy.validate(n);synchronized(Image.RENDER_LOCK){requested=n;}} static class LoadedResource {Bitmap bitmap; int logicalWidth,logicalHeight,pixelsPerUnit;} static LoadedResource loadNamedResource(String n) throws java.io.IOException {throw new java.io.IOException();} static LoadedResource loadEncodedResource(byte[] d,String n) throws java.io.IOException {throw new java.io.IOException();} }''',
    'javax/microedition/lcdui/game/Sprite.java': '''package javax.microedition.lcdui.game; import android.graphics.Matrix; public class Sprite {public static final int TRANS_NONE=0,TRANS_MIRROR_ROT180=1,TRANS_MIRROR=2,TRANS_ROT180=3,TRANS_MIRROR_ROT270=4,TRANS_ROT90=5,TRANS_ROT270=6,TRANS_MIRROR_ROT90=7; public static Matrix transformMatrix(int n,float x,float y){return new Matrix();} }''',
}
# Real orthogonal transforms and generation tracking for bitmap reconstruction regressions.
for fake in ('Matrix', 'Bitmap', 'Canvas'):
    stubs['android/graphics/' + fake + '.java'] = (root / 'tests/bitmap-stubs/android/graphics' / (fake + '.java')).read_text()
sprite_source = (root / 'src/java/javax/microedition/lcdui/game/Sprite.java').read_text()
start = sprite_source.index('public static Matrix transformMatrix(')
opening = sprite_source.index('{', start)
depth, end = 1, opening + 1
while depth:
    depth += (sprite_source[end] == '{') - (sprite_source[end] == '}')
    end += 1
stubs['javax/microedition/lcdui/game/Sprite.java'] = stubs['javax/microedition/lcdui/game/Sprite.java'].replace('public static Matrix transformMatrix(int n,float x,float y){return new Matrix();}', sprite_source[start:end])

for vendor in ('jblend', 'motorola', 'vodafone/v10'):
    package = 'com/' + vendor + '/graphics/j3d'
    java_package = package.replace('/', '.')
    for name in ('Figure', 'FigureLayout', 'Effect3D', 'Texture'):
        stubs[package + '/' + name + '.java'] = 'package ' + java_package + '; public class ' + name + ' {}'
    if vendor == 'jblend':
        methods = '''void drawCommandList(Texture[] t,int x,int y,FigureLayout l,Effect3D e,int[] c); void drawCommandList(Texture t,int x,int y,FigureLayout l,Effect3D e,int[] c); void drawFigure(Figure f,int x,int y,FigureLayout l,Effect3D e); void flush(); void renderFigure(Figure f,int x,int y,FigureLayout l,Effect3D e); void renderPrimitives(Texture t,int x,int y,FigureLayout l,Effect3D e,int c,int n,int[] v,int[] ns,int[] tc,int[] cs);'''
    else:
        methods = 'void drawFigure(Figure f,int x,int y,FigureLayout l,Effect3D e);'
    stubs[package + '/Graphics3D.java'] = 'package ' + java_package + '; public interface Graphics3D {' + methods + '}'
    stubs[package + '/RenderProxy.java'] = 'package ' + java_package + '; public class RenderProxy {' + ''.join('public static void ' + n + '(Object... args){}' for n in ('drawFigure', 'drawCommandList', 'flush', 'renderFigure', 'renderPrimitives')) + '}'

with tempfile.TemporaryDirectory(prefix='jlmod-render-scale-') as temp:
    output = Path(temp)
    sources = []
    for relative, text in stubs.items():
        source = output / relative
        source.parent.mkdir(parents=True, exist_ok=True)
        source.write_text(text)
        sources.append(str(source))
    sources.extend(str(root / 'src/java/javax/microedition/lcdui' / name) for name in ('Image.java', 'Graphics.java', 'RenderScalePolicy.java', 'BitmapReconstruction.java'))
    sources.extend(str(root / 'src/java/javax/microedition/m3g' / name) for name in ('M3gRenderScalePolicy.java',))
    sources.extend(str(root / 'tests' / name) for name in ('RenderScalePolicyTest.java', 'RenderScaleImageTest.java', 'BitmapReconstructionTest.java', 'M3gRenderScalePolicyTest.java'))
    subprocess.run(['javac', '-d', str(output / 'classes'), *sources], check=True)
    for name in ('RenderScalePolicyTest', 'javax.microedition.lcdui.RenderScaleImageTest', 'javax.microedition.lcdui.BitmapReconstructionTest', 'javax.microedition.m3g.M3gRenderScalePolicyTest'):
        subprocess.run(['java', '-cp', str(output / 'classes'), name], check=True)

# Diagnostic only: four panels at identical final size, 1x/2x/3x/4x left to right.
# Pixels come from the production Java reconstruction method above; no image dependency.
import struct
import zlib
width, height = 768, 192
rgba = Path('/tmp/nokia-hd-bitmap-comparison.rgba').read_bytes()
assert len(rgba) == width * height * 4
def chunk(kind, payload):
    return struct.pack('>I', len(payload)) + kind + payload + struct.pack('>I', zlib.crc32(kind + payload))
rows = b''.join(b'\x00' + rgba[y*width*4:(y+1)*width*4] for y in range(height))
png = b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>2I5B', width, height, 8, 6, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(rows)) + chunk(b'IEND', b'')
Path('/tmp/nokia-hd-bitmap-comparison.png').write_bytes(png)
print('Diagnostic: /tmp/nokia-hd-bitmap-comparison.png (1x/2x/3x/4x left to right, equal final size)')
