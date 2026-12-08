#!/usr/bin/env python3
"""Exercise actual native TextBox/Form/TextField and current Displayable transitions.
Android doubles model focus, IME and Surface attachment; no device/EGL claims.
"""
from pathlib import Path
import importlib.util
import os
import re
import subprocess
import tempfile
import argparse

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--verify-style-mutants', action='store_true', help='prove missing adapter bind styling and opaque Item backgrounds fail')
parser.add_argument('--verify-form-mutants', action='store_true', help='prove stale Form append, unconditional Item invalidation, and lost wrapperless invalidation fail')
args = parser.parse_args()

ROOT = Path(__file__).resolve().parents[3]
JAVA = ROOT / 'runtime/jlmod/src/java'
JDK = Path(os.environ.get('JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))

def block(text, signature):
    masked = re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'',
                    lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), text)
    start = masked.index(signature)
    opening = masked.index('{', start)
    depth = 0
    for end in range(opening, len(masked)):
        depth += (masked[end] == '{') - (masked[end] == '}')
        if depth == 0:
            return text[start:end + 1]
    raise AssertionError(signature)

micro = (JAVA / 'javax/microedition/shell/MicroActivity.java').read_text()
canvas = (JAVA / 'javax/microedition/lcdui/Canvas.java').read_text()
display = (JAVA / 'javax/microedition/lcdui/Display.java').read_text()
item = (JAVA / 'javax/microedition/lcdui/Item.java').read_text()
micro_methods = '\n'.join(block(micro, signature) for signature in (
    'private void setInlineCurrent(Displayable previous, Displayable next)',
    'public final boolean isInlineTextInputActive(EditText editor)',
    'public final void prepareInlineTextInput(EditText editor)',
    'private InlineScreenStyle inlineScreenStyle()',
    'public final void prepareInlineScreenView(View view)',
    'public final void prepareInlineAdapterView(View view)',
    'public final void refreshInlineScreenStyle()',
    'protected int getInlineScreenBackgroundColor()',
    'protected int getInlineScreenTextColor()',
    'protected int getInlineScreenAccentColor()',
    'public final EditText getInlineTextInputEditor()',
    'public final boolean requestInlineTextInput()',
    'public final boolean requestInlineTextInput(EditText editor)',
    'public final void dismissInlineHostTextInput()',
    'protected boolean isInlineHostKeyboardEnabled()',
    'protected boolean onInlineHostTextInputRequested(EditText editor)',
    'protected void onInlineHostTextInputClosed(EditText editor)',
    'public final boolean dispatchInlineTextInputKey(int androidKeyCode, boolean down)',
    'public final void resumeInlinePresentationAfterInput()',
    'private EditText findInlineEditor(View view)',
    'private void clearInlineViews()',
    'public void setCurrent(Displayable displayable)',
))
spec = importlib.util.spec_from_file_location('service', Path(__file__).with_name('run-service-input-tests.py'))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)
stubs = {key: value for key, value in module.STUBS.items() if key.startswith('android/text') or key == 'android/os/Looper.java' or key == 'androidx/appcompat/widget/AppCompatEditText.java'}
stubs.update({
'android/content/Context.java': '''package android.content;public class Context {public static class Theme {public void resolveAttribute(int a,android.util.TypedValue t,boolean b){}}public Theme getTheme(){return new Theme();}public static final String INPUT_METHOD_SERVICE="input";public android.content.res.Resources getResources(){return new android.content.res.Resources();}public Object getSystemService(String n){return android.view.inputmethod.InputMethodManager.INSTANCE;}}''',
'android/content/res/Resources.java': '''package android.content.res;public class Resources {public Object getDisplayMetrics(){return null;}}''',
'android/util/TypedValue.java': '''package android.util;public class TypedValue {public int resourceId=1;public static final int COMPLEX_UNIT_DIP=1,COMPLEX_UNIT_PX=0;public static float applyDimension(int n,float v,Object d){return v;}}''',
'android/os/SystemClock.java': '''package android.os;public class SystemClock {public static long uptimeMillis(){return 1;}}''',
'android/view/ViewParent.java': 'package android.view;public interface ViewParent {}',
'android/view/Gravity.java': 'package android.view;public class Gravity {public static final int TOP=48,START=8388611;}',
'android/view/MenuItem.java': 'package android.view;public interface MenuItem {int getGroupId();}',
'android/view/View.java': '''package android.view;public class View implements ViewParent {
 public static final int GONE=8,VISIBLE=0;public void setVisibility(int n){}public ViewParent parent;public boolean focused,enabled=true;public int focusRequests,invalidates,attaches,detaches,width=240,backgroundColor,padding,minimumHeight;public Object background;public interface OnLayoutChangeListener{void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob);}public OnLayoutChangeListener layoutListener;public void addOnLayoutChangeListener(OnLayoutChangeListener l){layoutListener=l;}public int getWidth(){return width;}public void layoutWidth(int n){int old=width;width=n;if(layoutListener!=null)layoutListener.onLayoutChange(this,0,0,n,320,0,0,old,320);}public void setBackgroundColor(int c){backgroundColor=c;}public void setBackground(Object d){background=d;}public void setMinimumWidth(int n){}public void setMinimumHeight(int n){minimumHeight=n;}public static View focus;public View(){}public View(android.content.Context c){}public android.content.Context getContext(){return javax.microedition.util.ContextHolder.getActivity();}
 public ViewParent getParent(){return parent;}public boolean isEnabled(){return enabled;}public boolean hasFocus(){return focused;}public boolean requestFocus(){if(focus!=null)focus.focused=false;focus=this;focused=true;focusRequests++;return true;}public void setEnabled(boolean b){enabled=b;}public void setLayoutParams(Object o){}public void setPadding(int a,int b,int c,int d){padding=a;}public void bringToFront(){}public void postInvalidate(){invalidates++;}public void invalidate(){invalidates++;}public boolean dispatchKeyEvent(KeyEvent e){return false;}
}''',
'android/view/ViewGroup.java': '''package android.view;import java.util.*;public class ViewGroup extends View {public List<View> children=new ArrayList<>();public ViewGroup(){}public ViewGroup(android.content.Context c){super(c);}public int getChildCount(){return children.size();}public View getChildAt(int n){return children.get(n);}public void addView(View v){addView(v,children.size(),null);}public void addView(View v,int n){addView(v,n,null);}public void addView(View v,Object p){addView(v,children.size(),p);}public void addView(View v,int n,Object p){if(v.parent!=null)throw new AssertionError("already attached");children.add(n,v);v.parent=this;v.attaches++;}public void removeViewAt(int n){View v=children.remove(n);v.parent=null;v.detaches++;}public void removeAllViews(){while(!children.isEmpty())removeViewAt(0);}public boolean hasFocus(){if(super.hasFocus())return true;for(View v:children)if(v.hasFocus())return true;return false;}public boolean dispatchKeyEvent(KeyEvent e){for(View v:children)if(v.hasFocus()&&v.dispatchKeyEvent(e))return true;return false;}public static class LayoutParams {public static final int MATCH_PARENT=-1,WRAP_CONTENT=-2;}}
''',
'android/widget/FrameLayout.java': '''package android.widget;public class FrameLayout extends android.view.ViewGroup {public static class LayoutParams {public LayoutParams(int a,int b){}}}''',
'android/widget/LinearLayout.java': '''package android.widget;public class LinearLayout extends android.view.ViewGroup {public static final int VERTICAL=1;public LinearLayout(android.content.Context c){super(c);}public void setOrientation(int n){}public static class LayoutParams extends android.view.ViewGroup.LayoutParams {public LayoutParams(int a,int b){}public LayoutParams(int a,int b,float weight){}}}''',
'android/widget/ScrollView.java': '''package android.widget;public class ScrollView extends android.view.ViewGroup {public ScrollView(android.content.Context c){super(c);}}''',
'android/view/KeyEvent.java': '''package android.view;public class KeyEvent {public static final int ACTION_DOWN=0,ACTION_UP=1,KEYCODE_DEL=67,KEYCODE_DPAD_LEFT=21,KEYCODE_DPAD_RIGHT=22,KEYCODE_ENTER=66,KEYCODE_0=7;public final int action,keyCode;public KeyEvent(long d,long t,int a,int k,int r){action=a;keyCode=k;}}''',
'android/view/Surface.java': '''package android.view;public class Surface {public boolean valid=true;public boolean isValid(){return valid;}}''',
'android/view/inputmethod/InputMethodManager.java': '''package android.view.inputmethod;public class InputMethodManager {public static final InputMethodManager INSTANCE=new InputMethodManager();public static final int SHOW_IMPLICIT=1;public android.widget.EditText target;public int opens;public boolean showSoftInput(android.widget.EditText e,int flags){target=e;opens++;return true;}}''',
'javax/microedition/lcdui/ViewHandler.java': '''package javax.microedition.lcdui;public class ViewHandler {public static final java.util.Queue<Runnable> queue=new java.util.ArrayDeque<>();public static void postEvent(Runnable r){queue.add(r);}public static void drain(){Runnable r;while((r=queue.poll())!=null)r.run();}}''',
'javax/microedition/lcdui/event/SimpleEvent.java': '''package javax.microedition.lcdui.event;public abstract class SimpleEvent implements Runnable {public abstract void process();public void run(){process();}}''',
'javax/microedition/lcdui/Displayable.java': '''package javax.microedition.lcdui;public class Displayable {public android.view.View view;public int clears;public String title;public android.view.View getDisplayableView(){if(view==null)view=new android.widget.LinearLayout(javax.microedition.util.ContextHolder.getActivity());return view;}public void clearDisplayableView(){view=null;clears++;}public void setTitle(String s){title=s;}public Object softBar;protected final java.util.List<Object> commands=new java.util.ArrayList<>();}''',
'javax/microedition/lcdui/commands/ScreenSoftBar.java': '''package javax.microedition.lcdui.commands;public class ScreenSoftBar {public ScreenSoftBar(Object a,Object b,Object c){}public void closeMenu(){}}''',
'javax/microedition/lcdui/Item.java': '''package javax.microedition.lcdui;import android.content.Context;import android.view.View;import android.widget.*;import androidx.appcompat.widget.AppCompatTextView;import javax.microedition.util.ContextHolder;public class Item {Screen owner;public int changes;LinearLayout layout;View contentView;TextView labelView;String label;Runnable msgSetContextMenuListener=()->{};void setLabel(String s){label=s;}boolean hasOwner(){return owner!=null;}void setOwner(Screen s){owner=s;}void postStateChanged(){changes++;if(owner instanceof Form f)f.notifyItemStateChanged(this);}View getItemContentView(){return new View();}void clearItemContentView(){}LinearLayout.LayoutParams getLayoutParams(){return new LinearLayout.LayoutParams(-1,-2);}%GET_ITEM%void clearItemView(){clearItemContentView();layout=null;}boolean contextMenuItemSelected(android.view.MenuItem m){return false;}}'''.replace('%GET_ITEM%',block(item,'View getItemView()')),
'javax/microedition/lcdui/ItemStateListener.java': '''package javax.microedition.lcdui;public interface ItemStateListener {void itemStateChanged(Item item);}''',
'javax/microedition/lcdui/Image.java': 'package javax.microedition.lcdui;public class Image {public android.graphics.Bitmap getBitmap(){return new android.graphics.Bitmap();}}',
'javax/microedition/lcdui/StringItem.java': 'package javax.microedition.lcdui;public class StringItem extends Item {public StringItem(String a,String b){}}',
'javax/microedition/lcdui/ImageItem.java': 'package javax.microedition.lcdui;public class ImageItem extends Item {public static final int LAYOUT_DEFAULT=0;public ImageItem(String a,Image b,int c,Object d){}}',
'javax/microedition/lcdui/Alert.java': 'package javax.microedition.lcdui;public class Alert extends Displayable {void close(){}void setNextDisplayable(Displayable d){}}',
'javax/microedition/util/ContextHolder.java': '''package javax.microedition.util;public class ContextHolder {public static javax.microedition.shell.MicroActivity host;public static javax.microedition.shell.MicroActivity getActivity(){return host;}}''',
})
stubs['android/R.java']='package android;public class R {public static class layout {public static final int simple_list_item_1=1,simple_list_item_single_choice=2,simple_list_item_multiple_choice=3,simple_spinner_item=4,simple_spinner_dropdown_item=5;}public static class style {public static final int TextAppearance_Medium=1;}}'
stubs['androidx/appcompat/widget/AppCompatTextView.java']='package androidx.appcompat.widget;public class AppCompatTextView extends android.widget.TextView {public AppCompatTextView(android.content.Context c){super(c);}}'
stubs['android/os/Build.java']='package android.os;public class Build {public static class VERSION_CODES {public static final int JELLY_BEAN=16;}public static class VERSION {public static int SDK_INT=29;}}'
stubs['android/graphics/drawable/GradientDrawable.java']='package android.graphics.drawable;public class GradientDrawable {public int color,stroke,width,height;public void setColor(int c){color=c;}public void setStroke(int w,int c){stroke=c;}public void setSize(int w,int h){width=w;height=h;}}'
stubs['android/widget/TextView.java']='package android.widget;public class TextView extends android.view.View {public CharSequence content="";public android.graphics.Paint getPaint(){android.graphics.Paint p=new android.graphics.Paint();p.size=textSize;return p;}public int textColor,hintColor,highlightColor,minHeight,minWidth;public int textUnit;public float textSize;public boolean fontPadding=true;public Object cursor;public TextView(android.content.Context c){super(c);}public void setTextAppearance(android.content.Context c,int n){}public void setText(CharSequence s){content=s;}public void setTextColor(int c){textColor=c;}public void setTextSize(int u,float n){textUnit=u;textSize=n;}public void setIncludeFontPadding(boolean b){fontPadding=b;}public void setHintTextColor(int c){hintColor=c;}public void setHighlightColor(int c){highlightColor=c;}public void setMinHeight(int n){minHeight=n;}public void setMinWidth(int n){minWidth=n;}public void setTextCursorDrawable(Object d){cursor=d;}}'
stubs['android/widget/EditText.java'] = module.STUBS['android/widget/EditText.java'].replace('public class EditText {', 'public class EditText extends android.widget.TextView { public boolean systemKeyboard=true;public void setShowSoftInputOnFocus(boolean b){systemKeyboard=b;}public void setGravity(int g){}').replace('public EditText(Context c){}', 'public EditText(Context c){super(c);}') .replace('public void setEnabled(boolean b){ui();enabled=b;}', 'public void setEnabled(boolean b){ui();enabled=b;super.setEnabled(b);}').replace('\n}', '''
public boolean dispatchKeyEvent(android.view.KeyEvent e){if(e.action!=0)return true;int k=e.keyCode;if(k>=7&&k<=16){setText(text.substring(0,selection)+(k-7)+text.substring(selection));setSelection(Math.min(selection+1,text.length()));return true;}if(k==67&&selection>0){int end=selection;setText(text.substring(0,end-1)+text.substring(end));setSelection(end-1);return true;}if(k==21){setSelection(Math.max(0,selection-1));return true;}if(k==22){setSelection(Math.min(text.length(),selection+1));return true;}return k==66;}
}''')
# Screen's actual field type is needed by its real clearDisplayableView method.
stubs['javax/microedition/lcdui/Displayable.java'] = stubs['javax/microedition/lcdui/Displayable.java'].replace('public Object softBar;', 'public javax.microedition.lcdui.commands.ScreenSoftBar softBar;')
stubs['javax/microedition/lcdui/Canvas.java'] = '''package javax.microedition.lcdui;import android.view.*;import javax.microedition.shell.MicroActivity;import javax.microedition.util.ContextHolder;public class Canvas extends Displayable {
 public View innerView;public Surface surface;public boolean visible=true;public int paints,sources,cancels;public void cancelPointerInput(){cancels++;}public void setHostViewportOverride(boolean b){}public void requestSourceFramePresentation(){sources++;}public void repaint(){if(visible)paints++;}public View getDisplayableView(){View v=super.getDisplayableView();innerView=v;return v;}
 %RESUME%
 %INVISIBLE%
}'''.replace('%RESUME%', block(canvas, 'public void resumeHostPresentation()')).replace('%INVISIBLE%', block(canvas, 'void setInvisible()'))
stubs['javax/microedition/lcdui/Display.java'] = '''package javax.microedition.lcdui;import javax.microedition.util.ContextHolder;public class Display {private Displayable current;public static void postEvent(Runnable r){ViewHandler.postEvent(r);}void showAlert(){}%SET%}'''.replace('%SET%', block(display, 'public void setCurrent(Displayable displayable)'))
stubs['javax/microedition/shell/MicroActivity.java'] = '''package javax.microedition.shell;import android.view.*;import android.os.SystemClock;import android.widget.*;import android.view.inputmethod.InputMethodManager;import javax.microedition.lcdui.*;import java.util.concurrent.atomic.AtomicLong;
public class MicroActivity extends android.content.Context {
 public boolean inlineHost=true,inlineActive=true;public volatile Displayable current;public Displayable inlinePresented;public FrameLayout inlineContainer=new FrameLayout();private EditText inlineHostKeyboardEditor;public OverlayView inlineOverlay;long inlineInputFocusEpoch;final AtomicLong inlinePresentationGeneration=new AtomicLong();final java.util.Set<Canvas> retainedInlineCanvases=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());InputMethodManager inputMethodManager;public int changes,notifications,hides;public boolean nativeInput;public int bg=0xfff4f4f4,fg=0xff202020,accent=0xff3f51b5;public Displayable getCurrent(){return current;}
 public static class OverlayView extends View {void setHostLcdColorEnabled(boolean b){}}
 void runOnUiThread(Runnable r){r.run();}void hideSoftInput(){hides++;}void onInlineInputVisibilityChanged(boolean b){nativeInput=b;notifications++;}void onInlineDisplayableChanged(Displayable p,Displayable n,View v){changes++;}class SetCurrentEvent implements Runnable {SetCurrentEvent(Displayable a,Displayable b){}public void run(){}}
 %MICRO%
 public void clear(){clearInlineViews();}
}'''.replace('%MICRO%', micro_methods.replace('return 0xfff4f4f4;', 'return bg;').replace('return 0xff202020;', 'return fg;').replace('return 0xff3f51b5;', 'return accent;'))
stubs['javax/microedition/lcdui/NativeInputRegression.java'] = r'''package javax.microedition.lcdui;
import android.view.*;import android.widget.*;import android.view.inputmethod.InputMethodManager;import javax.microedition.shell.MicroActivity;import javax.microedition.util.ContextHolder;
public class NativeInputRegression {
 static int checks;static void check(boolean b,String m){checks++;if(!b)throw new AssertionError(m);}static void key(MicroActivity h,int code){check(h.dispatchInlineTextInputKey(code,true),"native down handled");check(h.dispatchInlineTextInputKey(code,false),"native up handled");}
 public static void main(String[] args){
  android.os.Looper.getMainLooper();MicroActivity paletteHost=new MicroActivity();int[][] palettes={{0xffdcd8ef,0xff30263e,0xffe8e4f6},{0xffe8e9eb,0xff222932,0xffd5d8de},{0xffedede6,0xff222932,0xffd5d9d3}};for(int[] palette:palettes){EditText sample=new EditText(paletteHost);new javax.microedition.shell.InlineScreenStyle(palette[0],palette[1],palette[2],240).applyScreen(sample);check(((android.graphics.drawable.GradientDrawable)sample.cursor).color==palette[1],"QD silver and Leather White cursors use contrasting foreground");}EditText saturated=new EditText(paletteHost);new javax.microedition.shell.InlineScreenStyle(0xff0754a5,0xffffffff,0xffb6ebdb,240).applyScreen(saturated);check(((android.graphics.drawable.GradientDrawable)saturated.cursor).color==0xffb6ebdb,"high contrast accent remains the native cursor color");MicroActivity unstarted=new MicroActivity();unstarted.inlineContainer=null;unstarted.refreshInlineScreenStyle();check(unstarted.current==null,"theme refresh safe before a MIDlet starts");MicroActivity h=new MicroActivity();ContextHolder.host=h;Display d=new Display();Canvas c=new Canvas();d.setCurrent(c);ViewHandler.drain();View original=c.view;c.surface=new Surface();int attached=original.attaches,restores=original.focusRequests;
  TextBox box=new TextBox("Login","name",12,TextField.ANY);d.setCurrent(box);ViewHandler.drain();EditText editor=h.getInlineTextInputEditor();check(h.nativeInput&&editor!=null&&editor.systemKeyboard,"native TextBox/IME available");check(original.detaches==1&&c.clears==0,"real screen transition detaches once and preserves Canvas owner");check(box.getDisplayableView().backgroundColor==h.bg&&editor.textColor==h.fg,"opaque Screen and editor share explicit contrasting palette");check(editor.textUnit==android.util.TypedValue.COMPLEX_UNIT_PX&&editor.textSize==13f&&editor.padding==4&&editor.minimumHeight==24&&!editor.fontPadding,"240px LCD uses compact pixel font and geometry");check(editor.hintColor!=0&&editor.highlightColor!=0&&editor.cursor!=null,"hint selection and API29 cursor styled");h.inlineContainer.width=480;box.getDisplayableView().layoutWidth(480);check(editor.textSize==26f&&editor.padding==8&&editor.minimumHeight==48,"layout resize scales once from LCD width, independent of device sp density");h.inlineContainer.width=0;h.bg=0xffcccccc;h.refreshInlineScreenStyle();check(editor.textColor==h.fg&&box.getDisplayableView().backgroundColor!=h.bg,"zero-width theme refresh safely defers styling");h.inlineContainer.width=480;h.bg=0xff282036;h.fg=0xfff4efff;h.accent=0xffbea3ef;h.refreshInlineScreenStyle();check(editor.textColor==h.fg&&box.getDisplayableView().backgroundColor==h.bg,"live dark theme refresh keeps readable native Screen");editor.setSelection(4);h.refreshInlineScreenStyle();check(editor.getSelectionEnd()==4&&box.getString().equals("name"),"styling preserves text selection");key(h,8);check(box.getString().equals("name1"),"handset digit edits actual MIDP text");key(h,21);key(h,67);check(box.getString().equals("nam1"),"handset caret and delete edit original");int focus=editor.focusRequests,notifications=h.notifications,changes=h.changes;h.resumeInlinePresentationAfterInput();check(h.getInlineTextInputEditor()==editor&&editor.focusRequests==focus,"overlay return preserves same editor/caret without refocus");check(InputMethodManager.INSTANCE.opens==0,"screen focus never forces another editor or IME request");check(h.requestInlineTextInput()&&InputMethodManager.INSTANCE.target==editor,"explicit input uses real native InputConnection");
  d.setCurrent(c);ViewHandler.drain();check(h.getInlineTextInputEditor()==null&&!h.nativeInput,"Canvas closes native input lifecycle");check(c.view==original&&c.clears==0&&original.attaches==attached+1,"Canvas owner reused after TextBox");check(c.visible&&original.hasFocus(),"Canvas repaint gate and focus restored");check(original.backgroundColor==0,"native Screen palette does not paint over Canvas");check(!h.isInlineTextInputActive(editor),"detached editor denied");check(!h.requestInlineTextInput()&&!h.dispatchInlineTextInputKey(8,true),"Canvas cannot be edited as native text");
  d.setCurrent(box);ViewHandler.drain();editor=h.getInlineTextInputEditor();check(box.getString().equals("nam1")&&editor.getSelectionEnd()==3,"TextBox text and caret survive native view recreation");
  Form form=new Form("Profile");d.setCurrent(form);ViewHandler.drain();check(h.nativeInput&&h.getInlineTextInputEditor()==null,"empty Form allows dynamically appended native editor");TextField first=new TextField("first","one",10,TextField.ANY),second=new TextField("second","two",10,TextField.PASSWORD);form.append(first);form.append(second);ViewHandler.drain();EditText a=(EditText)first.getItemContentView(),b=(EditText)second.getItemContentView();check(((TextView)((ViewGroup)second.getItemView()).getChildAt(0)).textColor==h.fg,"production Item wrapper themes dynamically appended label");int darkBg=h.bg,darkFg=h.fg;h.bg=0xffeeeeee;h.fg=0xff222222;h.refreshInlineScreenStyle();check(second.getItemView().backgroundColor==0&&((TextView)((ViewGroup)second.getItemView()).getChildAt(0)).textColor==h.fg&&form.getDisplayableView().backgroundColor==h.bg&&((android.graphics.drawable.GradientDrawable)b.background).color==h.bg,"actual Form Item wrapper stays transparent during dark-to-light theme refresh");h.bg=darkBg;h.fg=darkFg;h.refreshInlineScreenStyle();check(second.getItemView().backgroundColor==0&&((TextView)((ViewGroup)second.getItemView()).getChildAt(0)).textColor==h.fg&&form.getDisplayableView().backgroundColor==h.bg,"actual Form Item inherits refreshed root background on light-to-dark change");b.requestFocus();check(h.getInlineTextInputEditor()==b,"focused field wins over first Form field");check(b.transform!=null&&b.systemKeyboard,"password remains native and masked");check(b.textColor==h.fg&&b.textSize==26f,"dynamically appended Form editors inherit palette and LCD pixels");TextView label=new TextView(h),command=new TextView(h);LinearLayout nested=new LinearLayout(h);nested.addView(label);nested.addView(command);((ViewGroup)form.getDisplayableView()).addView(nested);h.refreshInlineScreenStyle();check(label.textColor==h.fg&&command.textColor==h.fg&&label.textSize==26f&&command.textUnit==android.util.TypedValue.COMPLEX_UNIT_PX,"nested label and command TextViews inherit readable compact LCD style");ScrollView scroll=(ScrollView)((ViewGroup)form.getDisplayableView()).getChildAt(0);check(scroll.getChildAt(0).padding==8,"Form content padding uses LCD pixels rather than device density");Object mask=b.transform;int passwordType=b.type;b.setSelection(2);h.refreshInlineScreenStyle();check(b.type==passwordType,"theme refresh preserves native password inputType");check(b.transform==mask&&b.getSelectionEnd()==2,"theme refresh preserves password mask and caret");android.os.Build.VERSION.SDK_INT=23;h.refreshInlineScreenStyle();check(b.textColor==h.fg&&b.transform==mask,"API23 theme path keeps visible native password input");android.os.Build.VERSION.SDK_INT=29;int[] callbacks={0};form.setItemStateListener(i->callbacks[0]++);b.setSelection(3);key(h,9);ViewHandler.drain();check(second.getString().equals("two2")&&first.getString().equals("one"),"only focused Form field edited");check(callbacks[0]==1,"user edit reports ItemState once");second.setString("saved");ViewHandler.drain();check(callbacks[0]==1,"MIDlet programmatic update emits no user event");
  d.setCurrent(c);ViewHandler.drain();int detaches=original.detaches;changes=h.changes;attached=original.attaches;restores=original.focusRequests;d.setCurrent(box);d.setCurrent(c);check(!c.visible,"actual Display.setCurrent temporarily closes repaint gate");ViewHandler.drain();check(c.visible&&c.view==original,"coalesced Canvas return restores repaint gate");check(original.detaches==detaches&&original.attaches==attached,"coalesced switch never destroys Canvas Surface");check(h.changes==changes&&original.focusRequests==restores,"same presented screen does not notify or refocus");
  Canvas other=new Canvas();d.setCurrent(other);ViewHandler.drain();int before=c.sources;c.resumeHostPresentation();check(c.sources==before,"stale Canvas restore ignored");d.setCurrent(form);check(h.getInlineTextInputEditor()==null,"unpresented current screen cannot accept stale native edits");ViewHandler.drain();check(h.getInlineTextInputEditor()!=null,"Form recreated with real field model");h.clear();check(!h.nativeInput&&h.current==null&&c.clears==1&&other.clears==1,"exit clears all retained Canvas owners and native IME state");check(h.hides>0,"return to Canvas hides native IME");
  checks+=AdapterStyleRegression.run();checks+=CompletionRegression.run();System.out.println("Native upstream editor regression passed: "+checks+" checks (host doubles, no device/EGL)");
 }
}'''
adapter_spec=importlib.util.spec_from_file_location("adapter_fixtures",Path(__file__).with_name("inline_adapter_test_fixtures.py"))
adapter_fixtures=importlib.util.module_from_spec(adapter_spec)
adapter_spec.loader.exec_module(adapter_fixtures)
stubs.update(adapter_fixtures.STUBS)
completion_spec=importlib.util.spec_from_file_location("completion_fixtures",Path(__file__).with_name("inline_completion_test_fixtures.py"))
completion_fixtures=importlib.util.module_from_spec(completion_spec)
completion_spec.loader.exec_module(completion_fixtures)
completion_fixtures.install(stubs,micro,(JAVA / 'javax/microedition/lcdui/Displayable.java').read_text(),block)
form_spec=importlib.util.spec_from_file_location("form_lifecycle_fixtures",Path(__file__).with_name("inline_form_lifecycle_test_fixtures.py"))
form_fixtures=importlib.util.module_from_spec(form_spec)
form_spec.loader.exec_module(form_fixtures)
form_fixtures.install(stubs)
with tempfile.TemporaryDirectory(prefix='jlmod-native-input-') as temporary:
    tmp = Path(temporary)
    paths = []
    for name, value in stubs.items():
        path = tmp / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(value)
        paths.append(str(path))
    paths.append(str(JAVA / 'javax/microedition/shell/InlineScreenStyle.java'))
    paths += [str(JAVA / 'javax/microedition/lcdui/list' / (name + '.java')) for name in adapter_fixtures.SOURCES]
    paths += [str(JAVA / 'javax/microedition/lcdui' / (name + '.java')) for name in ('TextFieldImpl', 'TextField', 'TextBox', 'Form', 'Screen') + completion_fixtures.SOURCES + form_fixtures.SOURCES]
    paths += [str(JAVA / 'javax/microedition/lcdui/commands' / (name + '.java')) for name in completion_fixtures.COMMAND_SOURCES]
    subprocess.run([str(JDK / 'bin/javac'), '-d', str(tmp / 'classes')] + paths, check=True)
    java = [str(JDK / 'bin/java'), '-cp', str(tmp / 'classes'), 'javax.microedition.lcdui.NativeInputRegression']
    subprocess.run(java, check=True, timeout=10)
    if args.verify_style_mutants:
        adapter_source = JAVA / 'javax/microedition/lcdui/list/CompoundAdapter.java'
        adapter_original = adapter_source.read_text()
        micro_original = stubs['javax/microedition/shell/MicroActivity.java']
        item_hook = block(micro_original, 'public final void prepareInlineScreenView(View view)')
        variants = [
            ('missing adapter bind style', 'CompoundAdapter.java', adapter_original.replace('ContextHolder.getActivity().prepareInlineAdapterView(textview);', ''), 'actual List bind applies theme'),
            ('opaque Form Item wrapper', 'MicroActivity.java', micro_original.replace(item_hook, item_hook.replace('applyContent(view)', 'applyScreen(view)')), 'actual Form Item wrapper stays transparent'),
        ]
        for label, filename, source, expected in variants:
            mutant = tmp / 'mutants' / filename
            mutant.parent.mkdir(exist_ok=True)
            mutant.write_text(source)
            subprocess.run([str(JDK / 'bin/javac'), '-cp', str(tmp / 'classes'), '-d', str(tmp / 'classes'), str(mutant)], check=True)
            result = subprocess.run(java, capture_output=True, text=True, timeout=10)
            assert result.returncode != 0 and expected in result.stderr, (label, result.stdout, result.stderr)
            print('Style regression mutant rejected as expected: ' + label)
            original = adapter_source if filename == 'CompoundAdapter.java' else tmp / 'javax/microedition/shell/MicroActivity.java'
            subprocess.run([str(JDK / 'bin/javac'), '-cp', str(tmp / 'classes'), '-d', str(tmp / 'classes'), str(original)], check=True)
    if args.verify_form_mutants:
        form_source = JAVA / 'javax/microedition/lcdui/Form.java'
        item_source = JAVA / 'javax/microedition/lcdui/Item.java'
        form_original, item_original = form_source.read_text(), item_source.read_text()
        stale_append = form_original.replace('ViewHandler.postEvent(this::syncItemViews);\n\t\treturn index;', 'ViewHandler.postEvent(() -> { if (layout != null) layout.addView(item.getItemView()); });\n\t\treturn index;')
        stale_owner = item_original.replace('if (layout == null || viewOwner != Item.this.owner) clearItemView();', 'clearItemView();')
        stale_direct_content = item_original.replace('if (layout == null || viewOwner != Item.this.owner) clearItemView();', 'if (layout != null && viewOwner != Item.this.owner) clearItemView();')
        assert stale_append != form_original and stale_owner != item_original and stale_direct_content != item_original
        for label, original, source, expected in (
            ('stale incremental Form append', form_source, stale_append, 'already attached'),
            ('unconditional queued Item invalidation', item_source, stale_owner, 'pending ownership clear cannot discard a newly rebuilt editor'),
            ('lost wrapperless Item invalidation', item_source, stale_direct_content, 'wrapperless Item ownership changes still clear content'),
        ):
            mutant = tmp / 'form-mutants' / original.name
            mutant.parent.mkdir(exist_ok=True)
            mutant.write_text(source)
            subprocess.run([str(JDK / 'bin/javac'), '-cp', str(tmp / 'classes'), '-d', str(tmp / 'classes'), str(mutant)], check=True)
            result = subprocess.run(java, capture_output=True, text=True, timeout=10)
            assert result.returncode != 0 and expected in result.stderr, (label, result.stdout, result.stderr)
            print('Form lifecycle mutant rejected as expected: ' + label)
            subprocess.run([str(JDK / 'bin/javac'), '-cp', str(tmp / 'classes'), '-d', str(tmp / 'classes'), str(original)], check=True)
