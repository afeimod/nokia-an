#!/usr/bin/env python3
"""Host JUnit settings/geometry checks plus verbatim Canvas geometry and touch methods.

Android collaborators are deterministic doubles; no claim about real GPU/device pixels.
"""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JDK = Path(os.environ.get('JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
JAVAC = str(JDK / 'bin/javac') if JDK.exists() else shutil.which('javac')
JAVA = str(JDK / 'bin/java') if JDK.exists() else shutil.which('java')
cache = Path('/root/.gradle/caches/modules-2/files-2.1')
jars = list(cache.glob('junit/junit/4.13.2/*/*.jar')) + list(cache.glob('org.hamcrest/hamcrest-core/1.3/*/*.jar'))
if not JAVAC or not JAVA or len(jars) < 2:
    raise SystemExit('A JDK and cached JUnit 4.13.2/Hamcrest 1.3 jars are required')


def method(source, signature):
    start = source.index(signature)
    opening = source.index('{', start)
    depth, end = 1, opening + 1
    while depth:
        if source[end] == '{': depth += 1
        elif source[end] == '}': depth -= 1
        end += 1
    return source[start:end]


canvas = (ROOT / 'runtime/jlmod/src/java/javax/microedition/lcdui/Canvas.java').read_text()
sources = {
    'android/content/SharedPreferences.java': '''package android.content;
public interface SharedPreferences {
  String getString(String key, String fallback); int getInt(String key, int fallback);
  boolean getBoolean(String key, boolean fallback); Editor edit();
  interface Editor { Editor putString(String k, String v); Editor putInt(String k, int v);
    Editor putBoolean(String k, boolean v); void apply(); }
}''',
    'android/content/Context.java': '''package android.content; public class Context {
  public static final int MODE_PRIVATE=0; public Context getApplicationContext(){return this;}
  public SharedPreferences getSharedPreferences(String name, int mode){return null;}
}''',
    'javax/microedition/lcdui/Canvas.java': '''package javax.microedition.lcdui;
public class Canvas {
  public static void setPresentationGraphicsOverride(String f, int s) {}
  public static void setPresentationStretch(boolean s) {}
}''',
}
for name in ['GameGraphicsSettings', 'GameGraphicsPolicy', 'SisPresentationMath', 'MrpPresentationPolicy']:
    sources[f'com/nokia/ultra/{name}.java'] = (ROOT / f'app/src/main/java/com/nokia/ultra/{name}.java').read_text()
for name in ['GameGraphicsSettingsTest', 'SisPresentationMathTest', 'MrpPresentationPolicyTest']:
    sources[f'com/nokia/ultra/{name}.java'] = (ROOT / f'app/src/test/java/com/nokia/ultra/{name}.java').read_text()
sources['javax/microedition/lcdui/graphics/PresentationPolicy.java'] = (ROOT / 'runtime/jlmod/src/java/javax/microedition/lcdui/graphics/PresentationPolicy.java').read_text()
sources['CanvasGeometryHarness.java'] = '''import javax.microedition.lcdui.graphics.PresentationPolicy;
public class CanvasGeometryHarness {
  static class Rect {
    float left,top,right,bottom;
    void set(float l,float t,float r,float b){left=l;top=t;right=r;bottom=b;}
    float width(){return right-left;} float height(){return bottom-top;}
  }
  static class Settings {int screenPadding,screenWidth=240,screenHeight=320,screenScaleRatio=100,screenScaleType=2,screenGravity=2;}
  static class SkinLayer {
    static SkinLayer getInstance(){return null;} boolean hasDisplayFrame(){return false;}
    void resize(Rect r,int x,int y,int w,int h){}
  }
  static class VirtualKeyboard {boolean isPhone(){return false;} float getPhoneKeyboardHeight(int w,int h){return 0;}}
  static class ContextHolder {static VirtualKeyboard getVk(){return null;}}
  static class Image {
    int w,h; static Image createImage(int w,int h){Image i=new Image();i.w=w;i.h=h;return i;}
    int getWidth(){return w;} int getHeight(){return h;} void setSize(int w,int h){this.w=w;this.h=h;}
  }
  static class SoftBar {
    Rect bounds=new Rect();float textScale=1,barHeight;
    void resize(){bounds.set(0,0,0,barHeight);}
  }
  static class Renderer {void updateSize(float l,float t,float r,float b,float y,float x){}}
  Settings settings=new Settings();SoftBar softBar=new SoftBar();Renderer renderer=new Renderer();
  Object presentationGraphics=new Object(); Object bufferLock=new Object();Image offscreenCopy;
  Rect virtualScreen=new Rect();boolean hostViewportOverride=true,presentationStretch;
  int hostLogicalWidth=240,hostLogicalHeight=320,hostLogicalContentHeight;
  int displayWidth=800,displayHeight=400,width,height,maxHeight,onWidth,onHeight,onX,onY,logicalLayoutHeight;
  float logicalSoftBarTextScale=1;float[] hostPresentationPixelScale={1,1};
  void refreshControlLayout(){} void repaintInternal(){}
  float[] textureLimits(Image i){return new float[]{1,1};}
''' + '\n'.join(method(canvas, signature) for signature in ['public void updateSize()', 'private int convertPointerX(', 'private int convertPointerY(']) + '''
  static int checks;
  static void check(boolean v,String s){checks++;if(!v)throw new AssertionError(s);}
  public static void main(String[] args){
    for(float bar:new float[]{0,40}) {
      CanvasGeometryHarness c=new CanvasGeometryHarness();c.softBar.barHeight=bar;
      c.hostPresentationPixelScale=new float[]{.5f,2f};
      c.updateSize();int guestW=c.width,guestH=c.height,max=c.maxHeight;
      int fitW=c.onWidth,fitH=c.onHeight,fitX=c.onX,fitY=c.onY;
      for(int cycle=0;cycle<10;cycle++) {
        c.presentationStretch=true;c.updateSize();
        check(c.width==guestW&&c.height==guestH&&c.maxHeight==max,"stretch guest geometry");
        check(c.onX==0&&c.onY==0&&c.onWidth==800&&c.onHeight==400-(int)bar,"stretch fills content LCD");
        check(c.virtualScreen.width()==c.onWidth&&c.virtualScreen.height()==c.onHeight,"draw and touch bounds");
        check(c.convertPointerX(400)==guestW/2&&c.convertPointerY(c.onHeight/2f)==guestH/2,"independent axis center inverse");
        check(c.convertPointerX(0)==0&&c.convertPointerY(0)==0,"top-left inverse");
        check(c.convertPointerX(799)==239&&c.convertPointerY(c.onHeight-1)<guestH,"bottom-right inverse");
        check(c.softBar.bounds.top==c.onHeight&&c.softBar.bounds.height()==bar,"softbar not stretched into game");
        c.presentationStretch=false;c.updateSize();
        check(c.onWidth==fitW&&c.onHeight==fitH&&c.onX==fitX&&c.onY==fitY,"fit restored without drift");
        check(c.width==guestW&&c.height==guestH&&c.offscreenCopy.w==guestW&&c.offscreenCopy.h==guestH,"producer and guest stable");
      }
    }
    System.out.println("Canvas production updateSize/touch: "+checks+" checks passed");
  }
}'''
with tempfile.TemporaryDirectory(prefix='game-graphics-stretch-') as temporary:
    root = Path(temporary)
    for relative, content in sources.items():
        path = root / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)
    cp = os.pathsep.join(str(p) for p in jars)
    classes = root / 'classes'
    subprocess.run([JAVAC, '-cp', cp, '-d', str(classes), *[str(root / n) for n in sources]], check=True)
    subprocess.run([JAVA, '-cp', str(classes) + os.pathsep + cp, 'org.junit.runner.JUnitCore',
        'com.nokia.ultra.GameGraphicsSettingsTest', 'com.nokia.ultra.SisPresentationMathTest',
        'com.nokia.ultra.MrpPresentationPolicyTest'], check=True)
    subprocess.run([JAVA, '-cp', str(classes), 'CanvasGeometryHarness'], check=True)
