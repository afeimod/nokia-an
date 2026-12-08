#!/usr/bin/env python3
"""Execute the real handset guide on a JVM with small, stateful Android doubles.

No Android SDK, emulator, device, source rewriting, or third-party packages required.
The doubles preserve text, enabled state, and click listeners; this is a behavior
contract test, not a pixel/layout or Android framework integration test.
"""
from pathlib import Path
import hashlib
import os
import shutil
import subprocess
import tempfile
import textwrap

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'app/src/main/java/com/nokia/ultra'
DEFAULT_JAVA_HOME = '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'

STUBS = {
    'android/R.java': '''
        package android;
        public final class R { public static final class attr {
          public static final int state_enabled=1, state_focused=2, state_pressed=3;
        }}
    ''',
    'android/content/Context.java': '''
        package android.content;
        public class Context {}
    ''',
    'android/content/res/ColorStateList.java': '''
        package android.content.res;
        public class ColorStateList { public ColorStateList(int[][] states,int[] colors) {} }
    ''',
    'android/graphics/Color.java': '''
        package android.graphics;
        public class Color {
          public static int rgb(int r,int g,int b) { return argb(255,r,g,b); }
          public static int argb(int a,int r,int g,int b) { return a<<24|r<<16|g<<8|b; }
        }
    ''',
    'android/graphics/Paint.java': '''
        package android.graphics;
        public class Paint {
          public static final int ANTI_ALIAS_FLAG=1;
          public enum Style { STROKE }
          public enum Cap { SQUARE }
          public Paint(int flags) {}
          public void setColor(int color) {}
          public void setStyle(Style style) {}
          public void setStrokeWidth(float width) {}
          public void setStrokeCap(Cap cap) {}
        }
    ''',
    'android/graphics/RectF.java': '''
        package android.graphics;
        public class RectF {
          public float left,top,right,bottom;
          public RectF() {}
          public RectF(float l,float t,float r,float b) { set(l,t,r,b); }
          public void set(float l,float t,float r,float b) { left=l;top=t;right=r;bottom=b; }
          public void setEmpty() { set(0,0,0,0); }
          public boolean isEmpty() { return right<=left || bottom<=top; }
          public float width() { return right-left; }
          public float height() { return bottom-top; }
          public float centerX() { return (left+right)/2; }
          public float centerY() { return (top+bottom)/2; }
        }
    ''',
    'android/graphics/Canvas.java': '''
        package android.graphics;
        public class Canvas {
          public void drawColor(int color) {}
          public void drawRect(RectF rect,Paint paint) {}
          public void drawLine(float x,float y,float xx,float yy,Paint paint) {}
        }
    ''',
    'android/graphics/Typeface.java': '''
        package android.graphics;
        public class Typeface {
          public static final Typeface DEFAULT=new Typeface();
          public static final int BOLD=1;
        }
    ''',
    'android/graphics/drawable/GradientDrawable.java': '''
        package android.graphics.drawable;
        public class GradientDrawable {
          public static final int RECTANGLE=0;
          public void setShape(int shape) {}
          public void setColor(int color) {}
          public void setStroke(int width,int color) {}
        }
    ''',
    'android/graphics/drawable/StateListDrawable.java': '''
        package android.graphics.drawable;
        public class StateListDrawable { public void addState(int[] states,Object drawable) {} }
    ''',
    'android/util/TypedValue.java': '''
        package android.util;
        public class TypedValue { public static final int COMPLEX_UNIT_PX=0; }
    ''',
    'android/view/Gravity.java': '''
        package android.view;
        public class Gravity { public static final int TOP=48,START=8388611,CENTER_VERTICAL=16,CENTER=17; }
    ''',
    'android/view/KeyEvent.java': '''
        package android.view;
        public class KeyEvent {
          public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MULTIPLE=2;
          public static final int KEYCODE_BACK=4,KEYCODE_DPAD_UP=19,KEYCODE_DPAD_DOWN=20,
              KEYCODE_DPAD_LEFT=21,KEYCODE_DPAD_RIGHT=22,KEYCODE_DPAD_CENTER=23,
              KEYCODE_VOLUME_UP=24,KEYCODE_VOLUME_DOWN=25,KEYCODE_ENTER=66,
              KEYCODE_BUTTON_A=96,KEYCODE_ESCAPE=111,KEYCODE_VOLUME_MUTE=164,
              KEYCODE_NUMPAD_ENTER=160,FLAG_CANCELED=32;
          private final int action,key,flags;
          public KeyEvent(int action,int key) { this(0,0,action,key,0,0,0,0,0); }
          public KeyEvent(long down,long time,int action,int key,int repeat,int meta,
              int device,int scan,int flags) { this.action=action;this.key=key;this.flags=flags; }
          public int getAction() { return action; }
          public int getKeyCode() { return key; }
          public boolean isCanceled() { return (flags & FLAG_CANCELED)!=0; }
        }
    ''',
    'android/view/View.java': '''
        package android.view;
        import android.content.Context;
        import android.graphics.Canvas;
        public class View {
          public static final int VISIBLE=0,INVISIBLE=4,IMPORTANT_FOR_ACCESSIBILITY_YES=1;
          private boolean enabled=true;
          private OnClickListener listener;
          public interface OnClickListener { void onClick(View v); }
          public View(Context context) {}
          public void setOnClickListener(OnClickListener value) { listener=value; }
          public boolean performClick() {
            if (!enabled || listener==null) return false;
            listener.onClick(this);return true;
          }
          public void setEnabled(boolean value) { enabled=value; }
          public boolean isEnabled() { return enabled; }
          public boolean dispatchKeyEvent(KeyEvent event) { return false; }
          public void setWillNotDraw(boolean value) {}
          public void setClickable(boolean value) {}
          public void setFocusable(boolean value) {}
          public void setFocusableInTouchMode(boolean value) {}
          public void setSoundEffectsEnabled(boolean value) {}
          public void setImportantForAccessibility(int value) {}
          public void setContentDescription(CharSequence value) {}
          public void setPadding(int l,int t,int r,int b) {}
          public void setBackground(Object value) {}
          public void setElevation(float value) {}
          public void setVisibility(int value) {}
          public void setPivotX(float value) {}
          public void setPivotY(float value) {}
          public void setScaleX(float value) {}
          public void setScaleY(float value) {}
          public void setTranslationX(float value) {}
          public void setTranslationY(float value) {}
          public void setMinimumHeight(int value) {}
          public void setMinimumWidth(int value) {}
          public void setStateListAnimator(Object value) {}
          public void requestLayout() {}
          public void invalidate() {}
          protected void setMeasuredDimension(int w,int h) {}
          protected void onMeasure(int w,int h) {}
          protected void onLayout(boolean changed,int l,int t,int r,int b) {}
          protected void onDraw(Canvas canvas) {}
          public void measure(int w,int h) { onMeasure(w,h); }
          public void layout(int l,int t,int r,int b) { onLayout(true,l,t,r,b); }
          public static class MeasureSpec {
            public static final int EXACTLY=0x40000000;
            public static int getSize(int spec) { return spec & 0x3fffffff; }
            public static int makeMeasureSpec(int size,int mode) { return size|mode; }
          }
        }
    ''',
    'android/view/ViewGroup.java': '''
        package android.view;
        import android.content.Context;
        public class ViewGroup extends View {
          public ViewGroup(Context context) { super(context); }
          public void addView(View view,LayoutParams params) {}
          public static class LayoutParams {
            public int width,height;
            public LayoutParams(int w,int h) { width=w;height=h; }
          }
        }
    ''',
    'android/widget/TextView.java': '''
        package android.widget;
        import android.content.Context;
        import android.content.res.ColorStateList;
        import android.graphics.Typeface;
        import android.view.View;
        public class TextView extends View {
          private CharSequence text="";
          public TextView(Context context) { super(context); }
          public void setText(CharSequence value) { text=value; }
          public CharSequence getText() { return text; }
          public void setTextSize(int unit,float size) {}
          public void setTextColor(int color) {}
          public void setTextColor(ColorStateList color) {}
          public void setIncludeFontPadding(boolean value) {}
          public void setGravity(int value) {}
          public void setTypeface(Typeface value,int style) {}
          public void setLineSpacing(float add,float mult) {}
        }
    ''',
    'android/widget/Button.java': '''
        package android.widget;
        import android.content.Context;
        public class Button extends TextView {
          public Button(Context context) { super(context); }
          public void setAllCaps(boolean value) {}
          public void setMinHeight(int value) {}
          public void setMinWidth(int value) {}
        }
    ''',
    'android/widget/LinearLayout.java': '''
        package android.widget;
        import android.content.Context;
        import android.view.ViewGroup;
        public class LinearLayout extends ViewGroup {
          public static final int VERTICAL=1,HORIZONTAL=0;
          public LinearLayout(Context context) { super(context); }
          public void setOrientation(int value) {}
          public static class LayoutParams extends ViewGroup.LayoutParams {
            public int rightMargin,topMargin;
            public LayoutParams(int w,int h) { super(w,h); }
            public LayoutParams(int w,int h,float weight) { super(w,h); }
          }
        }
    ''',
}

HARNESS = r'''
package com.nokia.ultra;
import android.content.Context;
import android.view.KeyEvent;
import android.widget.Button;
import android.widget.TextView;
import java.lang.reflect.Field;

public final class HandsetGuideContract {
  static int checks,contracts;
  static final String[] TITLES={"长按电源开机","方向与中心确认","左右软键","菜单和返回","更换机身外观","设置与帮助"};
  static final String SWITCH="开机后进入：\n主菜单 → 工具 → 设置 → 机身外观\n选择 Ultra、N79、5730、5320、N82、N-Gage QD 或无机身模式。选择后自动保存，QD 自动横屏。无机身模式可用布局工具栏拖动屏幕、四角缩放并调整虚拟键。";
  static final String HELP="主菜单 → 工具 → 设置\n可调整按键震动及其他选项。\n待机时连续向下可选中日程与使用说明，确认进入帮助，可随时重看指南。";
  interface Contract { void run() throws Exception; }
  static void run(String name,Contract test) throws Exception {
    test.run();contracts++;System.out.println("PASS "+name);
  }
  static void check(boolean value,String why) {
    checks++;if(!value) throw new AssertionError(why);
  }
  static void equal(Object expected,Object actual,String why) {
    check(expected.equals(actual),why+"; expected="+expected+", actual="+actual);
  }
  static Object field(Object target,String name) throws Exception {
    Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(target);
  }
  static String text(HandsetGuideView guide,String name) throws Exception {
    return ((TextView)field(guide,name)).getText().toString();
  }
  static Button button(HandsetGuideView guide,String name) throws Exception {
    return (Button)field(guide,name);
  }
  static void click(HandsetGuideView guide,String name) throws Exception {
    check(button(guide,name).performClick(),name+" listener executed");
  }
  static HandsetGuideView guide(HandsetModel model,int[] closes) {
    return new HandsetGuideView(new Context(),model,()->closes[0]++);
  }
  static void at(HandsetGuideView g,HandsetModel model,int step) throws Exception {
    equal(TITLES[step],text(g,"heading"),"page title "+step);
    equal((model==null?"":model.label+" · ")+(step+1)+" / 6",text(g,"progress"),"six-page progress");
    equal(step>0,button(g,"previous").isEnabled(),"previous enabled state");
    equal(step==5?"完成":"下一步",text(g,"next"),"next/finish label");
    equal(step==5?"完成":"跳过",text(g,"skip"),"skip/finish label");
  }
  static void advance(HandsetGuideView g,int count) throws Exception {
    for(int i=0;i<count;i++) click(g,"next");
  }
  static KeyEvent up(int key) { return new KeyEvent(KeyEvent.ACTION_UP,key); }
  static void inertAfterClose(HandsetGuideView g,int[] closes,int step) throws Exception {
    click(g,"next");click(g,"skip");
    g.closeGuide();
    check(g.handleKey(up(KeyEvent.KEYCODE_DPAD_RIGHT)),"closed key consumed");
    check(g.handleKey(up(KeyEvent.KEYCODE_BACK)),"closed back consumed");
    at(g,HandsetModel.ULTRA,step);
    equal(1,closes[0],"close callback exactly once");
  }
  public static void main(String[] args) throws Exception {
    run("six real pages and reversible button navigation",()->{
      int[] closes={0};HandsetGuideView g=guide(HandsetModel.ULTRA,closes);
      at(g,HandsetModel.ULTRA,0);
      check(!button(g,"previous").performClick(),"first-page previous disabled");
      check(g.handleKey(up(KeyEvent.KEYCODE_DPAD_LEFT)),"first-page left consumed");
      at(g,HandsetModel.ULTRA,0);
      for(int step=1;step<6;step++) {
        click(g,"next");at(g,HandsetModel.ULTRA,step);
        equal(0,closes[0],"page navigation does not close");
      }
      for(int step=4;step>=0;step--) { click(g,"previous");at(g,HandsetModel.ULTRA,step); }
      equal(0,closes[0],"returning from final page does not close");
    });
    run("displayed physical-key instructions",()->{
      HandsetGuideView g=guide(HandsetModel.ULTRA,new int[]{0});
      equal("电源键是方向键右侧的方形大键。\n长按方向键右侧方形大键约1秒开机或打开电源菜单。",text(g,"instructions"),"Ultra power text");
      click(g,"next");
      equal("按四向键移动选择。\n按中心键确认或打开项目。\n请点屏幕上的“下一步”继续指南，完成后即可操作机身。",text(g,"instructions"),"direction and confirm help");
      click(g,"next");
      equal("左右软键对应屏幕底部的提示。\n左软键常用于选项，右软键常用于返回；具体功能以当前屏幕文字为准。",text(g,"instructions"),"soft key help");
      click(g,"next");
      equal("菜单键打开主菜单。\n返回／清除键用于退回或删除输入；右软键也可按屏幕提示返回。\n指南中按返回或 ESC 可关闭。",text(g,"instructions"),"menu, clear, back and escape help");
    });
    run("appearance path, seven modes, autosave and QD orientation",()->{
      for(HandsetModel model:HandsetModel.all()) {
        HandsetGuideView g=guide(model,new int[]{0});advance(g,4);at(g,model,4);
        equal(SWITCH,text(g,"instructions"),"exact appearance menu path and seven model choices");
        click(g,"next");at(g,model,5);
        equal(HELP,text(g,"instructions"),"final settings and repeat-guide help");
      }
    });
    run("both final completion buttons close once",()->{
      for(String route:new String[]{"next","skip"}) {
        int[] closes={0};HandsetGuideView g=guide(HandsetModel.ULTRA,closes);
        advance(g,5);at(g,HandsetModel.ULTRA,5);click(g,route);
        equal(1,closes[0],route+" completes");inertAfterClose(g,closes,5);
      }
    });
    run("skip from every earlier page is immediate and idempotent",()->{
      for(int step=0;step<5;step++) {
        int[] closes={0};HandsetGuideView g=guide(HandsetModel.ULTRA,closes);
        advance(g,step);click(g,"skip");equal(1,closes[0],"skip callback");
        inertAfterClose(g,closes,step);
      }
    });
    run("release-only navigation and canceled/unknown keys",()->{
      int[] closes={0};HandsetGuideView g=guide(HandsetModel.ULTRA,closes);
      check(!g.handleKey(null),"null event not handled");
      for(int key:new int[]{KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_ESCAPE}) {
        check(g.handleKey(new KeyEvent(KeyEvent.ACTION_DOWN,key)),"key down consumed");
        check(g.handleKey(new KeyEvent(0,0,KeyEvent.ACTION_UP,key,0,0,0,0,KeyEvent.FLAG_CANCELED)),"canceled up consumed");
        at(g,HandsetModel.ULTRA,0);equal(0,closes[0],"down/canceled does not close");
      }
      for(int key:new int[]{KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN,999}) {
        check(g.handleKey(up(key)),"unknown/non-navigation key consumed");at(g,HandsetModel.ULTRA,0);
      }
      check(g.handleKey(new KeyEvent(KeyEvent.ACTION_MULTIPLE,KeyEvent.KEYCODE_ENTER)),"multiple action consumed");
      at(g,HandsetModel.ULTRA,0);equal(0,closes[0],"inert keys leave open");
    });
    run("all forward keys navigate, move left and complete",()->{
      for(int key:new int[]{KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_CENTER,
          KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_NUMPAD_ENTER,KeyEvent.KEYCODE_BUTTON_A}) {
        int[] closes={0};HandsetGuideView g=guide(HandsetModel.ULTRA,closes);
        check(g.handleKey(up(key)),"forward release consumed");at(g,HandsetModel.ULTRA,1);
        check(g.handleKey(up(KeyEvent.KEYCODE_DPAD_LEFT)),"left release consumed");at(g,HandsetModel.ULTRA,0);
        for(int step=1;step<6;step++) { check(g.handleKey(up(key)),"forward release");at(g,HandsetModel.ULTRA,step); }
        equal(0,closes[0],"last page still open");
        check(g.handleKey(up(key)),"final forward consumed");equal(1,closes[0],"final key completes");
        inertAfterClose(g,closes,5);
      }
    });
    run("Back and Escape close from every page",()->{
      for(int key:new int[]{KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_ESCAPE}) {
        for(int step=0;step<6;step++) {
          int[] closes={0};HandsetGuideView g=guide(HandsetModel.ULTRA,closes);advance(g,step);
          check(g.dispatchKeyEvent(up(key)),"dispatch close key consumed");
          equal(1,closes[0],"close callback");inertAfterClose(g,closes,step);
        }
      }
    });
    run("volume events propagate without navigation before/after close",()->{
      int[] closes={0};HandsetGuideView g=guide(HandsetModel.ULTRA,closes);
      for(int phase=0;phase<2;phase++) {
        for(int key:new int[]{KeyEvent.KEYCODE_VOLUME_UP,KeyEvent.KEYCODE_VOLUME_DOWN,KeyEvent.KEYCODE_VOLUME_MUTE}) {
          for(int action:new int[]{KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP}) {
            KeyEvent event=new KeyEvent(action,key);
            check(!g.handleKey(event),"volume unhandled by guide");
            check(!g.dispatchKeyEvent(event),"volume propagates through dispatch");
            at(g,HandsetModel.ULTRA,0);
          }
        }
        equal(phase,closes[0],"volume never closes");g.closeGuide();
      }
    });
    run("model changes refresh real labels/power text and retain current page",()->{
      HandsetGuideView g=guide(HandsetModel.ULTRA,new int[]{0});
      for(HandsetModel model:HandsetModel.all()) {
        g.updateGeometry(model,1,2,3);at(g,model,0);
        String location=model.isFrameless()?"使用可拖动和缩放的虚拟按键。":model==HandsetModel.ULTRA?"电源键是方向键右侧的方形大键。":"箭头指向红色挂机键。";
        String hint=model.isFrameless()?"长按虚拟电源键约 1 秒开机或打开电源菜单；布局工具栏可调整或显示按键。":model==HandsetModel.ULTRA?"长按方向键右侧方形大键约1秒开机或打开电源菜单。":model.label+" 无独立正面电源键；长按红色挂机键 1 秒开机或打开电源菜单，短按待机/挂机。";
        equal(location+"\n"+hint,text(g,"instructions"),"model-specific power help");
      }
      advance(g,4);
      for(HandsetModel model:HandsetModel.all()) {
        g.updateGeometry(model,.5f,4,5);at(g,model,4);
        equal(SWITCH,text(g,"instructions"),"appearance help retained on model switch");
      }
      click(g,"next");g.updateGeometry(HandsetModel.N79,.5f,4,5);at(g,HandsetModel.N79,5);
      equal(HELP,text(g,"instructions"),"help retained on final-page model switch");
      g.updateGeometry(null,0,0,0);at(g,null,5);
      equal(HELP,text(g,"instructions"),"null model retains help page");
      for(int i=0;i<5;i++) click(g,"previous");
      at(g,null,0);
      equal("电源键是方向键右侧的方形大键。\n长按箭头所指的电源键开机。",text(g,"instructions"),"null model power fallback");
    });
    run("dispatch routes navigation and null close callback is valid",()->{
      HandsetGuideView g=new HandsetGuideView(new Context(),HandsetModel.ULTRA,null);
      check(g.dispatchKeyEvent(up(KeyEvent.KEYCODE_ENTER)),"dispatch forwards enter");at(g,HandsetModel.ULTRA,1);
      check(g.dispatchKeyEvent(up(KeyEvent.KEYCODE_DPAD_LEFT)),"dispatch forwards left");at(g,HandsetModel.ULTRA,0);
      check(!g.dispatchKeyEvent(null),"null dispatch unhandled");
      g.closeGuide();g.closeGuide();
      check(g.handleKey(up(KeyEvent.KEYCODE_ENTER)),"closed without callback safe");at(g,HandsetModel.ULTRA,0);
    });
    System.out.println("PASS "+contracts+" contracts, "+checks+" assertions (real HandsetGuideView + HandsetModel)");
  }
}
'''


def java_tools():
    explicit = os.environ.get('NOKIA_TEST_JAVA_HOME') or os.environ.get('JAVA_HOME')
    home = Path(explicit or DEFAULT_JAVA_HOME)
    javac, java = home / 'bin/javac', home / 'bin/java'
    if javac.is_file() and java.is_file():
        return str(javac), str(java)
    if not explicit and shutil.which('javac') and shutil.which('java'):
        return shutil.which('javac'), shutil.which('java')
    raise SystemExit(f'JDK not found at {home}; set NOKIA_TEST_JAVA_HOME to a JDK home')


def main():
    javac, java = java_tools()
    production = [SOURCE / name for name in ('HandsetGuideView.java', 'HandsetModel.java', 'KeyMap.java')]
    for path in production:
        print(f'SOURCE {path.name} sha256={hashlib.sha256(path.read_bytes()).hexdigest()}', flush=True)
    with tempfile.TemporaryDirectory(prefix='nokia-handset-guide-') as temp:
        temp = Path(temp)
        sources = []
        for name, source in {**STUBS, 'com/nokia/ultra/HandsetGuideContract.java': HARNESS}.items():
            path = temp / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(textwrap.dedent(source).strip() + '\n', encoding='utf-8')
            sources.append(path)
        classes = temp / 'classes'
        classes.mkdir()
        subprocess.run([javac, '-encoding', 'UTF-8', '-d', str(classes),
                        *map(str, sources), *map(str, production)], check=True)
        subprocess.run([java, '-cp', str(classes), 'com.nokia.ultra.HandsetGuideContract'], check=True)


if __name__ == '__main__':
    main()
