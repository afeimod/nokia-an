// Execute the production Java state machine with minimal Android event/view stubs.
// This checks event routing and JS commands, not Chromium gesture recognition or device pixels.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {spawnSync} = require('node:child_process');

test('actual Java native/captured pinch, third finger, interruption, remaining pan and resume sizes never invent a tap', t => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'nokia-zoom-events-'));
  const sources = {
    'android/content/Context.java': 'package android.content; public class Context {}',
    'android/os/SystemClock.java': 'package android.os; public class SystemClock { public static long uptimeMillis(){return System.nanoTime()/1000000;} }',
    'android/view/MotionEvent.java': `package android.view;
      public class MotionEvent {
        public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,ACTION_POINTER_DOWN=5,ACTION_POINTER_UP=6;
        int action,index; float[] xy; int[] ids;
        public MotionEvent(int action,int index,float...xy){this.action=action;this.index=index;this.xy=xy;ids=new int[xy.length/2];for(int i=0;i<ids.length;i++)ids[i]=i;}
        public static MotionEvent obtain(MotionEvent e){MotionEvent n=new MotionEvent(e.action,e.index,e.xy.clone());n.ids=e.ids.clone();return n;}
        public int getActionMasked(){return action;} public int getActionIndex(){return index;}
        public void setAction(int a){action=a;} public void recycle(){}
        public int getPointerCount(){return ids.length;} public int getPointerId(int i){return ids[i];}
        public int findPointerIndex(int id){for(int i=0;i<ids.length;i++)if(ids[i]==id)return i;return -1;}
        public float getX(int i){return xy[i*2];} public float getY(int i){return xy[i*2+1];}
      }`,
    'android/view/View.java': `package android.view; public class View {
      public ViewGroup parent; public int width=352,height=416,sx,sy; public float scaleX=1,scaleY=1;
      public Object getParent(){return parent;} public void setPivotX(float x){} public void setPivotY(float y){}
      public void setScaleX(float x){scaleX=x;} public void setScaleY(float y){scaleY=y;}
      public void setTranslationX(float x){} public void setTranslationY(float y){} public void requestLayout(){}
      public int getWidth(){return width;} public int getHeight(){return height;} public void scrollBy(int x,int y){sx+=x;sy+=y;}
      public boolean dispatchTouchEvent(MotionEvent e){return true;}
      protected void onSizeChanged(int w,int h,int ow,int oh){} protected void onDetachedFromWindow(){}
      public void resize(int w,int h){int ow=width,oh=height;width=w;height=h;onSizeChanged(w,h,ow,oh);}
      public void detach(){onDetachedFromWindow();}
    }`,
    'android/view/ViewGroup.java': `package android.view; public class ViewGroup extends View {
      public View child; public static class LayoutParams {public static final int MATCH_PARENT=-1;public LayoutParams(int w,int h){}}
      public void addView(View v,LayoutParams p){child=v;v.parent=this;} public void removeView(View v){child=null;v.parent=null;}
      public void setClipChildren(boolean b){} public void setClipToPadding(boolean b){}
      public boolean dispatchTouchEvent(MotionEvent e){return child.dispatchTouchEvent(e);}
    }`,
    'android/widget/FrameLayout.java': 'package android.widget; public class FrameLayout extends android.view.ViewGroup { public FrameLayout(android.content.Context c){} public static class LayoutParams extends android.view.ViewGroup.LayoutParams {public LayoutParams(int w,int h){super(w,h);}} }',
    'android/webkit/WebView.java': `package android.webkit; import java.util.*; import android.view.*;
      public class WebView extends View {
        public List<Integer> events=new ArrayList<>(); public List<String> scripts=new ArrayList<>(); public int clicks; boolean down;
        public void evaluateJavascript(String s,Object cb){scripts.add(s);} public float getScale(){return 1;}
        public boolean dispatchTouchEvent(MotionEvent e){int a=e.getActionMasked();events.add(a);if(a==0)down=true;if(a==3)down=false;if(a==1){if(down)clicks++;down=false;}return true;}
      }`,
    'com/nokia/ultra/GestureBehavior.java': `package com.nokia.ultra;
      import android.content.Context; import android.view.MotionEvent; import android.webkit.WebView;
      public class GestureBehavior {
        static int checks; static void ok(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
        static void send(BrowserZoomLayout z,int action,int lifted,float...xy){z.dispatchTouchEvent(new MotionEvent(action,lifted,xy));}
        static BrowserZoomLayout make(WebView v){return new BrowserZoomLayout(new Context(),v,2);}
        static void start(BrowserZoomLayout z){send(z,0,0,100,100);send(z,5,1,100,100,200,100);}
        static void tap(BrowserZoomLayout z){send(z,0,0,100,100);send(z,1,0,100,100);}
        static void end(BrowserZoomLayout z,WebView v){send(z,6,1,100,100,240,100);send(z,2,0,80,70);send(z,1,0,80,70);ok(v.clicks==0,"multi-touch created click");ok(v.sx==40&&v.sy==60,"survivor must pan at renderer density");ok(v.events.stream().filter(a->a==0).count()==1,"synthetic DOWN");ok(v.events.get(v.events.size()-1)==3,"child must terminate CANCEL");tap(z);ok(v.clicks==1,"fresh tap lost");}
        public static void main(String[] args){
          WebView nativeView=new WebView();BrowserZoomLayout nativeZoom=make(nativeView);start(nativeZoom);nativeZoom.onPageScaleChanged(1.2f);send(nativeZoom,2,0,100,100,240,100);end(nativeZoom,nativeView);ok(nativeZoom.getZoom()==1,"native zoom forced viewport");
          WebView forcedView=new WebView();BrowserZoomLayout forced=make(forcedView);start(forced);send(forced,2,0,100,100,220,100);send(forced,2,0,100,100,240,100);ok(forced.getZoom()>1,"fallback was not captured");end(forced,forcedView);
          WebView threeView=new WebView();BrowserZoomLayout three=make(threeView);start(three);send(three,5,2,100,100,200,100,300,100);send(three,6,2,100,100,200,100,300,100);end(three,threeView);
          WebView restartView=new WebView();BrowserZoomLayout restart=make(restartView);start(restart);send(restart,6,1,100,100,200,100);send(restart,5,1,100,100,210,100);send(restart,2,0,100,100,230,100);send(restart,6,1,100,100,230,100);send(restart,1,0,100,100);ok(restartView.clicks==0,"second pinch in cancelled stream clicked");ok(restartView.events.stream().filter(a->a==0).count()==1,"second pinch invented DOWN");
          WebView interruptedView=new WebView();BrowserZoomLayout interrupted=make(interruptedView);start(interrupted);interrupted.releaseGesture();send(interrupted,1,0,100,100);ok(interruptedView.clicks==0,"release forwarded UP");tap(interrupted);ok(interruptedView.clicks==1,"post-release tap lost");
          WebView cancelView=new WebView();BrowserZoomLayout cancelled=make(cancelView);start(cancelled);send(cancelled,3,0,100,100,200,100);ok(cancelView.clicks==0,"cancel clicked");tap(cancelled);ok(cancelView.clicks==1,"post-cancel tap lost");
          WebView sizeView=new WebView();BrowserZoomLayout size=make(sizeView);size.resize(352,416);size.zoomBy(.5f);size.resize(352,200);ok(size.getZoom()==.5f,"height reset zoom");size.resize(0,0);size.resize(352,416);ok(size.getZoom()==.5f,"zero-sized background layout reset zoom");size.setRendererDensity(3);ok(size.getZoom()==.5f,"density reset zoom");ok(Math.abs(sizeView.scaleX-1f/3)<.0001,"density compensation not absolute");size.resize(416,352);ok(size.getZoom()==1,"rotation width did not reset");
          for(boolean capture:new boolean[]{false,true}) { WebView deadView=new WebView();BrowserZoomLayout dead=make(deadView);start(dead);if(capture){send(dead,2,0,100,100,220,100);send(dead,2,0,100,100,240,100);}int events=deadView.events.size(),scripts=deadView.scripts.size();dead.abandonRenderer();dead.detach();ok(deadView.events.size()==events,"renderer death sent touch event");ok(deadView.scripts.size()==scripts,"renderer death evaluated JS"); }
          System.out.println("GestureBehavior checks="+checks);
        }
      }`
  };
  try {
    for (const [name,content] of Object.entries(sources)) {const file=path.join(root,name);fs.mkdirSync(path.dirname(file),{recursive:true});fs.writeFileSync(file,content);}
    const owned=path.join(__dirname,'../main/java/com/nokia/ultra');
    const files=[...Object.keys(sources).map(name=>path.join(root,name)),path.join(owned,'BrowserZoomLayout.java'),path.join(owned,'BrowserZoomPolicy.java')];
    const compiled=spawnSync('javac',['-encoding','UTF-8','-d',root,...files],{encoding:'utf8'});
    assert.equal(compiled.status,0,compiled.stderr || compiled.error?.message);
    const run=spawnSync('java',['-cp',root,'com.nokia.ultra.GestureBehavior'],{encoding:'utf8'});
    assert.equal(run.status,0,run.stderr);assert.match(run.stdout,/GestureBehavior checks=\d+/);t.diagnostic(run.stdout.trim());
  } finally {fs.rmSync(root,{recursive:true,force:true});}
});
