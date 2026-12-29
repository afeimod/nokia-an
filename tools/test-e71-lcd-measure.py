#!/usr/bin/env python3
"""Compile the actual LCD viewport against a small measurement model (not a device test)."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
STUBS = {
    'android/content/Context.java': 'package android.content; public class Context {}',
    'android/graphics/Canvas.java': 'package android.graphics; public class Canvas {}',
    'android/view/MotionEvent.java': '''package android.view;
public class MotionEvent {
  public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,
      ACTION_POINTER_DOWN=5,ACTION_POINTER_UP=6;
  public int getActionMasked(){return 0;} public int getPointerCount(){return 1;}
  public float getX(){return 0;} public float getY(){return 0;}
}''',
    'android/view/View.java': '''package android.view;
public class View {
  public static class MeasureSpec {
    public static final int EXACTLY=0x40000000;
    public static int getSize(int s){return s & 0x3fffffff;}
    public static int getMode(int s){return s & 0xc0000000;}
    public static int makeMeasureSpec(int s,int m){return s|m;}
  }
  private int mw,mh,w,h;
  public int measureCalls;
  public void measure(int ws,int hs){measureCalls++;onMeasure(ws,hs);}
  protected void onMeasure(int ws,int hs){setMeasuredDimension(MeasureSpec.getSize(ws),MeasureSpec.getSize(hs));}
  protected void setMeasuredDimension(int x,int y){mw=x;mh=y;}
  public int getMeasuredWidth(){return mw;} public int getMeasuredHeight(){return mh;}
  public int getWidth(){return w;} public int getHeight(){return h;}
  public void layout(int l,int t,int r,int b){w=r-l;h=b-t;onLayout();}
  protected void onLayout(){}
  public static int resolveSize(int x,int spec){return x;}
  public void forceLayout(){} public void requestLayout(){} public void invalidate(){}
  public void setClipChildren(boolean v){} public void setClipToPadding(boolean v){}
  public boolean post(Runnable r){return true;}
  public boolean onTouchEvent(MotionEvent e){return false;}
  public boolean dispatchTouchEvent(MotionEvent e){return false;}
  protected void onDetachedFromWindow(){}
}''',
    'android/view/ViewGroup.java': '''package android.view;
public class ViewGroup extends View {
  private final java.util.ArrayList<View> children=new java.util.ArrayList<>();
  public int getChildCount(){return children.size();}
  public View getChildAt(int i){return children.get(i);}
  public void addView(View v){children.add(v);} public void removeAllViews(){children.clear();}
  public boolean onInterceptTouchEvent(MotionEvent e){return false;}
  protected void dispatchDraw(android.graphics.Canvas c){}
  protected boolean drawChild(android.graphics.Canvas c,View v,long time){return true;}
  @Override protected void onLayout(){
    for(View child:children)child.layout(0,0,child.getMeasuredWidth(),child.getMeasuredHeight());
  }
}''',
    'android/view/SurfaceView.java': 'package android.view; public class SurfaceView extends View {}',
    'android/widget/FrameLayout.java': '''package android.widget;
public class FrameLayout extends android.view.ViewGroup {
  public FrameLayout(android.content.Context c){}
  public static int parentMeasureCalls;
  @Override protected void onMeasure(int w,int h){
    parentMeasureCalls++;
    super.onMeasure(w,h);
    for(int i=0;i<getChildCount();i++)getChildAt(i).measure(w,h);
  }
}''',
    'com/nokia/ultra/LcdScreenFilter.java': 'package com.nokia.ultra; class LcdScreenFilter {}',
    'com/nokia/ultra/LcdScreenFilterRenderer.java': '''package com.nokia.ultra;
class LcdScreenFilterRenderer {
  static final int NO_CONTENT_LAYER=-1;
  void setFilter(LcdScreenFilter f){}
  int beginContent(android.graphics.Canvas c,int w,int h){return -1;}
  void endContent(android.graphics.Canvas c,int n){}
  void draw(android.graphics.Canvas c,int w,int h){}
}''',
    'com/nokia/ultra/E71MeasureRegression.java': '''package com.nokia.ultra;
import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
public class E71MeasureRegression {
  static int checks;
  static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
  static void traverse(LcdViewportLayout lcd,int w,int h){
    lcd.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
    lcd.layout(0,0,lcd.getMeasuredWidth(),lcd.getMeasuredHeight());
  }
  static void pageSize(View v,int w,int h,String name){
    check(v.getMeasuredWidth()==w && v.getMeasuredHeight()==h,name+" not measured: "+v.getMeasuredWidth()+"x"+v.getMeasuredHeight());
    check(v.getWidth()==w && v.getHeight()==h,name+" not laid out");
  }
  public static void main(String[] args){
    LcdViewportLayout lcd=new LcdViewportLayout(new Context());
    lcd.setContentRotation(0,false,true);
    // Boot page is attached before first window traversal.
    FrameLayout page=new FrameLayout(new Context()); View body=new View(); page.addView(body); lcd.addView(page);
    traverse(lcd,377,289);
    pageSize(page,377,283,"E71 standby"); pageSize(body,377,283,"E71 standby body");
    check(FrameLayout.parentMeasureCalls>0,"E71 bypassed FrameLayout.onMeasure");
    // Power off, power on, page replacement and window resize must measure new descendants.
    lcd.removeAllViews(); traverse(lcd,377,289);
    FrameLayout menu=new FrameLayout(new Context());View item=new View();menu.addView(item);lcd.addView(menu);
    lcd.requestContentLayout();traverse(lcd,377,289);
    pageSize(menu,377,283,"E71 replacement menu");pageSize(item,377,283,"E71 menu item");
    for(int[] size:new int[][]{{754,577},{320,240},{1080,2400},{500,200}}){
      int[] fitted=LcdDisplayPolicy.fitE71Aspect(size[0],size[1]);
      traverse(lcd,size[0],size[1]);pageSize(menu,fitted[0],fitted[1],"resized E71");
      pageSize(item,fitted[0],fitted[1],"resized E71 child");
    }
    // Switching models must invalidate the fitted E71 measurement and use the ordinary layout.
    lcd.setContentRotation(0,false,false);traverse(lcd,377,289);
    pageSize(menu,352,416,"ordinary handset");
    lcd.setContentRotation(0,false,true);traverse(lcd,377,289);pageSize(menu,377,283,"return to E71");
    System.out.println("E71 LCD production measurement: "+checks+" checks passed");
  }
}''',
}
with tempfile.TemporaryDirectory(prefix='e71-lcd-measure-') as directory:
    out = Path(directory)
    sources = []
    for name, content in STUBS.items():
        dest = out / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_text(content)
        sources.append(str(dest))
    for name in ['LcdViewportLayout.java', 'LcdDisplayPolicy.java', 'LcdGesturePolicy.java', 'EightWayDirectionPolicy.java']:
        sources.append(str(ROOT / 'app/src/main/java/com/nokia/ultra' / name))
    subprocess.run(['javac', '-encoding', 'UTF-8', '-d', str(out), *sources], check=True)
    subprocess.run(['java', '-cp', str(out), 'com.nokia.ultra.E71MeasureRegression'], check=True)
