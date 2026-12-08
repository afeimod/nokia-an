"""Shared extraction/compiler and observable Android boundaries for input contract tests.

Only Android/services are doubles. Overlay, form snapshot, completion, IME policy and
runtime restoration methods are copied from the current production source verbatim.
"""
from pathlib import Path
import os
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / 'app/src/main/java/com/nokia/ultra/MainActivity.java').read_text()


def block(source, signature):
    masked = re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'',
                    lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), source)
    start = masked.index(signature)
    opening = masked.index('{', start)
    depth = 0
    for end in range(opening, len(masked)):
        depth += (masked[end] == '{') - (masked[end] == '}')
        if not depth:
            return source[start:end + 1]
    raise AssertionError(signature)


def production(signature):
    return block(SOURCE, signature)


def run_java(java, extra_files=None, prefix='nokia-host-input-'):
    jdk = Path(os.environ.get('NOKIA_TEST_JAVA_HOME') or os.environ.get(
        'JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
    with tempfile.TemporaryDirectory(prefix=prefix) as tmp:
        base = Path(tmp)
        sources = {
            'javax/microedition/lcdui/Displayable.java': 'package javax.microedition.lcdui;public class Displayable {}',
            'javax/microedition/lcdui/Canvas.java': 'package javax.microedition.lcdui;public class Canvas extends Displayable {}',
            'Test.java': java, **(extra_files or {})}
        paths = []
        for name, contents in sources.items():
            path = base / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(contents)
            paths.append(str(path))
        subprocess.run([str(jdk / 'bin/javac'), '-d', str(base / 'classes'), *paths], check=True)
        subprocess.run([str(jdk / 'bin/java'), '-cp', str(base / 'classes'), 'Test'], check=True, timeout=10)


BOUNDARIES = r'''
import java.util.*;
class android {
 static class view {static class InputDevice {static final int SOURCE_JOYSTICK=0x01000010;}}
 static class text {
  static class InputType {static final int TYPE_CLASS_PHONE=3,TYPE_CLASS_TEXT=1,TYPE_CLASS_NUMBER=2,TYPE_MASK_CLASS=15,TYPE_TEXT_FLAG_MULTI_LINE=65536,TYPE_TEXT_VARIATION_PASSWORD=128;}
  static class method {static class PasswordTransformationMethod {static Object getInstance(){return new Object();}}}
 }
}
class TypedValue {static final int COMPLEX_UNIT_PX=0;}
class ThemeTypography {static Object load(Object context,String name){return new Object();}}
// Palette behavior is exercised by test-text-input-colors.py; this boundary tracks input lifecycle.
class TtpodSettings {static void styleInput(EditText editor){}}
class Gravity {static final int CENTER=1,TOP=2,LEFT=4,BOTTOM=8;}
class OfflinePinyinEngine {}
class InputFilter {static class LengthFilter extends InputFilter {final int max;LengthFilter(int max){this.max=max;}}}
class View {
 static final int VISIBLE=0,GONE=8;
 interface Click {void run(View v);} interface Focus {void run(View v,boolean focus);}
 Object tag;ViewGroup parent;boolean focused,selected,attached=true;int visibility=VISIBLE,invalidates,focuses;Click click;Focus focus;
 void setTag(Object v){tag=v;}void setOnClickListener(Click v){click=v;}void setOnFocusChangeListener(Focus v){focus=v;}
 void setFocusable(boolean v){}void setFocusableInTouchMode(boolean v){}void setClickable(boolean v){}void setBackgroundColor(int v){}void setPadding(int a,int b,int c,int d){}void setBackground(Object v){}
 void setVisibility(int v){visibility=v;}void requestFocus(){focused=true;focuses++;if(focus!=null)focus.run(this,true);}void requestFocusFromTouch(){requestFocus();}
 void invalidate(){invalidates++;}boolean isAttachedToWindow(){return attached&&(parent==null||parent.isAttachedToWindow());}boolean isSelected(){return selected;}
 void performClick(){if(click!=null)click.run(this);}
}
class ViewGroup extends View {
 static final int FOCUS_AFTER_DESCENDANTS=1,FOCUS_BLOCK_DESCENDANTS=2;int focusability;Runnable onRemove;
 final ArrayList<View> children=new ArrayList<>();
 void setDescendantFocusability(int v){focusability=v;}
 void addView(View v,Object p){if(v.parent!=null)throw new AssertionError("view already attached");children.add(v);v.parent=this;v.attached=true;}
 void removeView(View v){if(children.remove(v)){v.parent=null;v.attached=false;if(onRemove!=null)onRemove.run();}}
 int getChildCount(){return children.size();}View getChildAt(int i){return children.get(i);}
}
class FrameLayout extends ViewGroup {
 FrameLayout(Object context){}
 static class LayoutParams {int bottomMargin;LayoutParams(int a,int b){}LayoutParams(int a,int b,int c){}}
}
class LinearLayout extends ViewGroup {
 LinearLayout(Object context){}
 static class LayoutParams {int bottomMargin;LayoutParams(int a,int b){}}
}
class ScrollView extends FrameLayout {
 ScrollView(Object context){super(context);}void setFillViewport(boolean v){}
 static class LayoutParams {LayoutParams(int a,int b){}}
}
class TextView extends View {final String text;TextView(String text){this.text=text;}}
class Button extends TextView {Button(String text,Runnable action){super(text);setOnClickListener(v->action.run());}}
class EditText extends View {
 String text="";int selection,inputType,textSizeUnit,textSize,gravity;boolean showSoft=true;InputFilter[] filters={};Object transformation;
 EditText(Object context){}
 void setTextSize(int a,int b){textSizeUnit=a;textSize=b;}void setGravity(int v){gravity=v;}void setTypeface(Object v){}void setTextColor(int v){}void setHintTextColor(int v){}void setHint(String v){}void setSingleLine(boolean v){}void setSelectAllOnFocus(boolean v){}void setLongClickable(boolean v){}void setCustomSelectionActionModeCallback(Object v){}void setCustomInsertionActionModeCallback(Object v){}
 void setShowSoftInputOnFocus(boolean v){showSoft=v;}void setInputType(int v){inputType=v;}int getInputType(){return inputType;}void setTransformationMethod(Object v){transformation=v;}
 void setFilters(InputFilter[] v){filters=v;setText(text);}
 void setText(CharSequence value){text=value==null?"":value.toString();for(InputFilter f:filters)if(f instanceof InputFilter.LengthFilter)text=text.substring(0,Math.min(text.length(),((InputFilter.LengthFilter)f).max));selection=Math.min(selection,text.length());}
 String getText(){return text;}int length(){return text.length();}int getSelectionEnd(){return selection;}void setSelection(int v){selection=v;}
}
class InputMethodManager {
 static final int SHOW_IMPLICIT=1;int shows,hides;EditText target;
 void showSoftInput(EditText editor,int flags){shows++;target=editor;}
}
class WindowManager {static class LayoutParams {
 static final int FLAG_ALT_FOCUSABLE_IM=0x20000,SOFT_INPUT_ADJUST_PAN=0x20,SOFT_INPUT_ADJUST_NOTHING=0x30,SOFT_INPUT_STATE_ALWAYS_HIDDEN=3;
}}
class Window {
 int flags=WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM,softInputMode;
 void clearFlags(int mask){flags&=~mask;}void addFlags(int mask){flags|=mask;}void setSoftInputMode(int value){softInputMode=value;}
}
class MrpGameView {int pauses,resumes;final ArrayList<String> replies=new ArrayList<>();void onHostPause(){pauses++;}void onHostResume(){resumes++;}void replyDialog(boolean accepted,String text){replies.add(accepted+":"+text);}}
class SisPresentationView extends View {int redraws;void requestPresentationRedraw(){redraws++;}}
class Queue {
 boolean shutdown;final ArrayDeque<Runnable> queued=new ArrayDeque<>();
 boolean isShutdown(){return shutdown;}void execute(Runnable r){queued.add(r);}void post(Runnable r){queued.add(r);}
 void drain(){int budget=1000;while(!queued.isEmpty()){if(--budget==0)throw new AssertionError("unbounded queue");queued.remove().run();}}
}
class MainActivity {
 static final String INPUT_METHOD_SERVICE="input";
 FrameLayout overlay,lcd=new FrameLayout(this),nativeInputOverlay,guestServiceInputWindow;
 EditText editing,inlineEditor;LinearLayout page=new LinearLayout(this),keyboard;
 Runnable keyboardComplete,overlayCancel,overlaySubmit,overlayMenuBack;View overlayLastFocus,formSelection;
 InputOverlayFormState inputOverlayFormState;OfflinePinyinEngine pinyin;MrpGameView mrpGame,brickGame;SisPresentationView nativeTexture;
 final ArrayList<EditText> formFields=new ArrayList<>();final ArrayList<View> choices=new ArrayList<>();
 final Queue handler=new Queue(),worker=new Queue();final Window window=new Window();final InputMethodManager imm=new InputMethodManager();
 int pageEpoch,index,top,bottom,fg,ink,accent,releaseRuntime,releaseMrp,keyboards,hiddenKeyboards,inlineResumes,attaches,renders;
 long lastTap,nativeInputRequestId,nativeSessionGeneration=1;String inputMode="abc",lastDigit="",themeFont="",javaTaskId="java",nativeTaskId="sis",activeTaskId="sis";
 boolean calculatorKeyboard,uppercase,taskSwitcherOpen,powered=true,resumed=true,ready=true,javaRunning,nativeRunning;
 final Object blockTextMenu=new Object();
 LinearLayout vertical(){return new LinearLayout(this);}Object gradient(int a,int b){return new Object();}Object themeBackground(){return new Object();}TextView label(String s,int size,int color){return new TextView(s);}
 int lcdContentHeight(){return 320;}void releaseRuntimeInput(){releaseRuntime++;}void releaseMrpInput(){releaseMrp++;}
 void addKeyboardButton(LinearLayout card,String text,Runnable action){card.addView(new Button(text,action),new LinearLayout.LayoutParams(-1,-1));}
 void innerKeyboard(LinearLayout card,EditText field,boolean calc){keyboards++;editing=field;keyboard=vertical();card.addView(keyboard,new LinearLayout.LayoutParams(-1,-1));}
 void selectFormControl(View v){formSelection=v;}void hideSystemKeyboard(){hiddenKeyboards++;imm.hides++;}void renderKeyboard(boolean calc){renders++;}
 boolean readyToSubmitText(){return ready;}Window getWindow(){return window;}Object getSystemService(String service){return imm;}
 javax.microedition.lcdui.Displayable inlineCurrent;
 javax.microedition.lcdui.Displayable getCurrent(){return inlineCurrent;}
 EditText getInlineTextInputEditor(){return inlineEditor;}void resumeInlinePresentationAfterInput(){inlineResumes++;}void attachNativeSurface(){attaches++;}
 %METHODS%
 void open(String text,TextResult result,Runnable cancel){guestInputOverlay("Guest",text,result,cancel,value->{});}
 void configured(String text,TextResult result,Runnable cancel,InputConfiguration config){guestInputOverlay("Guest",text,result,cancel,config);}
 void openHost(String text,TextResult result,Runnable cancel){inputOverlay("Host",text,result,cancel,value->{});}
 EditText editor(){if(formFields.size()!=1)throw new AssertionError("expected one active editor: "+formFields.size());return formFields.get(0);}
 Button button(String label){Button result=find(overlay,label);if(result==null)throw new AssertionError("missing button "+label);return result;}
 static Button find(View node,String label){if(node==null||node.visibility!=View.VISIBLE)return null;if(node instanceof Button&&((Button)node).text.equals(label))return (Button)node;if(node instanceof ViewGroup)for(View child:((ViewGroup)node).children){Button found=find(child,label);if(found!=null)return found;}return null;}
 static int editorCount(View node){int count=node instanceof EditText?1:0;if(node instanceof ViewGroup)for(View child:((ViewGroup)node).children)count+=editorCount(child);return count;}
}
'''


def host_source(extra_methods=''):
    methods = '\n'.join(production(signature) for signature in (
        'private void guestInputOverlay(String heading, String initial, TextResult save, Runnable cancel,',
        'private void inputOverlay(String heading, String initial, TextResult save, Runnable cancel,',
        'private final class InputOverlayFormState',
        'private void dismissOverlay()',
        'private void restoreRuntimePresentationAfterOverlay()',
        'private void setGuestEditorImeEnabled(boolean enabled)',
        'private boolean isJavaNativeScreen()',
        'protected void onInlineInputVisibilityChanged(boolean visible)',
        'private EditText field(',
        'interface TextResult',
        'interface InputConfiguration',
    ))
    # Widen visibility for test calls only. Production bodies stay unchanged.
    methods = methods.replace('private void dismissOverlay()', 'void dismissOverlay()').replace(
        'private void restoreRuntimePresentationAfterOverlay()', 'void restoreRuntimePresentationAfterOverlay()')
    return BOUNDARIES.replace('%METHODS%', methods + '\n' + extra_methods)
