#!/usr/bin/env python3
"""Run actual MRP presenter with deterministic Android/producer doubles; no GPU simulation."""
from pathlib import Path
import os
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JDK = Path(os.environ.get('JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
sources = {
'android/content/Context.java': 'package android.content; public class Context {}',
'android/os/Looper.java': '''package android.os; public class Looper {
 public static Looper getMainLooper(){return new Looper();} }''',
'android/os/HandlerThread.java': '''package android.os; public class HandlerThread {
 public HandlerThread(String n){} public void start(){} public Looper getLooper(){return new Looper();}
 public boolean quitSafely(){return true;} }''',
'android/os/Handler.java': '''package android.os; public class Handler {
 static final java.util.ArrayList<Runnable> ready=new java.util.ArrayList<>();
 static final java.util.ArrayList<Runnable> later=new java.util.ArrayList<>();
 public Handler(Looper l){} public boolean post(Runnable r){ready.add(r);return true;}
 public boolean postDelayed(Runnable r,long delay){(delay==0?ready:later).add(r);return true;}
 public void removeCallbacks(Runnable r){ready.removeIf(x->x==r);later.removeIf(x->x==r);}
 public static void drain(){int n=100;while(!ready.isEmpty()){if(--n==0)throw new AssertionError("unbounded immediate queue");ready.remove(0).run();}}
 public static void tick(){ready.addAll(later);later.clear();drain();}
 public static int pending(){return ready.size()+later.size();} }''',
'android/view/View.java': '''package android.view; public class View {
 public static final int GONE=8,VISIBLE=0;
 public View(android.content.Context c){} public void setVisibility(int v){} public void invalidate(){}
 public int getWidth(){return 800;} public int getHeight(){return 400;}
 protected void onDraw(android.graphics.Canvas c){} protected void onAttachedToWindow(){}
 protected void onDetachedFromWindow(){} public void onWindowFocusChanged(boolean f){} }''',
'android/widget/FrameLayout.java': '''package android.widget; public class FrameLayout extends android.view.View {
 public FrameLayout(android.content.Context c){super(c);} public void setBackgroundColor(int c){}
 public void addView(android.view.View v,LayoutParams p){}
 public static class LayoutParams {public static final int MATCH_PARENT=-1;public LayoutParams(int w,int h){}} }''',
'android/graphics/Bitmap.java': '''package android.graphics; public class Bitmap {
 public enum Config{RGB_565} public static int creations,copies;
 public static Bitmap createBitmap(int w,int h,Config c){if(w!=240||h!=320)throw new AssertionError("native dimensions");creations++;return new Bitmap();}
 public Bitmap copy(Config c,boolean mutable){copies++;return new Bitmap();} }''',
'android/graphics/Color.java': 'package android.graphics; public class Color{public static final int BLACK=0xff000000;}',
'android/graphics/Paint.java': '''package android.graphics; public class Paint{
 public void setFilterBitmap(boolean v){if(v)throw new AssertionError("nearest upload");}
 public void setAntiAlias(boolean v){} public void setDither(boolean v){} }''',
'android/graphics/Rect.java': '''package android.graphics; public class Rect{
 public int left,top,right,bottom;public Rect(){}public Rect(int a,int b,int c,int d){set(a,b,c,d);}
 public void set(int a,int b,int c,int d){left=a;top=b;right=c;bottom=d;} }''',
'android/graphics/Canvas.java': '''package android.graphics; public class Canvas{
 final int w,h;public Canvas(int w,int h){this.w=w;this.h=h;}
 public int getWidth(){return w;}public int getHeight(){return h;}public void drawColor(int c){}
 public void drawBitmap(Bitmap b,Rect s,Rect d,Paint p){if(d.right!=w||d.bottom!=h)throw new AssertionError("whole producer frame");} }''',
'android/graphics/SurfaceTexture.java': '''package android.graphics; public class SurfaceTexture{
 public int width=240,height=320;public void setDefaultBufferSize(int w,int h){width=w;height=h;} }''',
'android/view/Surface.java': '''package android.view; public class Surface{
 public static int posts;public int forcedWidth,forcedHeight;public boolean valid=true;
 final android.graphics.SurfaceTexture texture;public Surface(android.graphics.SurfaceTexture t){texture=t;}
 public boolean isValid(){return valid;}public android.graphics.Canvas lockCanvas(Object ignored){return new android.graphics.Canvas(forcedWidth>0?forcedWidth:texture.width,forcedHeight>0?forcedHeight:texture.height);}
 public void unlockCanvasAndPost(android.graphics.Canvas c){posts++;} }''',
'com/nokia/ultra/MrpRuntime.java': '''package com.nokia.ultra;class MrpRuntime{
 boolean fresh=true;int copies;boolean copyFrame(android.graphics.Bitmap b){if(!fresh)return false;fresh=false;copies++;return true;} }''',
'com/nokia/ultra/GameGraphicsPolicy.java': '''package com.nokia.ultra;class GameGraphicsPolicy{
 static String normalizeFilter(String f){return f;}static String effectiveFilter(String f,int s){return s==1?"nearest":f;}static int normalizeUpscale(int s){return Math.max(1,Math.min(4,s));} }''',
'com/nokia/ultra/SisPresentationView.java': '''package com.nokia.ultra;class SisPresentationView extends android.view.View{
 interface Listener{void onSurfaceReady(android.view.Surface s);void onSurfaceSizeChanged();void onSurfaceDestroyed();void onRenderError(String m);default void onRenderFatal(String m){}}
 static SisPresentationView last;final Listener listener;final android.graphics.SurfaceTexture texture=new android.graphics.SurfaceTexture();
 android.view.Surface surface;int redraws;SisPresentationView(android.content.Context c,String f,int s,Listener l){super(c);listener=l;last=this;}
 void setSourceSize(int w,int h){if(w!=240||h!=320)throw new AssertionError("filter neighborhood changed");}
 android.graphics.SurfaceTexture getInputSurfaceTexture(){return surface==null?null:texture;}
 void ready(){surface=new android.view.Surface(texture);listener.onSurfaceReady(surface);}
 boolean stretch;void setStretchToFill(boolean s){stretch=s;redraws++;}
  void updateGraphics(String f,int s){}void setDisplayPixelScale(float x,float y){}void requestPresentationRedraw(){redraws++;}
 String getGraphicsStatus(){return "test";}void release(){listener.onSurfaceDestroyed();} }''',
'com/nokia/ultra/MrpPresentationHarness.java': '''package com.nokia.ultra;
import android.os.Handler;import android.view.Surface;import android.graphics.Bitmap;
public class MrpPresentationHarness{
 static int checks;static void check(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
 public static void main(String[] args){
  MrpRuntime runtime=new MrpRuntime();MrpPresentationView view=new MrpPresentationView(new android.content.Context(),runtime,"linear",1);
  view.onAttachedToWindow();SisPresentationView gl=SisPresentationView.last;gl.ready();view.setRunning(true);Handler.drain();
  check(Surface.posts==1&&runtime.copies==1&&Bitmap.creations==1,"initial native bitmap/upload");
  Handler.tick();check(Surface.posts==1,"unchanged native frame not uploaded");
  view.setRunning(false);Handler.drain();int baseline=Surface.posts;
  for(int scale=1;scale<=4;scale++){
   view.updateGraphics("hq2x+dot",scale);Handler.drain();
   check(gl.texture.width==240*scale&&gl.texture.height==320*scale,"actual 1..4 producer buffers");
   check(Surface.posts==baseline+(scale==1?0:1),"one retained upload per multiplier change");baseline=Surface.posts;
   view.updateGraphics("sharp+crt",scale);Handler.drain();
   check(Surface.posts==baseline,"filter-only change retains OES producer buffer");
   view.setDisplayPixelScale(1.25f,1.5f);Handler.drain();check(Surface.posts==baseline,"display-only change does not upload bitmap");
   view.updateGraphics("sharp+crt",scale);Handler.drain();check(Surface.posts==baseline,"identical graphics update does nothing");
  }
  int copyCount=runtime.copies;view.requestRetainedFrame();Handler.drain();check(Surface.posts==baseline+1,"explicit retained request still uploads");
  check(runtime.copies==copyCount,"paused restore uses retained bitmap");baseline=Surface.posts;
  gl.listener.onSurfaceDestroyed();gl.ready();Handler.drain();check(Surface.posts==baseline+1,"recreated producer receives retained bitmap");baseline=Surface.posts;
  gl.surface.forcedWidth=240;gl.surface.forcedHeight=320;view.updateGraphics("sharp+crt",3);Handler.drain();
  check(Surface.posts==baseline+1&&Handler.pending()==1,"wrong-sized producer schedules bounded retry");
  gl.surface.forcedWidth=gl.surface.forcedHeight=0;Handler.tick();check(Surface.posts==baseline+2&&Handler.pending()==0,"resized producer retry terminates");
  baseline=Surface.posts;runtime.fresh=true;view.setRunning(true);Handler.drain();check(Surface.posts==baseline+1&&runtime.copies==copyCount+1,"fresh native frame still uploads");
  view.release();Handler.drain();check(Handler.pending()==0,"release cancels upload polling");
  check(Bitmap.creations==1&&Bitmap.copies==0,"normal path retains one native bitmap");
  System.out.println("MRP presentation: "+checks+" checks; 1..4x producer storage, fixed 240x320 neighborhood, filter/display-only zero uploads, retained restore/recreation, bounded resize retry, fresh native frame and release passed");
 }
}''',
}
for name in ['MrpPresentationView', 'MrpPresentationPolicy', 'SisPresentationMath']:
    sources[f'com/nokia/ultra/{name}.java'] = (ROOT / f'app/src/main/java/com/nokia/ultra/{name}.java').read_text()
with tempfile.TemporaryDirectory(prefix='mrp-presentation-') as temporary:
    root = Path(temporary)
    for relative, content in sources.items():
        path = root / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)
    subprocess.run([str(JDK / 'bin/javac'), '-encoding', 'UTF-8', '-d', str(root / 'classes'), *map(str, root.rglob('*.java'))], check=True)
    subprocess.run([str(JDK / 'bin/java'), '-cp', str(root / 'classes'), 'com.nokia.ultra.MrpPresentationHarness'], check=True)
