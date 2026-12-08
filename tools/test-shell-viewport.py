#!/usr/bin/env python3
"""Exercise real Shell layout/draw/touch + LCD transforms on desktop Java, no Gradle.

Only Android View/Canvas and unrelated route sinks are doubles. Optional PNGs draw the
original QD/N82 photos through production onDraw at the tested viewport dimensions;
N82 previews add a calibration grid using the actual production LCD transform.
"""
from pathlib import Path
import argparse
import hashlib
import os
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / 'app/src/main/java/com/nokia/ultra'
SOURCE = (JAVA / 'MainActivity.java').read_text()


def block(text, signature):
    clean = re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'',
                   lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), text)
    starts = [m.start() for m in re.finditer(re.escape(signature), clean)]
    if len(starts) != 1:
        raise AssertionError(f'Expected unique declaration: {signature}; found {starts}')
    start = starts[0]
    depth = 0
    for end in range(clean.index('{', start), len(clean)):
        depth += (clean[end] == '{') - (clean[end] == '}')
        if depth == 0:
            return text[start:end + 1]
    raise AssertionError(f'Unclosed declaration: {signature}')


SHELL = block(SOURCE, 'private final class Shell extends ViewGroup')
ROOT_METHODS = ['private interface TouchContactAction', 'private void applyLcdGeometry()', 'private int lcdContentWidth()',
                'private int lcdContentHeight()']
SHELL_METHODS = ['String touchKeyAt(float x, float y)', 'protected void onLayout(boolean changed, int l, int t, int r, int b)',
                 'protected void onDraw(Canvas canvas)',
                 'public boolean onTouchEvent(android.view.MotionEvent e)',
                 'private boolean isDirectionKey(String key)',
                 'private void moveTouchContacts(MotionEvent event, Map<Integer, String> keys,',
                 'private void beginDirectionHold(String key, float x, float y, int pointer)']

HOST = r'''
package com.nokia.ultra;
import java.util.*;import java.io.*;import java.awt.*;import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;import android.view.MotionEvent;
final class Bitmap {final BufferedImage pixels;Bitmap(File f)throws Exception{
 BufferedImage decoded=ImageIO.read(f);
 // Stock ImageIO has no WebP codec; old Ultra only needs its draw destination verified.
 pixels=decoded==null?new BufferedImage(1,1,BufferedImage.TYPE_INT_RGB):decoded;}}
final class Paint {void setColor(int c){}}
final class Color {static final int BLACK=0xff000000,WHITE=-1;}
final class Rect {final int left,top,right,bottom;Rect(int l,int t,int r,int b){left=l;top=t;right=r;bottom=b;}}
final class Canvas {
 final BufferedImage pixels;final Graphics2D g;final java.util.List<java.awt.geom.AffineTransform> stack=new ArrayList<>();
 float x,y,sx=1,sy=1;int draws;
 Canvas(int w,int h){pixels=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);g=pixels.createGraphics();
 g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);}
 void drawColor(int c){g.setColor(new java.awt.Color(c,true));g.fillRect(0,0,pixels.getWidth(),pixels.getHeight());}
 void save(){stack.add(g.getTransform());}void restore(){g.setTransform(stack.remove(stack.size()-1));}
 void translate(float x,float y){this.x=x;this.y=y;g.translate(x,y);}
 void scale(float x,float y){sx=x;sy=y;g.scale(x,y);}
 void drawBitmap(Bitmap b,Object source,Rect r,Paint p){draws++;g.drawImage(b.pixels,r.left,r.top,r.right,r.bottom,0,0,b.pixels.getWidth(),b.pixels.getHeight(),null);}
}
public final class MainActivity {
 static int checks,cases;
 static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
 static void near(float a,float b,String why){check(Math.abs(a-b)<.002f,why+": "+a+" != "+b);}
 static final class SystemClock {static long uptimeMillis(){return 100;}}
 static class View {static final int VISIBLE=0,GONE=8;}
 static class MeasureSpec {static final int EXACTLY=1;static int makeMeasureSpec(int size,int mode){return size;}}
 static class ViewGroup {
 int width,height;int getWidth(){return width;}int getHeight(){return height;}
 protected void onDraw(Canvas c){}boolean onTouchEvent(MotionEvent e){return false;}
 void postInvalidateOnAnimation(){}boolean performClick(){return true;}
 }
 static final class Lcd {
 float pivotX,pivotY,rotation,sx,sy,x,y;int width=352,height=416,layouts;
 int getMeasuredWidth(){return width;}int getMeasuredHeight(){return height;}
 void layout(int l,int t,int r,int b){layouts++;check(r==width&&b==height,"LCD logical size");}
 void setPivotX(float n){pivotX=n;}void setPivotY(float n){pivotY=n;}void setRotation(float n){rotation=n;}
 void setScaleX(float n){sx=n;}void setScaleY(float n){sy=n;}void setTranslationX(float n){x=n;}
 void setTranslationY(float n){y=n;}void invalidateOutline(){}
 }
 static final class Guide {
 float scale,x,y;int width,height;
 void updateGeometry(HandsetModel m,float s,float ox,float oy){scale=s;x=ox;y=oy;}
 void layout(int l,int t,int r,int b){width=r;height=b;}
 }
 final Lcd lcd=new Lcd();final Guide handsetGuide=new Guide();final Shell shell=new Shell();
 final Map<String,Bitmap> assets=new HashMap<>();HandsetModel handset;int lcdRotation;
 boolean mediaWindowFullscreen;boolean powered=true,booting;final java.util.List<String> commands=new ArrayList<>();
 void key(String k){commands.add(k);}
 void fitOverlayToLcd(){}
 /*ROOT_METHODS*/
 final class Shell extends ViewGroup {
 final FramelessLayout framelessLayout=new FramelessLayout();final FramelessView framelessView=new FramelessView();
  final Paint paint=new Paint();float scale,ox,oy,downX,downY,releaseStrength;long pressAt,releaseAt;
 String pressed="",released="",captured="";boolean holding,fired;
  int holdPointer=-1;boolean directionHoldGesture;
  final Set<Integer> runtimeDirectionPointers=new LinkedHashSet<>(),browserDirectionPointers=new LinkedHashSet<>(),brickDirectionPointers=new LinkedHashSet<>(),mrpDirectionPointers=new LinkedHashSet<>();
 boolean runtimeTouchGesture,mrpTouchGesture,brickTouchGesture,browserTouchGesture;
 final Map<String,Long> browserTouchPressTimes=new HashMap<>();
 final Map<Integer,Long> brickTouchPressTimes=new HashMap<>(),mrpTouchPressTimes=new HashMap<>(),runtimeTouchPressTimes=new HashMap<>();
 final Map<Integer,String> browserTouchKeys=new HashMap<>(),brickTouchKeys=new HashMap<>(),mrpTouchKeys=new HashMap<>(),runtimeTouchKeys=new HashMap<>();
 final Map<Integer,float[]> browserTouchPositions=new HashMap<>(),brickTouchPositions=new HashMap<>(),mrpTouchPositions=new HashMap<>(),runtimeTouchPositions=new HashMap<>();
 void drawRocker(Canvas c,Bitmap b,String k,float a){}void drawPressedKey(Canvas c,Bitmap b,String k,float a){}
 void drawTouchFeedback(Canvas c,Bitmap b,String k,float[] p,float a){}void drawTouchReleases(Canvas c,Bitmap b,long n){}
 boolean canBeginRuntimeTouch(String k){return false;}boolean canBeginMrpTouch(String k){return false;}
 boolean canBeginBrickTouch(String k){return false;}boolean canBeginBrowserTouch(String k){return false;}
 boolean handleRuntimeTouch(MotionEvent e){throw new AssertionError();}boolean handleMrpTouch(MotionEvent e){throw new AssertionError();}
 boolean handleBrickTouch(MotionEvent e){throw new AssertionError();}boolean handleBrowserTouch(MotionEvent e){throw new AssertionError();}
 void beginRuntimeTouch(MotionEvent e,int i){throw new AssertionError();}void beginMrpTouch(MotionEvent e,int i){throw new AssertionError();}
 void beginBrickTouch(MotionEvent e,int i){throw new AssertionError();}void beginBrowserTouch(MotionEvent e,int i){throw new AssertionError();}
 void beginHold(String k,float x,float y){cancelHold();captured=k;downX=x;downY=y;pressed=k;holding=true;fired=false;}
 void cancelHold(){cancelHold(true);}
  void cancelHold(boolean releaseExternal){holding=false;pressed="";holdPointer=-1;directionHoldGesture=false;}
  void endHold(boolean valid){check(valid||!holding,"touch release maps same physical key or neutral");cancelHold();}
 /*SHELL_METHODS*/
 }
 void layout(HandsetModel model,int w,int h,int rotation){handset=model;lcdRotation=rotation;
 lcd.width=lcdContentWidth();lcd.height=lcdContentHeight();shell.width=w;shell.height=h;shell.onLayout(true,0,0,w,h);}
 void touch(String key,float x,float y){
 float screenX=shell.ox+x*shell.scale,screenY=shell.oy+y*shell.scale;
 check(screenX>=0&&screenX<shell.width&&screenY>=0&&screenY<shell.height,"key visible: "+key);
 commands.clear();shell.captured="";check(shell.onTouchEvent(new MotionEvent(MotionEvent.ACTION_DOWN,screenX,screenY)),"key handled: "+key);
 check(shell.captured.equals(key),"actual inverse touch hit: "+key+" got "+shell.captured);
 near(shell.downX,x,"inverse x");near(shell.downY,y,"inverse y");
  check(commands.equals(shell.isDirectionKey(key)?Collections.singletonList(key):Collections.emptyList()),"direction command fires immediately only for direction origin");
 shell.onTouchEvent(new MotionEvent(MotionEvent.ACTION_UP,screenX,screenY));
  check(!shell.holding&&shell.holdPointer==-1&&!shell.directionHoldGesture,"fallback capture clears after up");
 }
 static final String[] physicalKeys={"UP","DOWN","LEFT","RIGHT","OK","OK","SOFT_LEFT","SOFT_LEFT","SOFT_RIGHT","MENU","CALL","POWER","CLEAR","EDIT","1","2","3","4","5","6","7","8","9","*","0","#"};
 float[] physicalBounds(int i){return handset.keyBounds(physicalKeys[i],i==5?451:i==7?310:321,i==5?523:i==7?535:365);}
 float[] interactiveBounds(){
 float left=handset.lcdLeft,top=handset.lcdTop,right=left+handset.lcdWidth,bottom=top+handset.lcdHeight;
 for(int i=0;i<physicalKeys.length;i++){float[] b=physicalBounds(i);
 float[] feedback=handset.feedbackBounds(physicalKeys[i],(b[0]+b[2])/2,(b[1]+b[3])/2);
 left=Math.min(left,Math.min(b[0],feedback[0]));top=Math.min(top,Math.min(b[1],feedback[1]));
 right=Math.max(right,Math.max(b[2],feedback[2]));bottom=Math.max(bottom,Math.max(b[3],feedback[3]));}
 return new float[]{left,top,right,bottom};}
 void visibleBounds(float[] b,String why){
 check(shell.ox+b[0]*shell.scale>=-.002f,why+" left visible");
 check(shell.oy+b[1]*shell.scale>=-.002f,why+" top visible");
 check(shell.ox+b[2]*shell.scale<=shell.width+.002f,why+" right visible");
 check(shell.oy+b[3]*shell.scale<=shell.height+.002f,why+" bottom visible");}
 void verifyN82PhotoMapping(Canvas c){
 // Independent photo landmarks: do not derive these from HandsetModel.keyBounds.
 String[] keys={"UP","RIGHT","DOWN","LEFT","OK","SOFT_LEFT","SOFT_RIGHT","MENU","MEDIA","CLEAR","CALL","POWER","1","2","3","4","5","6","7","8","9","*","0","#"};
 int[][] points={{351,1074},{442,1156},{351,1244},{260,1156},{351,1156},{162,1097},{540,1099},{162,1208},{541,1159},{540,1215},{55,1154},{647,1160},
 {162,1321},{351,1321},{542,1321},{162,1390},{351,1390},{542,1390},{162,1460},{351,1460},{542,1460},{162,1527},{351,1527},{542,1527}};
 for(int i=0;i<keys.length;i++)touch(keys[i],points[i][0],points[i][1]);
 for(int[] p:new int[][]{{73,174},{632,174},{73,920},{632,920},{351,547},{255,1321},{450,1321},{162,1350},{351,1500},{80,1020},{625,1020}}){
 float x=shell.ox+p[0]*shell.scale,y=shell.oy+p[1]*shell.scale;
 check(!shell.onTouchEvent(new MotionEvent(MotionEvent.ACTION_DOWN,x,y)),"N82 photo LCD/gap stays inert "+Arrays.toString(p));}
 java.awt.geom.AffineTransform transform=lcdTransform();
 double minX=Double.POSITIVE_INFINITY,minY=minX,maxX=Double.NEGATIVE_INFINITY,maxY=maxX;
 for(float[] corner:new float[][]{{0,0},{lcd.width,0},{0,lcd.height},{lcd.width,lcd.height}}){
 java.awt.geom.Point2D point=transform.transform(new java.awt.geom.Point2D.Float(corner[0],corner[1]),null);
 minX=Math.min(minX,point.getX());minY=Math.min(minY,point.getY());maxX=Math.max(maxX,point.getX());maxY=Math.max(maxY,point.getY());}
 near((float)minX,shell.ox+72*shell.scale,"N82 photo LCD left");near((float)minY,shell.oy+173*shell.scale,"N82 photo LCD top");
 near((float)maxX,shell.ox+633*shell.scale,"N82 photo LCD right");near((float)maxY,shell.oy+921*shell.scale,"N82 photo LCD bottom");
 near((float)((maxX-minX)/(maxY-minY)),.75f,"N82 physical LCD 3:4");
 int w=c.pixels.getWidth(),h=c.pixels.getHeight();int[] before=c.pixels.getRGB(0,0,w,h,null,0,w);
 drawN82Lcd(c,false);int[] after=c.pixels.getRGB(0,0,w,h,null,0,w);
 int paintedLeft=w,paintedTop=h,paintedRight=-1,paintedBottom=-1;
 for(int y=0;y<h;y++)for(int x=0;x<w;x++)if(before[y*w+x]!=after[y*w+x]){
 if(x<minX-1||x>maxX+1||y<minY-1||y>maxY+1)throw new AssertionError("N82 LCD paint escaped inner opening");
 paintedLeft=Math.min(paintedLeft,x);paintedTop=Math.min(paintedTop,y);paintedRight=Math.max(paintedRight,x);paintedBottom=Math.max(paintedBottom,y);}
 check(Math.abs(paintedLeft-minX)<=1.5&&Math.abs(paintedTop-minY)<=1.5&&Math.abs(paintedRight+1-maxX)<=1.5&&Math.abs(paintedBottom+1-maxY)<=1.5,"N82 rendered LCD covers all four calibrated edges");
 }
 java.awt.geom.AffineTransform lcdTransform(){java.awt.geom.AffineTransform t=new java.awt.geom.AffineTransform();t.translate(lcd.x,lcd.y);t.rotate(Math.toRadians(lcd.rotation));t.scale(lcd.sx,lcd.sy);return t;}
 void drawN82Lcd(Canvas c,boolean preview){
 BufferedImage screen=new BufferedImage(lcd.width,lcd.height,BufferedImage.TYPE_INT_RGB);Graphics2D g=screen.createGraphics();
 g.setColor(new java.awt.Color(0x3fbfff));g.fillRect(0,0,lcd.width,lcd.height);
 if(preview){
 g.setColor(new java.awt.Color(0x133550));g.fillRect(8,8,lcd.width-16,lcd.height-16);
 g.setColor(new java.awt.Color(0x2b6580));for(int col=1;col<3;col++)g.drawLine(col*lcd.width/3,65,col*lcd.width/3,lcd.height-45);
 for(int row=1;row<4;row++)g.drawLine(8,65+row*(lcd.height-110)/4,lcd.width-8,65+row*(lcd.height-110)/4);
 g.setColor(java.awt.Color.WHITE);g.setFont(new Font("SansSerif",Font.BOLD,24));g.drawString("Nokia N82",24,43);
 g.setFont(new Font("SansSerif",Font.PLAIN,17));g.drawString("Original 705 x 1579 body",24,99);g.drawString("LCD 561 x 748  /  3:4",24,132);
 g.setFont(new Font("SansSerif",Font.PLAIN,14));g.drawString("Full photo - calibrated inner LCD",24,lcd.height-24);
 }
 g.dispose();java.awt.geom.AffineTransform saved=c.g.getTransform();c.g.transform(lcdTransform());c.g.drawImage(screen,0,0,null);c.g.setTransform(saved);
 }
 void verify(HandsetModel model,int w,int h,int rotation,boolean coverWanted,boolean fullLcd)throws Exception{
 layout(model,w,h,rotation);cases++;
 float ws=w/(float)model.width,hs=h/(float)model.height;
 float expectedScale=Math.min(ws,hs);
 if(coverWanted){float[] b=interactiveBounds();
 float centeredWidth=2*Math.max(model.width/2f-b[0],b[2]-model.width/2f);
 float centeredHeight=2*Math.max(model.height/2f-b[1],b[3]-model.height/2f);
 expectedScale=Math.min(Math.max(ws,hs),Math.min(w/centeredWidth,h/centeredHeight));}
 boolean cover=coverWanted&&expectedScale>=Math.max(ws,hs)-.00001f;
 near(shell.scale,expectedScale,"scale policy "+model.id);
 near(shell.ox,(w-model.width*shell.scale)/2,"center x");near(shell.oy,(h-model.height*shell.scale)/2,"center y");
 if(cover){check(shell.ox<=.002f&&shell.oy<=.002f,"no exterior bars");
 check(shell.ox+model.width*shell.scale>=w-.002f&&shell.oy+model.height*shell.scale>=h-.002f,"whole viewport covered");}
 else if(!coverWanted){check(shell.ox>=-.002f&&shell.oy>=-.002f,"fit retains body");}
 near(handsetGuide.scale,shell.scale,"guide scale");near(handsetGuide.x,shell.ox,"guide left");near(handsetGuide.y,shell.oy,"guide top");
 check(handsetGuide.width==w&&handsetGuide.height==h,"guide viewport");
 float left=shell.ox+model.lcdLeft*shell.scale,top=shell.oy+model.lcdTop*shell.scale;
 float width=model.lcdWidth*shell.scale,height=model.lcdHeight*shell.scale;
 if(model.isQd()){
 float fit=Math.min(width/lcdContentWidth(),height/lcdContentHeight());
 float fw=lcdContentWidth()*fit,fh=lcdContentHeight()*fit;left+=(width-fw)/2;top+=(height-fh)/2;width=fw;height=fh;
 if(rotation%180==0)near(lcd.sx,lcd.sy,"QD portrait square pixels preserved");
 }
 float[] expected=LcdDisplayPolicy.transform(rotation,left,top,width,height);
 near(lcd.sx,expected[0],"LCD scale x");near(lcd.sy,expected[1],"LCD scale y");
 near(lcd.x,expected[2],"LCD translate x");near(lcd.y,expected[3],"LCD translate y");
 near(lcd.rotation,rotation,"LCD content rotation");near(lcd.pivotX,0,"LCD pivot x");near(lcd.pivotY,0,"LCD pivot y");
 if(fullLcd){check(left>=0&&top>=0&&left+width<=w&&top+height<=h,"complete LCD remains visible");}
 // Resume must reapply the absolute transform without compounding the cover scale.
 applyLcdGeometry();near(lcd.sx,expected[0],"stable repeated LCD x");near(lcd.y,expected[3],"stable repeated LCD y");
 Canvas c=new Canvas(w,h);shell.onDraw(c);near(c.x,shell.ox,"draw translate x");near(c.y,shell.oy,"draw translate y");
 near(c.sx,shell.scale,"draw uniform x");near(c.sy,shell.scale,"draw uniform y");check(c.draws==1,"original photo drawn once");check(c.stack.isEmpty(),"draw state restored");
 if(cover){check(c.pixels.getRGB(0,h/2)!=0xff000000,"left edge has photo");check(c.pixels.getRGB(w-1,h/2)!=0xff000000,"right edge has photo");}
 if(model.isQd()&&fullLcd){
 visibleBounds(new float[]{model.lcdLeft,model.lcdTop,model.lcdLeft+model.lcdWidth,model.lcdTop+model.lcdHeight},"source LCD");
 for(int i=0;i<physicalKeys.length;i++){
 String key=physicalKeys[i];float[] b=physicalBounds(i);float x=(b[0]+b[2])/2,y=(b[1]+b[3])/2;
 visibleBounds(b,key+" physical bounds");visibleBounds(model.feedbackBounds(key,x,y),key+" feedback bounds");
 touch(key,x,y);
 float[] outline=model.feedbackOutline(key,x,y);
 for(int vertex=0;vertex<outline.length;vertex+=2)touch(key,.98f*outline[vertex]+.02f*x,.98f*outline[vertex+1]+.02f*y);
 }
 float lx=shell.ox+800*shell.scale,ly=shell.oy+400*shell.scale;
 check(!shell.onTouchEvent(new MotionEvent(MotionEvent.ACTION_DOWN,lx,ly)),"LCD remains inert for host keys");
 }
 if(model==HandsetModel.N82)verifyN82PhotoMapping(c);
 c.g.dispose();
 }
 public static void main(String[] args)throws Exception{
 MainActivity a=new MainActivity();File assets=new File(args[0]);
 for(HandsetModel m:HandsetModel.all())a.assets.put(m.assetName,new Bitmap(new File(assets,m.assetName)));
 int[][] qd={{1920,1080},{2400,1080},{2520,1080},{1648,730},{1648,954},{1600,1200},{1280,1024},{1024,768},{3840,1080},{1080,2400},{1080,1080}};
 for(int[] viewport:qd)for(int rotation:new int[]{0,90,180,270})
 a.verify(HandsetModel.NGAGE_QD,viewport[0],viewport[1],rotation,viewport[0]>viewport[1],true);
 for(HandsetModel m:HandsetModel.all())if(!m.isQd()&&!m.isFrameless())for(int[] viewport:new int[][]{{1080,2400},{1920,1080},{1080,1080}})
 for(int rotation:new int[]{0,90,180,270})a.verify(m,viewport[0],viewport[1],rotation,false,true);
 for(int rotation:new int[]{0,90,180,270})a.verify(HandsetModel.N82,705,1579,rotation,false,true);
 if(args.length>1){File output=new File(args[1]);output.mkdirs();for(int[] viewport:new int[][]{{1920,1080},{2400,1080},{1648,730},{1280,1024},{1024,768},{3840,1080}}){
 a.layout(HandsetModel.NGAGE_QD,viewport[0],viewport[1],0);Canvas c=new Canvas(viewport[0],viewport[1]);a.shell.onDraw(c);
 ImageIO.write(c.pixels,"png",new File(output,"qd-"+viewport[0]+"x"+viewport[1]+".png"));c.g.dispose();}
 for(int[] viewport:new int[][]{{705,1579},{1080,2400},{1920,1080}}){
 a.layout(HandsetModel.N82,viewport[0],viewport[1],0);Canvas c=new Canvas(viewport[0],viewport[1]);a.shell.onDraw(c);
 a.drawN82Lcd(c,true);ImageIO.write(c.pixels,"png",new File(output,"n82-"+viewport[0]+"x"+viewport[1]+".png"));c.g.dispose();}}
 System.out.println("Shell viewport: "+cases+" real layout/draw/LCD cases, "+checks+" assertions passed");
 }
}
'''
MOTION = r'''
package android.view;
public final class MotionEvent {
 public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,ACTION_POINTER_DOWN=5,ACTION_POINTER_UP=6;
 final int action,index;final int[] ids;final float[] xs,ys;
 public MotionEvent(int a,float x,float y){this(a,0,new int[]{31},new float[]{x},new float[]{y});}
 public MotionEvent(int a,int i,int[] ids,float[] xs,float[] ys){action=a;index=i;this.ids=ids;this.xs=xs;this.ys=ys;}
 public int getActionMasked(){return action;}public int getActionIndex(){return index;}
 public int getPointerId(int i){return ids[i];}public int findPointerIndex(int id){for(int i=0;i<ids.length;i++)if(ids[i]==id)return i;return -1;}
 public float getX(){return xs[0];}public float getY(){return ys[0];}public float getX(int i){return xs[i];}public float getY(int i){return ys[i];}
}
'''


def executable(name):
    for key in ('NOKIA_TEST_JAVA_HOME', 'JAVA_HOME'):
        home = os.environ.get(key)
        if home and (Path(home) / 'bin' / name).is_file():
            return str(Path(home) / 'bin' / name)
    fallback = Path('/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64/bin') / name
    found = shutil.which(name)
    if found:
        return found
    if fallback.is_file():
        return str(fallback)
    raise SystemExit(f'{name} unavailable; set NOKIA_TEST_JAVA_HOME or JAVA_HOME')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, help='PNG evidence directory')
    args = parser.parse_args()
    host = HOST.replace('/*ROOT_METHODS*/', '\n'.join(block(SOURCE, s) for s in ROOT_METHODS))
    host = host.replace('/*SHELL_METHODS*/', '\n'.join(block(SHELL, s) for s in SHELL_METHODS))
    from frameless_host_test_support import support as frameless_support
    host = frameless_support(host, viewport=True)
    with tempfile.TemporaryDirectory(prefix='nokia-shell-viewport-') as temporary:
        directory = Path(temporary)
        inputs = []
        for relative, content in {'com/nokia/ultra/MainActivity.java': host, 'android/view/MotionEvent.java': MOTION}.items():
            path = directory / relative
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content)
            inputs.append(str(path))
        inputs += [str(JAVA / f'{name}.java') for name in ['HandsetModel', 'KeyMap', 'HandsetPressMotion', 'LcdDisplayPolicy']]
        print('Production MainActivity SHA256:', hashlib.sha256(SOURCE.encode()).hexdigest(), flush=True)
        subprocess.run([executable('javac'), '-encoding', 'UTF-8', '-d', str(directory / 'classes'), *inputs], check=True)
        command = [executable('java'), '-Djava.awt.headless=true', '-ea', '-cp', str(directory / 'classes'), 'com.nokia.ultra.MainActivity', str(ROOT / 'app/src/main/assets/images')]
        if args.output:
            command.append(str(args.output.resolve()))
        subprocess.run(command, check=True)


if __name__ == '__main__':
    main()
