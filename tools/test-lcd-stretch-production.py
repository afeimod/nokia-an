#!/usr/bin/env python3
"""Exercise production click -> host measure -> Canvas/Texture renderer -> touch.

Android/EGL/JNI are deterministic boundary doubles. The real MainActivity anonymous
onMeasure, aspect click handlers, Canvas.updateSize/setters/GL quad/GL surface callback,
MRP views, and SIS Session.draw are executed. This is not an Android GPU/device test.
"""
from pathlib import Path
import ast
import os
import re
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JDK = Path(os.environ.get('JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))

def block(text, signature):
    masked = re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'', lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), text)
    start = masked.index(signature)
    opening = masked.index('{', start)
    depth = 0
    for end in range(opening, len(masked)):
        depth += (masked[end] == '{') - (masked[end] == '}')
        if not depth:
            return text[start:end+1]
    raise AssertionError(signature)

def replace(template, **values):
    for key, value in values.items():
        template = template.replace('__' + key + '__', value)
    return template

main = (ROOT / 'app/src/main/java/com/nokia/ultra/MainActivity.java').read_text()
canvas = (ROOT / 'runtime/jlmod/src/java/javax/microedition/lcdui/Canvas.java').read_text()
sis = (ROOT / 'app/src/main/java/com/nokia/ultra/SisPresentationView.java').read_text()
# Reuse explicit Android upload-boundary doubles, never execute the other test at import.
fixture_tree = ast.parse((ROOT / 'tools/test-mrp-presentation.py').read_text())
sources = next(ast.literal_eval(n.value) for n in fixture_tree.body if isinstance(n, ast.Assign) and any(isinstance(t, ast.Name) and t.id == 'sources' for t in n.targets))
sources.pop('com/nokia/ultra/MrpPresentationHarness.java')
sources['android/content/SharedPreferences.java'] = '''package android.content;
public interface SharedPreferences {String getString(String k,String d);int getInt(String k,int d);boolean getBoolean(String k,boolean d);Editor edit();interface Editor{Editor putString(String k,String v);Editor putInt(String k,int v);Editor putBoolean(String k,boolean v);void apply();}}'''
sources['android/content/Context.java'] = '''package android.content;import java.util.*;public class Context {
 public static final int MODE_PRIVATE=0;public Context getApplicationContext(){return this;}
 static final Map<String,Object> values=new HashMap<>();
 public SharedPreferences getSharedPreferences(String n,int m){return new SharedPreferences(){
 public String getString(String k,String d){return (String)values.getOrDefault(k,d);}public int getInt(String k,int d){return (Integer)values.getOrDefault(k,d);}public boolean getBoolean(String k,boolean d){return (Boolean)values.getOrDefault(k,d);}
 public Editor edit(){return new Editor(){public Editor putString(String k,String v){values.put(k,v);return this;}public Editor putInt(String k,int v){values.put(k,v);return this;}public Editor putBoolean(String k,boolean v){values.put(k,v);return this;}public void apply(){}};}};}}
'''
sources['android/view/View.java'] = '''package android.view;public class View {
 public static final int GONE=8,VISIBLE=0;public int width=352,height=416,visibility=0;public View(android.content.Context c){}public void setVisibility(int v){visibility=v;}public void invalidate(){}public void postInvalidate(){}
 public int getWidth(){return width;}public int getHeight(){return height;}public void setSize(int w,int h){width=w;height=h;}public void setFocusable(boolean b){}
 protected void onDraw(android.graphics.Canvas c){}protected void onAttachedToWindow(){}protected void onDetachedFromWindow(){}public void onWindowFocusChanged(boolean f){}public boolean onTouchEvent(MotionEvent e){return false;}public boolean performClick(){return true;}
 protected void onMeasure(int w,int h){setSize(MeasureSpec.getSize(w),MeasureSpec.getSize(h));}public void measure(int w,int h){onMeasure(w,h);}
 public static class MeasureSpec{public static final int EXACTLY=1073741824;public static int getSize(int v){return v&0x3fffffff;}public static int makeMeasureSpec(int s,int m){return s|m;}}}
'''
sources['android/widget/FrameLayout.java'] = '''package android.widget;import java.util.*;public class FrameLayout extends android.view.View {
 public final List<android.view.View> children=new ArrayList<>();public FrameLayout(android.content.Context c){super(c);}public void setBackgroundColor(int c){}
 public void addView(android.view.View v,LayoutParams p){children.add(v);v.setSize(width,height);}
 @Override public void setSize(int w,int h){super.setSize(w,h);if(children!=null)for(android.view.View v:children)v.setSize(w,h);}
 public static class LayoutParams{public static final int MATCH_PARENT=-1;public LayoutParams(int w,int h){if(w!=-1||h!=-1)throw new AssertionError("presenter must match complete LCD");}}}
'''
sources['android/view/MotionEvent.java'] = '''package android.view;public class MotionEvent {
 public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,ACTION_POINTER_UP=6;final int a;final float x,y;public MotionEvent(int a,float x,float y){this.a=a;this.x=x;this.y=y;}public int getActionMasked(){return a;}public int getPointerId(int i){return 5;}public int findPointerIndex(int p){return p==5?0:-1;}public int getActionIndex(){return 0;}public float getX(){return x;}public float getY(){return y;}public float getX(int i){return x;}public float getY(int i){return y;}}
'''
sources['android/graphics/RectF.java'] = '''package android.graphics;public class RectF {public float left,top,right,bottom;public void set(float l,float t,float r,float b){left=l;top=t;right=r;bottom=b;}public float width(){return right-left;}public float height(){return bottom-top;}public boolean contains(float x,float y){return x>=left&&x<right&&y>=top&&y<bottom;}}'''
sources['android/graphics/Canvas.java'] = '''package android.graphics;public class Canvas {
 final int w,h;public Rect last;public RectF lastFloat;public Canvas(int w,int h){this.w=w;this.h=h;}public int getWidth(){return w;}public int getHeight(){return h;}public void drawColor(int c){}public void clipRect(int a,int b,int c,int d){}public void restoreToCount(int n){}
 public void drawBitmap(Bitmap b,Rect s,Rect d,Paint p){last=new Rect(d.left,d.top,d.right,d.bottom);}}
'''
sources['android/view/SurfaceView.java'] = '''package android.view;public class SurfaceView extends View {
 public final Holder holder=new Holder();public SurfaceView(){super(null);}public Holder getHolder(){return holder;}public static class Holder{public int width,height;public void setFixedSize(int w,int h){width=w;height=h;}public void setSizeFromLayout(){width=height=0;}}}
'''
sources['android/opengl/GLSurfaceView.java'] = '''package android.opengl;public class GLSurfaceView extends android.view.SurfaceView {}'''
sources['com/nokia/ultra/MrpRuntime.java'] = '''package com.nokia.ultra;import java.util.*;class MrpRuntime {
 static MrpRuntime last;final List<int[]> touches=new ArrayList<>();boolean fresh=true;MrpRuntime(android.content.Context c,MrpGameView.Listener l){last=this;}boolean copyFrame(android.graphics.Bitmap b){boolean v=fresh;fresh=false;return v;}void mouse(int type,int x,int y){touches.add(new int[]{type,x,y});}void start(java.io.File f,java.io.File r){}boolean key(int k,boolean b){return true;}void releaseAllKeys(){}void pause(){}void resume(){}void setMuted(boolean m){}void replyDialog(boolean a,String t){}void close(){}}
'''
# Real SIS draw loop, with EGL/GL calls captured at the platform boundary. No substituted viewport.
sources['com/nokia/ultra/SisPresentationView.java'] = replace(r'''package com.nokia.ultra;
import android.content.Context;import android.view.*;import android.graphics.*;import android.os.*;import java.util.concurrent.atomic.AtomicBoolean;
class SisPresentationView extends View {
 interface Listener{void onSurfaceReady(Surface s);void onSurfaceSizeChanged();void onSurfaceDestroyed();void onRenderError(String m);default void onRenderFatal(String m){}}
 static SisPresentationView last;final Listener listener;final Handler renderHandler=new Handler(Looper.getMainLooper());final AtomicBoolean releaseRequested=new AtomicBoolean();boolean stretchToFill;
 final android.graphics.SurfaceTexture texture=new android.graphics.SurfaceTexture();Surface surface;Size sourceSize=new Size(240,320);Scale displayScale=new Scale(1,1);String graphicsStatus="";GraphicsChoice graphicsChoice=new GraphicsChoice("nearest",1,false);Session current;
 SisPresentationView(Context c,String f,int scale,Listener l){super(c);listener=l;last=this;}
 void setSourceSize(int w,int h){sourceSize=new Size(w,h);if(current!=null)current.source=sourceSize;}
 android.graphics.SurfaceTexture getInputSurfaceTexture(){return surface==null?null:texture;}
 void ready(){current=new Session();surface=new Surface(texture);listener.onSurfaceReady(surface);current.requestDraw();}
 void setDisplayPixelScale(float x,float y){displayScale=new Scale(x,y);if(current!=null)renderHandler.post(current::requestDraw);}
 void updateGraphics(String f,int s){}void requestPresentationRedraw(){if(current!=null)current.requestDraw();}String getGraphicsStatus(){return graphicsStatus;}void release(){releaseRequested.set(true);listener.onSurfaceDestroyed();}
 __STRETCH__
 __CHOICE__
 final java.util.concurrent.atomic.AtomicLong touchGeometryRevision=new java.util.concurrent.atomic.AtomicLong();
 void invalidateTouchViewport(){touchGeometryRevision.incrementAndGet();}
 PresentedTouchViewport presentedTouchViewport;
 class PresentedTouchViewport{PresentedTouchViewport(long rev,Session s,SisPresentationMath.TouchViewport vp){}}
 static class Size{final int width,height;Size(int w,int h){width=w;height=h;}}static class Scale{final float x,y;Scale(float a,float b){x=a;y=b;}}
 boolean isCurrent(Session s){return current==s;}void report(Session s,String m){}void require(boolean b,String m){if(!b)throw new IllegalStateException(m);}
 final class Session {
 final SurfaceTexture outputTexture=new SurfaceTexture();SurfaceTexture producerTexture=texture;Object display=new Object(),window=new Object();final SisPresentationMath.OutputGeometry outputGeometry=new SisPresentationMath.OutputGeometry(getWidth(),getHeight());
 Size source=sourceSize;boolean disposed,failed,outputGeometryDirty=true,framePending,hasFrame=true,drawQueued;GraphicsChoice appliedGraphics=graphicsChoice;final int[] actual=new int[2];final float[] transform=new float[16];int oesTexture=1;
 int[] fittedViewport;boolean fittedStretch;int fittedSourceWidth,fittedSourceHeight,fittedWindowWidth,fittedWindowHeight;String reportedFallback="";final Processor postProcessor=new Processor();
 void makeCurrent(){}void rebuildGraphics(){appliedGraphics=graphicsChoice;}
 void requestDraw(){draw();}
 __BUFFER__
 __DRAW__
 }
 static class Processor {int[] viewport;int draws;void drawExternal(int t,int w,int h,float[] m,int x,int y,int vw,int vh,boolean changed){viewport=new int[]{x,y,vw,vh};draws++;}String getFallbackReason(){return "";}boolean isAdaptiveBitmapApplied(){return false;} public String getAppliedFilterChain(){return "nearest";}}
 static class EGL14 {static final int EGL_WIDTH=1,EGL_HEIGHT=2;static boolean eglQuerySurface(Object d,Object w,int field,int[] a,int off){SisPresentationView v=last;SurfaceTexture t=v.current.outputTexture;a[off]=field==1?t.width:t.height;return true;}static boolean eglSwapBuffers(Object d,Object w){return true;}}
 static class GLES20 {static final int GL_FRAMEBUFFER=1,GL_COLOR_BUFFER_BIT=2,GL_NO_ERROR=0;static int[] clearViewport;static void glBindFramebuffer(int a,int b){}static void glViewport(int x,int y,int w,int h){clearViewport=new int[]{x,y,w,h};}static void glClearColor(int a,int b,int c,int d){}static void glClear(int a){}static int glGetError(){return 0;}}
}
''', CHOICE=block(sis, 'private static final class GraphicsChoice'), STRETCH=block(sis, 'public void setStretchToFill(boolean stretch)'), BUFFER=block(sis, 'private void updateOutputBuffer()'), DRAW=block(sis, 'private void draw()'))
sources['android/graphics/SurfaceTexture.java'] = '''package android.graphics;public class SurfaceTexture {
 public int width=240,height=320;public void setDefaultBufferSize(int w,int h){width=w;height=h;}public void updateTexImage(){}public void getTransformMatrix(float[] m){}
}'''
# The production Canvas layout and render-quad writers are extracted intact.
sources['javax/microedition/lcdui/Canvas.java'] = replace(r'''package javax.microedition.lcdui;
import java.util.*;import java.nio.*;import android.graphics.*;import android.view.*;import android.opengl.*;import javax.microedition.lcdui.graphics.PresentationPolicy;
public class Canvas {
 static final Set<Canvas> liveCanvases=new LinkedHashSet<>();static float[] hostPresentationPixelScale={1,1};static boolean presentationStretch;
 static final Settings settings=new Settings();PresentationPolicy presentationGraphics=new PresentationPolicy("nearest",1);boolean hostViewportOverride=true,visible=true,fullscreen=true;
 int width=176,height=208,maxHeight=208,hostLogicalWidth=176,hostLogicalHeight=208,hostLogicalContentHeight,displayWidth=352,displayHeight=416,onWidth,onHeight,onX,onY,logicalLayoutHeight;
 float logicalSoftBarTextScale=1;final Handler presentationHandler=new Handler();final Object bufferLock=new Object(),surfaceLock=new Object();Counter fpsCounter;Image offscreenCopy;final RectF virtualScreen=new RectF();final SoftBar softBar=new SoftBar();final CanvasWrapper canvasWrapper=new CanvasWrapper();final Renderer renderer=new Renderer();final TextureEglView textureEglView=new TextureEglView();SurfaceView innerView=textureEglView;
 static class TextureEglView extends SurfaceView {void setDisplayPixelScale(float x,float y){holder.setFixedSize(Math.round(getWidth()*x),Math.round(getHeight()*y));}}
 int fixedSurfaceWidth,fixedSurfaceHeight,cancels,flushes;
 public Canvas(int w,int h){width=hostLogicalWidth=w;height=maxHeight=hostLogicalHeight=h;liveCanvases.add(this);}
 boolean sizeChangedCalled;final ViewCallbacks callbacks=new ViewCallbacks();
 public void measureHost(int w,int h){innerView.setSize(w,h);callbacks.updateDisplaySize(w,h);updatePresentationSurfaceSize();renderer.onSurfaceChanged(innerView.holder.width,innerView.holder.height);}
 public void hideForSettings(){doHideNotify();}public void restoreSameSize(){callbacks.updateDisplaySize(displayWidth,displayHeight);doShowNotify();}public int flushes(){return flushes;}public int sizeEvents(){return Display.sizeEvents;}public void legacyProfile(){settings.screenScaleType=0;settings.screenScaleRatio=75;settings.screenPadding=12;}
 void showNotify(){}void hideNotify(){}
 __HIDE__
 __SHOW__
 __CHECKSIZE__
 final class ViewCallbacks{final SurfaceView mView=innerView;__DISPLAY_SIZE__}
 static class Display{static int sizeEvents;static void postEvent(Object event){sizeEvents++;}}static class CanvasEvent{static final int SIZE_CHANGED=1;static Object getInstance(Canvas c,int event,int w,int h){return new Object();}}
 public float[] bounds(){return new float[]{virtualScreen.left,virtualScreen.top,virtualScreen.right,virtualScreen.bottom};}public float[] quad(){float[] a=new float[16];renderer.vbo.rewind();renderer.vbo.get(a);return a;}public int[] physical(){return new int[]{innerView.holder.width,innerView.holder.height};}public int[] guest(){return new int[]{width,height};}public int[] point(float x,float y){return new int[]{convertPointerX(x),convertPointerY(y)};}public int cancels(){return cancels;}
 public float[] softwareOutput(){android.graphics.Canvas c=new android.graphics.Canvas(displayWidth,displayHeight);onDraw(c);return new float[]{c.lastFloat.left,c.lastFloat.top,c.lastFloat.right,c.lastFloat.bottom};}int beginLcdContentLayer(android.graphics.Canvas c){return -1;}static class Counter{void increment(){}}public void disableGraphics(){presentationGraphics=null;}public static void drain(){for(Canvas c:liveCanvases)c.presentationHandler.drain();}void cancelPointerInput(){cancels++;}void flushToScreen(){flushes++;}void refreshControlLayout(){}void repaintInternal(){}static float[] textureLimits(Image i){return new float[]{1,1};}
 public static void setPresentationGraphicsOverride(String f,int s){for(Canvas c:liveCanvases)c.presentationGraphics=new PresentationPolicy(f,s);}public static String getRenderScaleStatus(){return "host-test";}
 __STRETCH__
 __AXES__
 __SURFACE__
 __SIZE__
 __SOFTWARE__
 __BITMAP_FILTER__
 __X__
 __Y__
 final class SoftBar {final RectF bounds=new RectF();float textScale=1;void resize(){bounds.set(0,0,0,0);}void closeMenu(){}}
 static class Settings{boolean screenFilter;int graphicsMode=2,screenBackgroundColor=0,screenPadding=0,screenWidth=176,screenHeight=208,screenScaleRatio=100,screenScaleType=1,screenGravity=2;}
 static class ContextHolder{static VirtualKeyboard getVk(){return null;}}static class VirtualKeyboard{boolean isPhone(){return false;}float getPhoneKeyboardHeight(int w,int h){return 0;}}
 static class SkinLayer{static SkinLayer getInstance(){return null;}boolean hasDisplayFrame(){return false;}void resize(RectF r,int x,int y,int w,int h){}}
 static class Image{int w,h;static class RenderBitmap{void prepareToDraw(){}}RenderBitmap getRenderBitmap(){return new RenderBitmap();}static Image createImage(int w,int h){Image i=new Image();i.w=w;i.h=h;return i;}int getWidth(){return w;}int getHeight(){return h;}void setSize(int w,int h){this.w=w;this.h=h;}}
 static class CanvasWrapper{android.graphics.Canvas target;void setFilterBitmap(boolean filter){}void bind(android.graphics.Canvas c){target=c;}void clear(int c){}void drawImage(Image i,RectF r){target.lastFloat=new RectF();target.lastFloat.set(r.left,r.top,r.right,r.bottom);}float getTextHeight(){return 10;}}
 static class Handler{final ArrayDeque<Runnable> work=new ArrayDeque<>();void post(Runnable r){work.add(r);}void drain(){while(!work.isEmpty())work.remove().run();}}
 final class Renderer {final FloatBuffer vbo=FloatBuffer.allocate(16);int viewportWidth,viewportHeight;Program program;void glViewport(int x,int y,int w,int h){if(w!=innerView.holder.width||h!=innerView.holder.height)throw new AssertionError("actual GL surface viewport");}void glScissor(int x,int y,int w,int h){}void glUniform2f(int n,float x,float y){}
 __QUAD__
 __GLSURFACE__
 }static class GL10{}static class Program{int uPixelDelta=-1;}
}
''', HIDE=block(canvas, 'public void doHideNotify()'), SHOW=block(canvas, 'public void doShowNotify()'), CHECKSIZE=block(canvas, 'private boolean checkSizeChanged()'), DISPLAY_SIZE=block(canvas, 'private void updateDisplaySize(int newWidth, int newHeight)'), STRETCH=block(canvas, 'public static void setPresentationStretch(boolean stretch)'), AXES=block(canvas, 'public static void setHostPresentationPixelScale(float sx, float sy)'), SURFACE=block(canvas, 'private void updatePresentationSurfaceSize()'), SIZE=block(canvas, 'public void updateSize()'), SOFTWARE=block(canvas, 'public void onDraw(android.graphics.Canvas canvas)'), BITMAP_FILTER=block(canvas, 'private boolean presentationBitmapFilter()'), X=block(canvas, 'private int convertPointerX(float x)'), Y=block(canvas, 'private int convertPointerY(float y)'), QUAD=block(canvas, 'public void updateSize(float gl, float gt, float gr, float gb, float th, float tw)'), GLSURFACE=block(canvas, 'public void onSurfaceChanged(int width, int height)'))
measure = block(block(main, 'private void startJava(String path, String name)'), 'protected void onMeasure(int widthSpec, int heightSpec)')
main_methods = '\n'.join(block(main, signature) for signature in ['private void javaAspectOptions()', 'private void mrpAspectOptions(boolean floating)', 'private String applyLiveMrpGraphics()', 'private String applyLiveGameGraphics(boolean javaGame)'])
sources['com/nokia/ultra/LcdStretchHarness.java'] = replace(r'''package com.nokia.ultra;
import java.util.*;import android.view.*;import android.widget.*;import android.content.*;import android.os.Handler;import javax.microedition.lcdui.Canvas;
public class LcdStretchHarness extends Context {
 static int checks;static void check(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}static void same(int[] a,int[] b,String m){check(Arrays.equals(a,b),m+" "+Arrays.toString(a)+" vs "+Arrays.toString(b));}
 int lcdRotation;final Handset handset=new Handset();final Shell shell=new Shell();boolean javaRunning=true,nativeRunning,nativeLaunchReady,nativeAttached;Native nativePresentation;final Eka eka=new Eka();MrpGameView mrpGame;RowAction click;
 final Handset lcd=handset;static class Handset{float lcdWidth=352,lcdHeight=416;float getScaleX(){return lcdWidth/352;}float getScaleY(){return lcdHeight/416;}}static class Shell{float scale=1;}static class Native{void updateGraphics(String f,int n,boolean auto){}}static class Eka{Eka getProfile(){return this;}boolean supportsBitmapReconstruction(){return true;}boolean setRenderScale(int s){return true;}}
 interface RowAction{void accept(DeviceServices.Row r);}void list(String t,List<DeviceServices.Row> r,RowAction a,Runnable refresh){click=a;}void showMrpGraphicsChoices(String t,List<DeviceServices.Row> r,RowAction a,boolean f,Runnable refresh,Runnable back){click=a;}void select(int i){}void foot(String a,Runnable r,String b,Runnable s){}void notice(String t,String m){}void accept(){}void back(){}void mrpGraphicsOptions(boolean f){}void updateNativeRenderBuffer(){}
 // LCD color compositing is outside this geometry fixture, as in beginLcdContentLayer above.
 void applyEffectiveLcdScreenFilter(){}
 __METHODS__
 FrameLayout javaViewport(){return new FrameLayout(this){__MEASURE__};}
 void javaChoose(boolean stretch){javaAspectOptions();click.accept(new DeviceServices.Row("choice","",stretch?"stretch":"fit"));Canvas.drain();}
 void mrpChoose(boolean stretch){mrpAspectOptions(true);click.accept(new DeviceServices.Row("choice","",stretch?"stretch":"fit"));Handler.drain();}
 static void javaScenario(int guestWidth,int guestHeight,int lcdWidth,int lcdHeight,float sx,float sy){
  LcdStretchHarness h=new LcdStretchHarness();h.handset.lcdWidth=352*sx;h.handset.lcdHeight=416*sy;
  FrameLayout host=h.javaViewport();host.measure(View.MeasureSpec.makeMeasureSpec(lcdWidth,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(lcdHeight,View.MeasureSpec.EXACTLY));
  check(host.getWidth()==lcdWidth&&host.getHeight()==lcdHeight,"production Main measure retains full LCD");
  Canvas c=new Canvas(guestWidth,guestHeight);c.measureHost(host.getWidth(),host.getHeight());h.javaChoose(false);float[] fit=c.bounds();float[] fq=c.quad();int before=c.cancels();h.javaChoose(true);float[] full=c.bounds();float[] sq=c.quad();
  check(full[0]==0&&full[1]==0&&full[2]==lcdWidth&&full[3]==lcdHeight,"stretch covers host LCD local surface");check(Arrays.equals(c.softwareOutput(),full),"actual Canvas.onDraw submits full LCD bitmap destination");
  check(fit[0]>0||fit[1]>0||fit[2]<lcdWidth||fit[3]<lcdHeight,"fit differs on non-matching LCD");
  check(sq[0]==-1&&sq[1]==1&&sq[8]==1&&sq[13]==-1,"actual GL vertex writer fills clip space");check(!Arrays.equals(fq,sq),"setting click changes actual GL quad");
  same(c.physical(),new int[]{Math.round(lcdWidth*sx),Math.round(lcdHeight*sy)},"SurfaceHolder fixed backing equals complete physical LCD");
  same(c.guest(),new int[]{guestWidth,guestHeight},"host stretch never mutates logical guest raster");same(c.point(lcdWidth/2f,lcdHeight/2f),new int[]{guestWidth/2,guestHeight/2},"stretch pointer inverse");
  check(c.cancels()>before,"live stretch cancels previous pointer ownership");h.javaChoose(false);same(c.point((fit[0]+fit[2])/2,(fit[1]+fit[3])/2),new int[]{guestWidth/2,guestHeight/2},"fit pointer inverse uses exact presentation rect");
  c.disableGraphics();c.measureHost(lcdWidth,lcdHeight);check(Arrays.equals(c.bounds(),fit),"host fit independent of optional graphics override");
 }
 static void javaHiddenSettingsScenario(){
  LcdStretchHarness h=new LcdStretchHarness();h.javaChoose(false);Canvas.setHostPresentationPixelScale(1,1);Canvas.drain();
  Canvas c=new Canvas(240,320);c.legacyProfile();c.measureHost(352,416);float[] fit=c.bounds();int[] guest=c.guest();
  check(fit[0]>0&&fit[2]<352,"precondition: retained Java game has side margins");
  c.hideForSettings();int flushes=c.flushes(),events=c.sizeEvents();h.javaChoose(true);
  check(Arrays.equals(c.bounds(),new float[]{0,0,352,416}),"hidden settings click must recompute retained Canvas before same-size return");
  check(c.flushes()==flushes,"hidden aspect update does not post a stale Surface frame");
  c.restoreSameSize();check(c.sizeEvents()==events,"same-size return does not rely on guest SIZE_CHANGED");
  check(Arrays.equals(c.softwareOutput(),new float[]{0,0,352,416}),"same-size return software destination fills LCD");
  float[] quad=c.quad();check(quad[0]==-1&&quad[1]==1&&quad[8]==1&&quad[13]==-1,"same-size return GL quad fills LCD");
  same(c.point(351,415),new int[]{239,319},"same-size return stretch touch reaches guest corner");same(c.guest(),guest,"hidden setting preserves saved guest resolution");
  c.hideForSettings();h.javaChoose(false);c.restoreSameSize();check(Arrays.equals(c.bounds(),fit),"hidden fit click restores original margins without resize");
  c.hideForSettings();h.javaChoose(true);h.javaChoose(false);h.javaChoose(true);c.restoreSameSize();check(Arrays.equals(c.bounds(),new float[]{0,0,352,416}),"multiple hidden choices use latest value");
  check(c.sizeEvents()==events,"repeated fit/stretch does not send guest dimension changes");
  c.disableGraphics();c.hideForSettings();Canvas.setPresentationStretch(false);Canvas.drain();c.restoreSameSize();check(Arrays.equals(c.bounds(),fit),"hidden no-filter fit ignores old profile scale and padding");
  c.hideForSettings();Canvas.setPresentationStretch(true);Canvas.drain();c.restoreSameSize();check(Arrays.equals(c.softwareOutput(),new float[]{0,0,352,416}),"hidden no-filter stretch reaches software destination");
  Canvas fresh=new Canvas(240,320);fresh.measureHost(352,416);check(Arrays.equals(fresh.bounds(),new float[]{0,0,352,416}),"new Canvas inherits saved host stretch");
 }
 static void mrpScenario(){
  LcdStretchHarness h=new LcdStretchHarness();h.mrpGame=new MrpGameView(h,null);h.mrpGame.setSize(352,416);h.mrpGame.setDisplayPixelScale(2,1.5f);
  MrpRuntime runtime=MrpRuntime.last;SisPresentationView gl=SisPresentationView.last;gl.ready();h.mrpChoose(false);int[] fit=gl.current.postProcessor.viewport;
  same(new int[]{gl.getWidth(),gl.getHeight()},new int[]{352,416},"MRP child TextureView occupies full LCD");same(new int[]{gl.current.outputTexture.width,gl.current.outputTexture.height},new int[]{704,624},"actual SIS output SurfaceTexture physical backing");
  check(fit[0]>0&&fit[2]<704,"production SIS draw fits guest inside physical LCD");int draws=gl.current.postProcessor.draws;
  h.mrpGame.onTouchEvent(new MotionEvent(MotionEvent.ACTION_DOWN,176,208));h.mrpChoose(true);
  same(gl.current.postProcessor.viewport,new int[]{0,0,704,624},"MRP click to real SIS drawExternal fills physical EGL window");check(gl.current.postProcessor.draws>draws,"retained static frame redraws on aspect switch");
  same(runtime.touches.get(runtime.touches.size()-1),new int[]{3,120,160},"MRP switching presentation pairs old touch release");
  h.mrpGame.onTouchEvent(new MotionEvent(MotionEvent.ACTION_DOWN,351,415));same(runtime.touches.get(runtime.touches.size()-1),new int[]{2,239,319},"stretch far LCD corner inverse touch");
  int stableTouches=runtime.touches.size();h.mrpGame.setDisplayPixelScale(2,1.5f);check(runtime.touches.size()==stableTouches,"unchanged ancestor axes preserve active pointer");
  h.mrpGame.setDisplayPixelScale(1,1);same(runtime.touches.get(runtime.touches.size()-1),new int[]{3,239,319},"ancestor transform releases previous pointer");Handler.drain();
  h.mrpChoose(false);int touches=runtime.touches.size();check(!h.mrpGame.onTouchEvent(new MotionEvent(MotionEvent.ACTION_DOWN,1,208))&&runtime.touches.size()==touches,"fit letterbox does not become guest touch");
  h.mrpGame.onTouchEvent(new MotionEvent(MotionEvent.ACTION_DOWN,176,208));same(runtime.touches.get(runtime.touches.size()-1),new int[]{2,120,160},"fit image midpoint inverse touch");
  // Execute actual fallback.onDraw after a fatal renderer callback using retained producer data.
  MrpPresentationView p=(MrpPresentationView)h.mrpGame.children.get(0);p.onAttachedToWindow();p.setRunning(true);Handler.drain();gl.listener.onRenderFatal("test forced fallback");Handler.drain();
  View fallback=p.children.get(1);android.graphics.Canvas target=new android.graphics.Canvas(352,416);try{java.lang.reflect.Method draw=fallback.getClass().getDeclaredMethod("onDraw",android.graphics.Canvas.class);draw.setAccessible(true);h.mrpChoose(true);draw.invoke(fallback,target);}catch(Exception e){throw new RuntimeException(e);}
  check(target.last!=null&&target.last.left==0&&target.last.top==0&&target.last.right==352&&target.last.bottom==416,"production Canvas fallback also covers complete LCD");h.mrpGame.release();Handler.drain();
 }
 public static void main(String[] args){javaScenario(176,208,352,416,2,1);javaScenario(240,320,352,416,1,1);javaScenario(320,240,416,352,1.25f,1.75f);javaHiddenSettingsScenario();mrpScenario();System.out.println("LCD stretch production: "+checks+" checks; real setting callbacks/Main measure/Canvas layout+GL+Surface/MRP+SIS draw/fallback/touch passed; Android/EGL boundary doubles, no device GPU");}
}
class DeviceServices{static class Row{final String title,detail,key;Row(String a,String b,String c){title=a;detail=b;key=c;}}}
''', METHODS=main_methods, MEASURE=measure)
for name in ['MrpGameView', 'MrpPresentationView', 'MrpPresentationPolicy', 'SisPresentationMath', 'GameGraphicsPolicy', 'GameGraphicsSettings', 'JavaResolutionPolicy', 'LcdDisplayPolicy', 'EightWayDirectionPolicy']:
    sources[f'com/nokia/ultra/{name}.java'] = (ROOT / f'app/src/main/java/com/nokia/ultra/{name}.java').read_text()
sources['javax/microedition/lcdui/graphics/PresentationPolicy.java'] = (ROOT / 'runtime/jlmod/src/java/javax/microedition/lcdui/graphics/PresentationPolicy.java').read_text()
variants = [('production', {})]
if '--verify-mutants' in sys.argv:
    variants += [
        ('old-main-3-to-4-parent', {'com/nokia/ultra/LcdStretchHarness.java': ('super.onMeasure(widthSpec, heightSpec);', '''float ratio=(240f/320f)*lcd.getScaleY()/lcd.getScaleX();int w=MeasureSpec.getSize(widthSpec),h=MeasureSpec.getSize(heightSpec);super.onMeasure(MeasureSpec.makeMeasureSpec(Math.min(w,Math.round(h*ratio)),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(Math.min(h,Math.round(w/ratio)),MeasureSpec.EXACTLY));''')}),
        ('ignored-java-choice', {'javax/microedition/lcdui/Canvas.java': ('presentationStretch = stretch;', 'presentationStretch = false;')}),
        ('hidden-java-choice-retains-old-geometry', {'javax/microedition/lcdui/Canvas.java': ('if (canvas.displayWidth > 0 && canvas.displayHeight > 0) canvas.updateSize();', 'if (canvas.visible) canvas.updateSize();')}),
        ('host-fit-depends-on-filter', {'javax/microedition/lcdui/Canvas.java': ('if (presentationGraphics != null || hostViewportOverride)', 'if (presentationGraphics != null)')}),
        ('mrp-choice-does-not-reach-renderer', {'com/nokia/ultra/MrpPresentationView.java': ('graphics.setStretchToFill(stretch);', '/* missing presenter update */')}),
    ]
with tempfile.TemporaryDirectory(prefix='lcd-stretch-production-') as temporary:
    for label, mutations in variants:
        out = Path(temporary) / label
        for name, content in sources.items():
            if name in mutations:
                old, new = mutations[name]
                assert content.count(old) == 1, (label, old)
                content = content.replace(old, new)
            path = out / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content)
        subprocess.run([str(JDK / 'bin/javac'), '-encoding', 'UTF-8', '-d', str(out / 'classes'), *map(str, out.rglob('*.java'))], check=True)
        result = subprocess.run([str(JDK / 'bin/java'), '-cp', str(out / 'classes'), 'com.nokia.ultra.LcdStretchHarness'], text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=15)
        if label == 'production':
            print(result.stdout, end='')
            result.check_returncode()
        else:
            assert result.returncode != 0 and 'AssertionError' in result.stdout, (label, result.stdout)
            print('Rejected mutation: ' + label + ' (' + next(line.strip() for line in result.stdout.splitlines() if 'AssertionError' in line) + ')')
