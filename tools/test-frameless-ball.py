#!/usr/bin/env python3
"""Host-contract tests for the real frameless settings ball and editor touch paths.

The production FramelessLayout and FramelessView sources are compiled unchanged.  Android
classes below are only stateful boundary doubles for geometry, motion events and dialogs;
no editor behavior is reimplemented in this test.
"""
from pathlib import Path
import hashlib
import os
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / 'app/src/main/java/com/nokia/ultra'
LAYOUT = (SRC / 'FramelessLayout.java').read_text()
VIEW = (SRC / 'FramelessView.java').read_text()

STUBS = {
'android/content/Context.java': r'''
package android.content;
import android.content.res.Resources;
public class Context { private final Resources resources = new Resources(); public Resources getResources(){return resources;} }
''',
'android/content/DialogInterface.java': r'''
package android.content;
public interface DialogInterface { interface OnClickListener { void onClick(DialogInterface d,int which); } }
''',
'android/content/res/Resources.java': r'''
package android.content.res;
import android.util.DisplayMetrics;
public class Resources { private final DisplayMetrics metrics = new DisplayMetrics(); public Resources(){metrics.density=1f;} public DisplayMetrics getDisplayMetrics(){return metrics;} }
''',
'android/util/DisplayMetrics.java': r'''
package android.util;
public class DisplayMetrics { public float density=1f; }
''',
'android/graphics/Canvas.java': r'''
package android.graphics;
public class Canvas { public int circles,rects; public float largestRadius,ballX,ballY; public void drawCircle(float x,float y,float r,Paint p){circles++;if(r>largestRadius){largestRadius=r;ballX=x;ballY=y;}} public void drawRect(float l,float t,float r,float b,Paint p){rects++;} public void drawRect(RectF r,Paint p){rects++;} public void drawRoundRect(RectF r,float x,float y,Paint p){rects++;} public void drawLine(float a,float b,float c,float d,Paint p){} public void drawText(String s,float x,float y,Paint p){} }
''',
'android/graphics/Color.java': r'''
package android.graphics;
public final class Color { public static final int WHITE=0xffffffff; public static int argb(int a,int r,int g,int b){return (a<<24)|(r<<16)|(g<<8)|b;} }
''',
'android/graphics/Paint.java': r'''
package android.graphics;
public class Paint { public static final int ANTI_ALIAS_FLAG=1; public Paint(){} public Paint(int flags){} public enum Style{FILL,STROKE} public enum Cap{ROUND,BUTT} public void setShader(Shader s){} public void setStyle(Style s){} public void setColor(int c){} public void setTextSize(float s){} public void setTextAlign(Align a){} public void setStrokeWidth(float w){} public void setStrokeCap(Cap c){} public float ascent(){return -10;} public float descent(){return 3;} public enum Align{CENTER} }
''',
'android/graphics/RectF.java': r'''
package android.graphics;
public class RectF { public float left,top,right,bottom; public RectF(){} public RectF(RectF o){left=o.left;top=o.top;right=o.right;bottom=o.bottom;} public RectF(float l,float t,float r,float b){left=l;top=t;right=r;bottom=b;} public float width(){return right-left;} public float height(){return bottom-top;} public float centerX(){return (left+right)/2;} public float centerY(){return (top+bottom)/2;} public boolean contains(float x,float y){return x>=left&&x<=right&&y>=top&&y<=bottom;} public void offset(float x,float y){left+=x;right+=x;top+=y;bottom+=y;} }
''',
'android/graphics/Shader.java': r'''
package android.graphics;
public class Shader { public enum TileMode{CLAMP} }
''',
'android/graphics/LinearGradient.java': r'''
package android.graphics;
public class LinearGradient extends Shader { public LinearGradient(float x0,float y0,float x1,float y1,int c0,int c1,TileMode m){} }
''',
'android/os/Build.java': r'''
package android.os;
public final class Build { public static final class VERSION { public static int SDK_INT=27; } }
''',
'android/view/DisplayCutout.java': r'''
package android.view;
public class DisplayCutout { final int left,top,right,bottom; public DisplayCutout(int l,int t,int r,int b){left=l;top=t;right=r;bottom=b;} public int getSafeInsetLeft(){return left;} public int getSafeInsetTop(){return top;} public int getSafeInsetRight(){return right;} public int getSafeInsetBottom(){return bottom;} }
''',
'android/view/WindowInsets.java': r'''
package android.view;
public class WindowInsets { final int left,top,right,bottom; final DisplayCutout cutout; public WindowInsets(int l,int t,int r,int b,DisplayCutout c){left=l;top=t;right=r;bottom=b;cutout=c;} public int getSystemWindowInsetLeft(){return left;} public int getSystemWindowInsetTop(){return top;} public int getSystemWindowInsetRight(){return right;} public int getSystemWindowInsetBottom(){return bottom;} public DisplayCutout getDisplayCutout(){return cutout;} }
''',
'android/view/ViewConfiguration.java': r'''
package android.view;
import android.content.Context;
public class ViewConfiguration { public static ViewConfiguration get(Context c){return new ViewConfiguration();} public float getScaledTouchSlop(){return 8f;} }
''',
'android/view/MotionEvent.java': r'''
package android.view;
public class MotionEvent {
 public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,ACTION_POINTER_DOWN=5,ACTION_POINTER_UP=6;
 private final int action; private final int[] ids; private final float[] xs,ys;
 public MotionEvent(int action,int[] ids,float[] xs,float[] ys){this.action=action;this.ids=ids;this.xs=xs;this.ys=ys;}
 public int getActionMasked(){return action&255;} public int getActionIndex(){return action>>>8;}
 public int getPointerId(int i){return ids[i];} public int findPointerIndex(int id){for(int i=0;i<ids.length;i++)if(ids[i]==id)return i;return -1;}
 public float getX(int i){return xs[i];} public float getY(int i){return ys[i];} public float getX(){return xs[0];} public float getY(){return ys[0];}
 public static MotionEvent one(int action,int id,float x,float y){return new MotionEvent(action,new int[]{id},new float[]{x},new float[]{y});}
 public static MotionEvent two(int action,int actionIndex,int id0,int id1,float x0,float y0,float x1,float y1){return new MotionEvent(action|(actionIndex<<8),new int[]{id0,id1},new float[]{x0,x1},new float[]{y0,y1});}
}
''',
'android/view/View.java': r'''
package android.view;
import android.content.Context; import android.content.res.Resources; import android.graphics.Canvas;
public class View {
 public static final int VISIBLE=0,GONE=8,IMPORTANT_FOR_ACCESSIBILITY_YES=1; private final Context context; private int width,height;
 public View(Context c){context=c;} public Context getContext(){return context;} public Resources getResources(){return context.getResources();}
 private WindowInsets insets; public void setTestInsets(WindowInsets value){insets=value;} public WindowInsets getRootWindowInsets(){return insets;} public int getWidth(){return width;} public int getHeight(){return height;}
 public void setTestSize(int w,int h){width=w;height=h;} public void setContentDescription(CharSequence s){} public void setImportantForAccessibility(int v){}
 public void invalidate(){} public void requestLayout(){} public boolean performClick(){return true;} public void setVisibility(int v){}
 public boolean onTouchEvent(MotionEvent e){return false;} protected void onDraw(Canvas c){} protected void onSizeChanged(int w,int h,int oldw,int oldh){}
}
''',
'android/widget/LinearLayout.java': r'''
package android.widget;
import android.content.Context; import android.view.View;
public class LinearLayout extends View { public static final int VERTICAL=1; public LinearLayout(Context c){super(c);} public void setOrientation(int o){} public void setPadding(int a,int b,int c,int d){} public void addView(View v){} }
''',
'android/widget/TextView.java': r'''
package android.widget;
import android.content.Context; import android.view.View;
public class TextView extends View { public TextView(Context c){super(c);} public void setText(CharSequence s){} public void setTextSize(int u,float s){} public void setTextColor(int c){} public void setGravity(int g){} }
''',
'android/widget/SeekBar.java': r'''
package android.widget;
import android.content.Context;
public class SeekBar extends android.view.View { public SeekBar(Context c){super(c);} public void setMax(int m){} public void setProgress(int p){} public int getProgress(){return 0;} public void setOnSeekBarChangeListener(OnSeekBarChangeListener l){} public interface OnSeekBarChangeListener {void onProgressChanged(SeekBar s,int p,boolean u);void onStartTrackingTouch(SeekBar s);void onStopTrackingTouch(SeekBar s);} }
''',
'android/app/AlertDialog.java': r'''
package android.app;
import android.content.Context; import android.content.DialogInterface; import android.view.View;
public class AlertDialog { public static class Builder { public Builder(Context c){} public Builder setTitle(CharSequence s){return this;} public Builder setItems(CharSequence[] a,DialogInterface.OnClickListener l){return this;} public Builder setMultiChoiceItems(CharSequence[] a,boolean[] c,MultiChoiceListener l){return this;} public Builder setNegativeButton(CharSequence s,DialogInterface.OnClickListener l){return this;} public Builder setPositiveButton(CharSequence s,DialogInterface.OnClickListener l){return this;} public Builder setView(View v){return this;} public AlertDialog show(){return new AlertDialog();} } public interface MultiChoiceListener {void onClick(DialogInterface d,int which,boolean checked);} }
''',
}

HARNESS = r'''
package com.nokia.ultra;
import android.content.Context; import android.graphics.Canvas; import android.view.MotionEvent; import java.util.*;
public final class Test {
 static int checks; static void ok(boolean v,String why){checks++; if(!v)throw new AssertionError(why);}
 static float[] ball(FramelessView v){try{java.lang.reflect.Method method=FramelessView.class.getDeclaredMethod("ballRect");method.setAccessible(true);android.graphics.RectF r=(android.graphics.RectF)method.invoke(v);return new float[]{r.left,r.top,r.right,r.bottom};}catch(Exception e){throw new AssertionError(e);}}
 static float cx(float[] r){return (r[0]+r[2])/2;} static float cy(float[] r){return (r[1]+r[3])/2;}
 static final class Host implements FramelessView.Host {
  boolean enabled=true,contentFullscreen,pureVideoFullscreen; int begins,saves,geometry,dispatches; Set<String> pressed=new HashSet<>();
  public boolean enabled(){return enabled;} public boolean contentFullscreen(){return contentFullscreen;} public boolean pureVideoFullscreen(){return pureVideoFullscreen;}
  public boolean keyPressed(String key){return pressed.contains(key);} public boolean dispatchKeys(MotionEvent e){dispatches++;return true;}
  public void beginEditing(){begins++;} public void geometryChanged(){geometry++;} public void saveLayout(){saves++;}
 }
 static FramelessView view(FramelessLayout l,Host h,int w,int ht){FramelessView v=new FramelessView(new Context(),l,h);v.setTestSize(w,ht);v.onSizeChanged(w,ht,0,0);return v;}
 static void clickBall(FramelessView v,FramelessLayout l,int w,int h,int id){float[] r=ball(v);float x=cx(r),y=cy(r);v.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_DOWN,id,x,y));v.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_UP,id,x,y));}
 public static void main(String[] args){
  FramelessLayout l=new FramelessLayout(); Host h=new Host(); FramelessView v=view(l,h,1000,800);
   Canvas compact=new Canvas();v.onDraw(compact);float[] hit=ball(v);float hitSize=hit[2]-hit[0],visualSize=compact.largestRadius*2;
   ok(visualSize>=24&&visualSize<=32,"settings ball is visibly compact");ok(hitSize>=36&&hitSize>visualSize,"compact visual keeps a forgiving touch target");ok(Math.abs(compact.ballX-cx(hit))<.01&&compact.ballY>=hit[1]&&compact.ballY<=hit[3],"visible ball and hit target share coordinates");
   float edgeX=hit[0]+2,edgeY=cy(hit);v.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_DOWN,20,edgeX,edgeY));v.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_UP,20,edgeX,edgeY));ok(v.isEditing(),"transparent target margin remains touch reachable");v.setEditing(false);h.begins=0;
  clickBall(v,l,1000,800,1); ok(v.isEditing()&&h.begins==1,"short ball tap enters edit exactly once"); ok(h.dispatches==0,"ball tap never dispatches a handset key");
  v.setEditing(false); int saves=h.saves; float[] before=ball(v); v.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_DOWN,2,cx(before),cy(before))); v.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_MOVE,2,cx(before)-120,cy(before)+80)); v.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_UP,2,cx(before)-120,cy(before)+80)); ok(!v.isEditing()&&h.begins==2,"dragging ball does not accidentally enter edit"); ok(h.saves>saves,"ball drag persists on release"); float[] after=ball(v); ok(after[0]<before[0]&&after[1]>before[1],"ball drag changes normalized position"); ok(Math.abs(after[0]-before[0]+120)<.01&&Math.abs(after[1]-before[1]-80)<.01,"drag follows pointer delta without coordinate jump");
  v.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_DOWN,3,cx(after),cy(after))); v.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_MOVE,3,cx(after)-40,cy(after))); v.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_CANCEL,3,cx(after)-40,cy(after))); ok(!v.isEditing()&&h.saves>saves+1,"cancelled ball drag saves without clicking"); after=ball(v);
  v.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_DOWN,4,cx(after),cy(after))); v.onTouchEvent(MotionEvent.two(MotionEvent.ACTION_POINTER_DOWN,1,4,5,cx(after),cy(after),100,100)); v.onTouchEvent(MotionEvent.two(MotionEvent.ACTION_POINTER_UP,1,4,5,cx(after),cy(after),100,100)); v.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_UP,4,cx(after),cy(after))); ok(!v.isEditing()&&h.begins==2,"multi-touch ball gesture never becomes a click");
  v.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_DOWN,6,cx(after),cy(after))); v.setTestSize(800,1000); v.onSizeChanged(800,1000,1000,800); v.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_UP,6,cx(after),cy(after))); ok(!v.isEditing()&&h.begins==2,"rotation/size reset prevents stale ball gesture click");
  float[] rotated=ball(v); clickBall(v,l,800,1000,7); ok(v.isEditing()&&h.begins==3,"ball remains reachable after size change"); ok(rotated[0]>=0&&rotated[1]>=0&&rotated[2]<=800&&rotated[3]<=1000,"ball stays inside rotated bounds");
  FramelessLayout persisted=FramelessLayout.decode(l.encode()); ok(l.encode().equals(persisted.encode()),"ball position and all layout state round-trip through encoding"); float[] reloaded=ball(view(persisted,new Host(),800,1000));ok(Arrays.equals(rotated,reloaded),"reloaded view retains the actual reachable ball position");
  l.moveSettingsBall(Float.NaN,Float.POSITIVE_INFINITY,800,1000,48,4,4,4,4); float[] safe=ball(v); ok(safe[0]>=0&&safe[1]>=0&&safe[2]<=800&&safe[3]<=1000,"non-finite ball drag cannot escape safe bounds");
  Host video=new Host(); video.pureVideoFullscreen=true; FramelessView pv=view(new FramelessLayout(),video,1000,800); Canvas canvas=new Canvas(); pv.onDraw(canvas); ok(canvas.circles==0,"pure video fullscreen hides settings ball"); float[] vr=ball(pv); ok(!pv.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_DOWN,8,cx(vr),cy(vr))),"pure video fullscreen does not capture ball touch"); ok(!pv.isEditing()&&video.begins==0,"pure video fullscreen cannot enter editor");
  Host regular=new Host(); regular.contentFullscreen=true; FramelessLayout rl=new FramelessLayout(); FramelessView rv=view(rl,regular,1000,800); Canvas normal=new Canvas(); rv.onDraw(normal); ok(normal.circles>0,"ordinary content fullscreen still draws settings ball"); clickBall(rv,rl,1000,800,9); ok(rv.isEditing()&&regular.begins==1,"ordinary fullscreen keeps settings ball reachable");
  Host disabled=new Host(); disabled.enabled=false; FramelessView dv=view(new FramelessLayout(),disabled,1000,800); ok(!dv.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_DOWN,10,950,20)),"disabled shell rejects ball touch");
  android.os.Build.VERSION.SDK_INT=28;Context highDensity=new Context();highDensity.getResources().getDisplayMetrics().density=2;FramelessLayout insetLayout=new FramelessLayout();FramelessView insetView=new FramelessView(highDensity,insetLayout,new Host());insetView.setTestSize(600,1000);insetView.setTestInsets(new android.view.WindowInsets(6,20,12,30,new android.view.DisplayCutout(35,24,40,36)));float[] insetBounds=ball(insetView);Canvas denseCanvas=new Canvas();insetView.onDraw(denseCanvas);
   ok(insetBounds[2]<=552&&insetBounds[1]>=32,"touch target respects system bars and cutout at density two");ok(denseCanvas.largestRadius*2/(insetBounds[2]-insetBounds[0])<.8f,"visual remains smaller than touch target at density two");
   float insetX=cx(insetBounds),insetY=cy(insetBounds);insetView.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_DOWN,21,insetX,insetY));insetView.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_MOVE,21,insetX-2000,insetY+2000));insetView.onTouchEvent(MotionEvent.one(MotionEvent.ACTION_UP,21,insetX-2000,insetY+2000));float[] clamped=ball(insetView);ok(clamped[0]>=43&&clamped[3]<=956,"drag clamps complete touch target inside opposite safe edges");
   System.out.println("frameless ball: "+checks+" assertions");
 }
}
'''

# Compile production classes including their package declarations unchanged.
prod = {'com/nokia/ultra/FramelessLayout.java': LAYOUT,
        'com/nokia/ultra/FramelessView.java': VIEW}

def main():
    jdk=Path(os.environ.get('NOKIA_TEST_JAVA_HOME') or os.environ.get('JAVA_HOME','/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
    with tempfile.TemporaryDirectory(prefix='nokia-frameless-ball-') as tmp:
        base=Path(tmp); paths=[]
        for name,text in STUBS.items():
            p=base/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(text);paths.append(str(p))
        for name,text in prod.items():
            p=base/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(text);paths.append(str(p))
        p=base/'com/nokia/ultra/Test.java';p.parent.mkdir(parents=True,exist_ok=True);p.write_text(HARNESS);paths.append(str(p))
        classes=base/'classes'; classes.mkdir()
        subprocess.run([str(jdk/'bin/javac'),'-d',str(classes),*paths],check=True)
        subprocess.run([str(jdk/'bin/java'),'-cp',str(classes),'com.nokia.ultra.Test'],check=True,timeout=10)
    digest=hashlib.sha256((LAYOUT+'\n'+VIEW).encode()).hexdigest()
    print('production FramelessLayout/View SHA256',digest)
if __name__=='__main__': main()
