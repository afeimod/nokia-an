#!/usr/bin/env python3
"""Execute real inline editor methods and TextFieldImpl against Android boundaries.

Focus and key dispatch use the native guest EditText. This is a JVM behavior test,
not a claim about Android's real InputConnection, IME or compositor.
"""
from pathlib import Path
import os
import subprocess
import tempfile
from host_input_test_support import ROOT, block

activity = (ROOT / 'runtime/jlmod/src/java/javax/microedition/shell/MicroActivity.java').read_text()
methods = '\n'.join(block(activity, signature) for signature in (
    'private void setInlineCurrent(Displayable previous, Displayable next)',
    'public final boolean isInlineTextInputActive(EditText editor)',
    'public final void prepareInlineTextInput(EditText editor)',
    'public final EditText getInlineTextInputEditor()',
    'public final boolean requestInlineTextInput()',
    'public final boolean requestInlineTextInput(EditText editor)',
    'public final void dismissInlineHostTextInput()',
    'protected boolean isInlineHostKeyboardEnabled()',
    'protected boolean onInlineHostTextInputRequested(EditText editor)',
    'protected void onInlineHostTextInputClosed(EditText editor)',
    'public final boolean finishInlineTextInput()',
    'public final boolean dispatchInlineScreenCommand(Displayable screen, Command command)',
    'private boolean dispatchInlineScreenActionKey(int code, boolean down)',
    'public final boolean dispatchInlineTextInputKey(int androidKeyCode, boolean down)',
    'public final void resumeInlinePresentationAfterInput()',
    'private EditText findInlineEditor(View view)',
))
files = {
'android/view/ViewParent.java': 'package android.view;public interface ViewParent {}',
'android/view/KeyEvent.java': '''package android.view;
public class KeyEvent {
 public static final int KEYCODE_SOFT_LEFT=1,KEYCODE_SOFT_RIGHT=2,KEYCODE_DPAD_CENTER=23,KEYCODE_DPAD_LEFT=21,KEYCODE_DPAD_RIGHT=22,KEYCODE_ENTER=66,KEYCODE_NUMPAD_ENTER=160,KEYCODE_DEL=67,KEYCODE_0=7,ACTION_DOWN=0,ACTION_UP=1;
 public final int action,code;public KeyEvent(long a,long b,int action,int code,int repeat){this.action=action;this.code=code;}
}''',
'android/os/SystemClock.java': 'package android.os;public class SystemClock {public static long uptimeMillis(){return 1;}}',
'android/view/View.java': '''package android.view;
public class View implements ViewParent {
 public interface OnClickListener {void onClick(View v);}public interface OnKeyListener {boolean onKey(View v,int code,KeyEvent event);}public interface OnFocusChangeListener {void onFocusChange(View v,boolean focused);}
 public interface OnLayoutChangeListener {void onLayoutChange(View v,int l,int t,int r,int b,int oldL,int oldT,int oldR,int oldB);}
 public final java.util.List<OnLayoutChangeListener> layouts=new java.util.ArrayList<>();
 public void addOnLayoutChangeListener(OnLayoutChangeListener listener){layouts.add(listener);}
 public void changeWidth(int oldWidth,int width){for(OnLayoutChangeListener listener:layouts)listener.onLayoutChange(this,0,0,width,100,0,0,oldWidth,100);}
 public static View focusedView;public ViewParent parent;public boolean enabled=true,focused;public int focuses,invalidates,attaches,detaches;public OnClickListener click;public OnKeyListener key;public OnFocusChangeListener focus;
 public ViewParent getParent(){return parent;}public boolean isEnabled(){return enabled;}public void setEnabled(boolean v){enabled=v;}
 public void setOnClickListener(OnClickListener v){click=v;}public void setOnKeyListener(OnKeyListener v){key=v;}public void setOnFocusChangeListener(OnFocusChangeListener v){focus=v;}
 public void setFocusableInTouchMode(boolean v){}
 public void requestFocus(){if(focusedView!=null)focusedView.focused=false;focusedView=this;focuses++;focused=true;if(focus!=null)focus.onFocusChange(this,true);}
 public boolean hasFocus(){return focused;}public void invalidate(){invalidates++;}public void bringToFront(){}
 public boolean performClick(){if(click!=null)click.onClick(this);return click!=null;}public boolean dispatchKeyEvent(KeyEvent event){return key!=null&&key.onKey(this,event.code,event);}
}''',
'android/view/ViewGroup.java': '''package android.view;
public class ViewGroup extends View {
 final java.util.List<View> children=new java.util.ArrayList<>();
 public int getChildCount(){return children.size();}public View getChildAt(int i){return children.get(i);}
 public void addView(View v){addView(v,children.size(),null);}public void addView(View v,int i,Object p){if(v.parent!=null)throw new AssertionError("view already attached");children.add(i,v);v.parent=this;v.attaches++;}
 public void removeViewAt(int i){View v=children.remove(i);v.parent=null;v.detaches++;}
 public boolean hasFocus(){if(super.hasFocus())return true;for(View v:children)if(v.hasFocus())return true;return false;}
 public boolean dispatchKeyEvent(KeyEvent e){for(View v:children)if(v.hasFocus()&&v.dispatchKeyEvent(e))return true;return false;}
}''',
'android/widget/FrameLayout.java': 'package android.widget;public class FrameLayout extends android.view.ViewGroup {public static class LayoutParams {public LayoutParams(int w,int h){}}}',
'android/content/Context.java': 'package android.content;public class Context {}',
'android/view/inputmethod/EditorInfo.java': 'package android.view.inputmethod;public class EditorInfo {public static final int IME_ACTION_DONE=6,IME_FLAG_NO_EXTRACT_UI=268435456,IME_FLAG_NO_FULLSCREEN=33554432;}',
'android/view/inputmethod/InputMethodManager.java': '''package android.view.inputmethod;public class InputMethodManager {
 public static final int SHOW_IMPLICIT=1;public int shows;public android.widget.EditText target;
 public void showSoftInput(android.widget.EditText e,int flags){shows++;target=e;}
}''',
'android/text/Editable.java': '''package android.text;public class Editable implements CharSequence {
 final String text;public Editable(String s){text=s;}public int length(){return text.length();}public char charAt(int i){return text.charAt(i);}public CharSequence subSequence(int a,int b){return text.subSequence(a,b);}public String toString(){return text;}
}''',
'android/text/TextWatcher.java': 'package android.text;public interface TextWatcher {void beforeTextChanged(CharSequence s,int a,int b,int c);void onTextChanged(CharSequence s,int a,int b,int c);void afterTextChanged(Editable e);}',
'android/text/InputFilter.java': 'package android.text;public interface InputFilter {public static class LengthFilter implements InputFilter {public final int max;public LengthFilter(int max){this.max=max;}}}',
'android/text/InputType.java': '''package android.text;public class InputType {
 public static final int TYPE_CLASS_NUMBER=1,TYPE_CLASS_PHONE=2,TYPE_CLASS_TEXT=3,TYPE_NUMBER_FLAG_DECIMAL=4,TYPE_NUMBER_FLAG_SIGNED=8,TYPE_TEXT_FLAG_CAP_SENTENCES=16,TYPE_TEXT_FLAG_CAP_WORDS=32,TYPE_TEXT_FLAG_NO_SUGGESTIONS=64,TYPE_TEXT_VARIATION_EMAIL_ADDRESS=128,TYPE_TEXT_VARIATION_URI=256,TYPE_NUMBER_VARIATION_PASSWORD=512,TYPE_TEXT_VARIATION_PASSWORD=1024;
}''',
'android/text/method/PasswordTransformationMethod.java': 'package android.text.method;public class PasswordTransformationMethod {public static PasswordTransformationMethod getInstance(){return new PasswordTransformationMethod();}}',
'android/widget/EditText.java': '''package android.widget;
import android.text.*;import android.view.KeyEvent;
public class EditText extends android.view.View {
 public boolean showSoftInputOnFocus=true;public int selection,inputType,keys,imeOptions,compositions;public Object transformation;Editable text=new Editable("");InputFilter[] filters={};final java.util.List<TextWatcher> watchers=new java.util.ArrayList<>();
 public interface OnEditorActionListener {boolean onEditorAction(EditText view,int action,KeyEvent event);}public OnEditorActionListener actionListener;
 public void setImeOptions(int value){imeOptions=value;}public void setOnEditorActionListener(OnEditorActionListener listener){actionListener=listener;}public void clearComposingText(){compositions++;}
 public EditText(android.content.Context context){}public void setShowSoftInputOnFocus(boolean v){showSoftInputOnFocus=v;}
 public void setFilters(InputFilter[] v){filters=v;}public void setInputType(int v){inputType=v;}public void setSingleLine(boolean v){}public void setMaxLines(int v){}public void setHorizontallyScrolling(boolean v){}public void setTransformationMethod(Object v){transformation=v;}
 public Editable getText(){return text;}public int length(){return text.length();}public int getSelectionEnd(){return selection;}
 public void setSelection(int v){selection=v;onSelectionChanged(v,v);}protected void onSelectionChanged(int a,int b){}
 public void setText(CharSequence value){String s=value==null?"":value.toString();for(InputFilter f:filters)if(f instanceof InputFilter.LengthFilter)s=s.substring(0,Math.min(s.length(),((InputFilter.LengthFilter)f).max));text=new Editable(s);selection=Math.min(selection,s.length());for(TextWatcher w:watchers)w.afterTextChanged(text);}
 public void addTextChangedListener(TextWatcher v){watchers.add(v);}
 public boolean dispatchKeyEvent(KeyEvent e){
  keys++;if(key!=null&&key.onKey(this,e.code,e))return true;if(!enabled)return false;if(e.action==KeyEvent.ACTION_UP)return true;
  int caret=selection;String old=text.toString();
  if(e.code>=7&&e.code<=16){setText(old.substring(0,caret)+(e.code-7)+old.substring(caret));setSelection(Math.min(caret+1,length()));return true;}
  if(e.code==KeyEvent.KEYCODE_DEL){if(caret>0){setText(old.substring(0,caret-1)+old.substring(caret));setSelection(caret-1);}return true;}
  if(e.code==KeyEvent.KEYCODE_DPAD_LEFT){setSelection(Math.max(0,caret-1));return true;}
  if(e.code==KeyEvent.KEYCODE_DPAD_RIGHT){setSelection(Math.min(length(),caret+1));return true;}
  return e.code==KeyEvent.KEYCODE_ENTER||e.code==KeyEvent.KEYCODE_DPAD_CENTER||e.code==KeyEvent.KEYCODE_NUMPAD_ENTER;
 }
}''',
'androidx/appcompat/widget/AppCompatEditText.java': 'package androidx.appcompat.widget;public class AppCompatEditText extends android.widget.EditText {public AppCompatEditText(android.content.Context context){super(context);}}',
'javax/microedition/lcdui/event/SimpleEvent.java': 'package javax.microedition.lcdui.event;public abstract class SimpleEvent {public abstract void process();}',
'javax/microedition/lcdui/ViewHandler.java': '''package javax.microedition.lcdui;public class ViewHandler {
 static final java.util.ArrayDeque<Runnable> work=new java.util.ArrayDeque<>();public static void postEvent(javax.microedition.lcdui.event.SimpleEvent e){work.add(e::process);}public static void postEvent(Runnable r){work.add(r);}public static void drain(){while(!work.isEmpty())work.remove().run();}
}''',
'javax/microedition/lcdui/TextField.java': 'package javax.microedition.lcdui;public class TextField {public static final int ANY=0,EMAILADDR=1,NUMERIC=2,PHONENUMBER=3,URL=4,DECIMAL=5,CONSTRAINT_MASK=65535,NON_PREDICTIVE=65536,SENSITIVE=131072,PASSWORD=262144,UNEDITABLE=524288,INITIAL_CAPS_WORD=1048576,INITIAL_CAPS_SENTENCE=2097152;}',
'javax/microedition/lcdui/Item.java': 'package javax.microedition.lcdui;public class Item {public int changes;public void postStateChanged(){changes++;}}',
'javax/microedition/lcdui/Displayable.java': '''package javax.microedition.lcdui;public class Displayable {
 public android.view.View view;public int clears;public final java.util.List<Command> commands=new java.util.ArrayList<>();public java.util.function.Consumer<Command> listener;
 public Displayable(android.view.View v){view=v;}public android.view.View getDisplayableView(){return view;}public void clearDisplayableView(){clears++;}
 public Command[] getHostCommands(){return commands.toArray(new Command[0]);}public boolean hasHostCommandListener(){return listener!=null;}public void fireCommandAction(Command c){if(listener!=null)ViewHandler.postEvent(()->listener.accept(c));}
}''',
'javax/microedition/lcdui/Command.java': 'package javax.microedition.lcdui;public class Command {public static final int OK=4;final int type;public Command(int type){this.type=type;}public int getCommandType(){return type;}}',
'javax/microedition/lcdui/Screen.java': 'package javax.microedition.lcdui;public class Screen extends Displayable {public Screen(android.view.View v){super(v);}public boolean dispatchHostSoftKey(int code){return false;}}',
'javax/microedition/lcdui/TextBox.java': 'package javax.microedition.lcdui;public class TextBox extends Screen {public TextBox(android.view.View v){super(v);}}',
'javax/microedition/lcdui/Display.java': '''package javax.microedition.lcdui;public class Display {
 public static Display instance;public final javax.microedition.shell.MicroActivity host;public Display(javax.microedition.shell.MicroActivity host){this.host=host;instance=this;}
 public static Display getDisplay(Object midlet){return instance;}public Displayable getCurrent(){return host.current;}public void setCurrent(Displayable next){host.show(next);}public void callSerially(Runnable r){ViewHandler.postEvent(r);}
}''',
'javax/microedition/lcdui/Canvas.java': 'package javax.microedition.lcdui;public class Canvas extends Displayable {public int cancels,resumes;public Canvas(android.view.View v){super(v);}public void cancelPointerInput(){cancels++;}public void setHostViewportOverride(boolean v){}public void resumeHostPresentation(){resumes++;}}',
'javax/microedition/util/ContextHolder.java': 'package javax.microedition.util;public class ContextHolder {public static javax.microedition.shell.MicroActivity activity;public static javax.microedition.shell.MicroActivity getActivity(){return activity;}}',
'javax/microedition/shell/MicroActivity.java': '''package javax.microedition.shell;
import android.view.*;import android.widget.*;import android.os.SystemClock;import android.view.inputmethod.InputMethodManager;import javax.microedition.lcdui.*;
public class MicroActivity {
 public static final String INPUT_METHOD_SERVICE="input";public InputMethodManager inputMethodManager=new InputMethodManager();
 public boolean inlineHost=true,inlineActive=true;public Displayable current,inlinePresented;public EditText inlineHostKeyboardEditor;public FrameLayout inlineContainer=new FrameLayout();public Overlay inlineOverlay=new Overlay();
 public java.util.Set<Canvas> retainedInlineCanvases=new java.util.HashSet<>();public long inlineInputFocusEpoch;public int visibilityChanges,displayChanges,hides;public boolean inputVisible;
 public Canvas inlineTextReturnTarget;public Displayable inlinePendingCommand;public final java.util.Set<Integer> inlineScreenActionKeys=new java.util.HashSet<>();public final java.util.concurrent.atomic.AtomicLong inlinePresentationGeneration=new java.util.concurrent.atomic.AtomicLong();
 public final Style style=new Style();private Style inlineScreenStyle(){return style;}
 public static class Style {public int screens,contents;public View lastScreen,lastContent;public void applyScreen(View v){screens++;lastScreen=v;}public void applyContent(View v){contents++;lastContent=v;}}
 public static class Overlay extends View {public void setHostLcdColorEnabled(boolean v){}}
 public void show(Displayable next){current=next;setInlineCurrent(inlinePresented,next);}public void runOnUiThread(Runnable r){r.run();}
 public Object getSystemService(String service){return inputMethodManager;}public void hideSoftInput(){hides++;}
 public void onInlineInputVisibilityChanged(boolean v){inputVisible=v;visibilityChanges++;}public void onInlineDisplayableChanged(Displayable a,Displayable b,View v){displayChanges++;}
 public void onInlineTextInputRequested(EditText e){throw new AssertionError("host proxy input callback must never be invoked");}
''' + methods + '\n}',
'javax/microedition/lcdui/Test.java': r'''package javax.microedition.lcdui;
import android.view.*;import android.widget.*;import javax.microedition.shell.MicroActivity;
public class Test {
 static int checks;static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
 static void key(MicroActivity h,int code){check(h.dispatchInlineTextInputKey(code,true),"real editor consumes key down");check(h.dispatchInlineTextInputKey(code,false),"real editor consumes key up");}
 static void unavailable(MicroActivity h,EditText editor,String why){int shows=h.inputMethodManager.shows;check(!h.isInlineTextInputActive(editor)&&h.getInlineTextInputEditor()==null,why+" hides stale editor");check(!h.requestInlineTextInput()&&!h.dispatchInlineTextInputKey(8,true)&&h.inputMethodManager.shows==shows,why+" cannot request IME or deliver key");}
 static void nativeStyleBoundaryTests(){
  MicroActivity h=new MicroActivity();
  EditText editor=new EditText(new android.content.Context());h.prepareInlineTextInput(editor);
  check(h.style.contents==1&&h.style.lastContent==editor,"real preparation styles original native editor");
  ViewGroup form=new ViewGroup();form.addView(editor);Displayable screen=new Displayable(form);h.show(screen);
  check(h.style.screens==1&&h.style.lastScreen==form&&form.layouts.size()==1,"real presentation styles native root and registers width listener");
  int styled=h.style.screens;form.changeWidth(240,240);check(h.style.screens==styled,"unchanged width does not reapply native style");
  form.changeWidth(240,320);check(h.style.screens==styled+1&&h.style.lastScreen==form,"width listener reapplies current native root style");
  h.current=new Displayable(new View());form.changeWidth(320,240);check(h.style.screens==styled+1,"width listener ignores MIDlet current ahead of presentation");h.current=screen;
  h.inlinePresented=new Displayable(new View());form.changeWidth(240,320);check(h.style.screens==styled+1,"width listener ignores displaced presented screen");h.inlinePresented=screen;
  h.show(new Canvas(new View()));form.changeWidth(320,240);check(h.style.screens==styled+1,"Canvas and detached old native root do not receive Screen styling");
 }
 static void completionBoundaryTests(){
  MicroActivity h=new MicroActivity();new Display(h);Canvas canvas=new Canvas(new View());h.show(canvas);
  TextFieldImpl field=new TextFieldImpl();field.setMaxSize(30);field.setConstraints(TextField.ANY);field.setString("before");
  EditText editor=field.getView(new android.content.Context(),null);h.prepareInlineTextInput(editor);ViewGroup root=new ViewGroup();root.addView(editor);TextBox box=new TextBox(root);Command ok=new Command(Command.OK);box.commands.add(ok);int[] saves={0};String[] saved={null};
  box.listener=c->{check(c==ok,"completion dispatches exact original Command");saves[0]++;saved[0]=field.getString();h.show(canvas);};h.show(box);editor.setText("IME input");
  check(editor.imeOptions==(6|268435456|33554432)&&editor.actionListener!=null,"real preparation advertises native IME Done");
  check(editor.actionListener.onEditorAction(editor,6,null),"real IME Done listener completes native TextBox");check(saves[0]==0&&!h.dispatchInlineScreenCommand(box,ok),"completion stays queued and rejects duplicate command");ViewHandler.drain();
  check(saves[0]==1&&saved[0].equals("IME input")&&h.current==canvas&&editor.compositions>0,"native Done commits live model and original command returns Canvas");
  check(!editor.actionListener.onEditorAction(editor,6,null),"detached IME callback is rejected");
  TextBox plain=new TextBox(root);h.show(plain);editor.requestFocus();check(h.dispatchInlineTextInputKey(KeyEvent.KEYCODE_DPAD_CENTER,true),"real hardware OK completes commandless TextBox");check(h.current==canvas&&h.dispatchInlineTextInputKey(KeyEvent.KEYCODE_DPAD_CENTER,false),"paired hardware OK release remains owned after Canvas return");
  Screen form=new Screen(root);form.commands.add(ok);form.listener=c->saves[0]++;h.show(form);editor.requestFocus();check(h.finishInlineTextInput()&&h.current==form,"native Form boundary only ends field editing");ViewHandler.drain();check(saves[0]==1&&!editor.hasFocus(),"field completion never submits Form and releases editor focus");
 }
 public static void main(String[] args){
  nativeStyleBoundaryTests();completionBoundaryTests();
  MicroActivity h=new MicroActivity();javax.microedition.util.ContextHolder.activity=h;
  TextFieldImpl field=new TextFieldImpl();field.setMaxSize(20);field.setConstraints(TextField.ANY);field.setString("原文");Item item=new Item();EditText editor=field.getView(new android.content.Context(),item);
  ViewGroup form=new ViewGroup();form.addView(editor);Displayable screen=new Displayable(form);h.show(screen);ViewHandler.drain();
  check(h.inlinePresented==screen&&h.inlineContainer.getChildAt(0)==form&&h.getInlineTextInputEditor()==editor,"real native guest form/editor presented");
  check(h.inputVisible&&h.displayChanges==1&&editor.showSoftInputOnFocus&&editor.hasFocus(),"native screen owns editor focus and IME eligibility");
  check(editor.click!=null&&editor.key==null&&h.inputMethodManager.shows==0,"native click handler is present but does not force IME when host keyboard is disabled");
  editor.performClick();editor.requestFocus();check(h.inputMethodManager.shows==0&&h.inlineContainer.getChildCount()==1,"native focus/click cannot add host keyboard panes");
  editor.setText("中文输入");editor.setSelection(2);check(field.getString().equals("中文输入")&&field.getCaretPosition()==2&&item.changes==1,"native edit updates original guest text, caret and ItemState once");
  int focuses=editor.focuses;h.resumeInlinePresentationAfterInput();check(h.getInlineTextInputEditor()==editor&&editor.getSelectionEnd()==2&&editor.focuses==focuses&&h.inputMethodManager.shows==0,"overlay return preserves editor/caret without reopening IME");
  check(h.requestInlineTextInput()&&h.inputMethodManager.target==editor&&h.inputMethodManager.shows==1,"explicit text action targets actual guest editor");
  key(h,8);check(field.getString().equals("中文1输入")&&field.getCaretPosition()==3,"handset digit edits native field at actual caret");key(h,KeyEvent.KEYCODE_DPAD_LEFT);key(h,KeyEvent.KEYCODE_DEL);
  check(field.getString().equals("中1输入")&&field.getCaretPosition()==1,"D-pad and delete use native editor selection");
  for(int code:new int[]{KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_NUMPAD_ENTER})key(h,code);
  check(h.inputMethodManager.shows==1&&screen.clears==0&&h.inlinePresented==screen,"center/enter never submits host completion or replaces guest screen");
  int changes=item.changes;field.setString("MIDlet update");ViewHandler.drain();check(editor.getText().toString().equals("MIDlet update")&&item.changes==changes,"programmatic guest update is not a user ItemState event");
  field.setConstraints(TextField.NUMERIC|TextField.PASSWORD);ViewHandler.drain();check(editor.transformation!=null&&(editor.inputType&android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD)!=0,"native constraints retain password mask and numeric input variation");
  field.setMaxSize(4);ViewHandler.drain();editor.setText("123456");check(field.getString().equals("1234"),"real guest field applies native length filter");
  field.setConstraints(TextField.UNEDITABLE);ViewHandler.drain();unavailable(h,editor,"disabled field");field.setConstraints(TextField.ANY);ViewHandler.drain();
  TextFieldImpl second=new TextFieldImpl();second.setMaxSize(10);second.setConstraints(TextField.ANY);second.setString("two");EditText other=second.getView(new android.content.Context(),new Item());form.addView(other);other.requestFocus();check(h.getInlineTextInputEditor()==other,"focused enabled field wins in multi-field Form");
  key(h,9);check(second.getString().equals("2two")&&field.getString().equals("1234"),"only focused original field receives handset edit");
  other.setEnabled(false);check(h.getInlineTextInputEditor()==editor,"disabled focused field is skipped");
  h.current=new Displayable(new View());unavailable(h,editor,"MIDlet switched ahead of Android UI");h.current=screen;
  h.inlineActive=false;unavailable(h,editor,"stopped runtime");h.inlineActive=true;
  h.inlineHost=false;unavailable(h,editor,"standalone activity");h.inlineHost=true;
  form.removeViewAt(0);unavailable(h,editor,"detached editor");form.addView(editor);
  Canvas canvas=new Canvas(new View());h.show(canvas);unavailable(h,editor,"Canvas presentation");check(!h.inputVisible&&h.hides==1,"return to Canvas hides native IME");int resumes=canvas.resumes;h.resumeInlinePresentationAfterInput();check(canvas.resumes==resumes+1,"overlay return resumes existing Canvas presentation");
  int attaches=canvas.view.attaches,detaches=canvas.view.detaches;h.show(canvas);check(canvas.view.attaches==attaches&&canvas.view.detaches==detaches,"same presented Canvas never detaches render surface");
  ViewGroup empty=new ViewGroup();h.show(new Displayable(empty));check(h.inputVisible&&h.getInlineTextInputEditor()==null,"empty native Screen permits future editor for entire lifetime");EditText added=new EditText(new android.content.Context());empty.addView(added);h.prepareInlineTextInput(added);check(h.getInlineTextInputEditor()==added&&added.showSoftInputOnFocus,"dynamically appended field is actual native editor");check(h.requestInlineTextInput()&&h.inputMethodManager.target==added,"explicit IME action resolves dynamically appended field");
  h.show(null);unavailable(h,added,"closed screen");check(!h.inputVisible,"exit clears native Screen lifetime");
  MicroActivity standalone=new MicroActivity();standalone.inlineHost=false;EditText normal=new EditText(new android.content.Context());standalone.prepareInlineTextInput(normal);check(normal.showSoftInputOnFocus&&normal.click==null&&normal.key==null,"standalone native editor behavior remains intact");
  System.out.println("Java native guest editor: "+checks+" checks passed (real TextField model, native keys/IME/focus, dynamic fields, stale guards and Canvas recovery)");
 }
}''',
}
files['javax/microedition/lcdui/TextFieldImpl.java'] = (ROOT / 'runtime/jlmod/src/java/javax/microedition/lcdui/TextFieldImpl.java').read_text()
jdk = Path(os.environ.get('NOKIA_TEST_JAVA_HOME') or os.environ.get('JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
with tempfile.TemporaryDirectory(prefix='nokia-java-native-editor-') as temporary:
    base = Path(temporary)
    paths = []
    for name, text in files.items():
        path = base / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)
        paths.append(str(path))
    subprocess.run([str(jdk / 'bin/javac'), '-d', str(base / 'classes'), *paths], check=True)
    subprocess.run([str(jdk / 'bin/java'), '-cp', str(base / 'classes'), 'javax.microedition.lcdui.Test'], check=True, timeout=10)
