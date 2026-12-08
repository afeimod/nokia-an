#!/usr/bin/env python3
"""Execute production overlay restoration, native request callbacks and worker stale guards."""
from host_input_test_support import ROOT, block, production, host_source, run_java
from host_input_key_test_support import key_methods, KEY_BOUNDARIES, KEY_TESTS

wrapper = (ROOT / 'app/src/main/java/com/github/eka2l1/emu/Emulator.java').read_text()
policy = (ROOT / 'app/src/main/java/com/nokia/ultra/TaskPolicy.java').read_text()
extra = '\n'.join(production(signature) for signature in (
    'private boolean isCurrentNativeSession(String taskId, long generation)',
    'private void submitNativeInput(String taskId, long generation, long requestId, String text)',
))
extra += '''
 final class NativeHost implements com.github.eka2l1.emu.Emulator.Host {
  final String sessionId;final long sessionGeneration;
  NativeHost(String task,long generation){sessionId=task;sessionGeneration=generation;}
''' + '\n'.join(production(signature) for signature in (
    'public void input(String value, int max)',
    'public void showGuestInput(long requestId, String value, int max)',
    'public void dismissInput()',
    'public void dismissGuestInput(long requestId)',
)) + '''
  public void question(long id,String text,String yes,String no){}public void dismissQuestion(long id){}
  public void prepareAudioRecord(){}public void exited(){}public boolean openWeb(String url){return false;}
 }
 NativeHost bind(){NativeHost host=new NativeHost(nativeTaskId,nativeSessionGeneration);com.github.eka2l1.emu.Emulator.host=host;return host;}
'''
# Only the retained resource container is a boundary. Owner lookup and deferred
# callback routing execute the production methods without rewriting their bodies.
extra += '\n' + '\n'.join(production(signature) for signature in (
    'private ShellTaskSnapshot retainedMrpOwner(MrpGameView owner)',
    'private void deferRetainedMrpUi(MrpGameView owner, Runnable action)',
))
extra += r'''
 static final class ShellTaskSnapshot {
  final MrpGameView mrp;boolean destroyed;final ArrayList<Runnable> pendingMrpUi=new ArrayList<>();
  ShellTaskSnapshot(MrpGameView mrp){this.mrp=mrp;}
 }
 final Map<String,ShellTaskSnapshot> retainedShellTasks=new LinkedHashMap<>();
 // Standby presentation is outside these editor ownership contracts.
 void endToStandby(){hostKeys.add("END");}
'''
extra += '\n' + key_methods()
extra += '''
 final class MrpInputCallbacks {
  final MrpGameView[] owner={mrpGame};FrameLayout guestDialog;
''' + '\n'.join(production(signature) for signature in (
    'public void onTextInput(String title, String initial, int type, int maxLength)',
    'public void onHideDialog()',
)) + '\n}\n'
fields_start = wrapper.index('  public static volatile Host host;')
fields_end = wrapper.index('  private static boolean initialized;', fields_start)
emulator = '''package com.github.eka2l1.emu;
import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.AtomicLong;
public class Emulator {
''' + block(wrapper, 'public interface Host') + '\n' + wrapper[fields_start:fields_end] + '\n' + '\n'.join(block(wrapper, signature) for signature in (
    'public static void setInputCompletionExecutor(',
    'public static void invalidatePendingInput()',
    'public static boolean isInputRequestCurrent(',
    'public static void showInputDialog(',
    'public static void closeInputDialog()',
)) + '''
 public static final List<String> results=new ArrayList<>();
 public static final List<String> keyEvents=new ArrayList<>();
 public static void pressKey(int code,int action){keyEvents.add(code+":"+action);}
 public static void submitInput(String text){results.add(text);}
}
'''
JAVA = host_source(extra).replace('class MainActivity {', 'class MainActivity extends PlatformActivity {') + KEY_BOUNDARIES + '\nclass TaskPolicy {\n' + block(policy, 'static boolean acceptsSessionCallback(') + '\n}\n' + r'''
public class Test {
 static int checks;static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
 static void request(MainActivity h,String text,int max){com.github.eka2l1.emu.Emulator.showInputDialog(text,max);h.handler.drain();}
 static boolean imeAllowed(MainActivity h){return (h.window.flags&WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)==0;}
 static MainActivity nativeHost(){MainActivity h=new MainActivity();h.nativeRunning=true;h.bind();return h;}
 static java.util.List<String> results(){return com.github.eka2l1.emu.Emulator.results;}
 static void mrpInputTests(){
  MainActivity h=new MainActivity();h.mrpGame=new MrpGameView();MainActivity.MrpInputCallbacks listener=h.new MrpInputCallbacks();
  listener.onTextInput("number","123456",1,4);EditText editor=h.editor();check(editor.inputType==android.text.InputType.TYPE_CLASS_NUMBER&&editor.getText().equals("1234")&&editor.showSoft,"MRP numeric request configures actual native EditText");editor.setText("98765");Runnable submit=h.overlaySubmit;h.overlaySubmit.run();submit.run();check(h.mrpGame.replies.equals(Arrays.asList("true:9876"))&&h.overlay==null,"MRP native text is submitted once with native length filter");
  listener.onTextInput("password","secret",2,3);check(h.editor().transformation!=null&&(h.editor().inputType&android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD)!=0&&h.editor().getText().equals("sec"),"MRP password request remains masked on native editor");Runnable cancel=h.overlayCancel;h.button("取消").performClick();cancel.run();check(h.mrpGame.replies.equals(Arrays.asList("true:9876","false:")),"MRP native cancel replies once");
  listener.onTextInput("hidden","draft",0,0);listener.onHideDialog();check(h.overlay==null&&h.mrpGame.replies.size()==2,"MRP native hide dismisses service editor without cancellation");
  listener.onTextInput("replace","old",0,0);MrpGameView previous=h.mrpGame;h.mrpGame=new MrpGameView();h.overlaySubmit.run();check(previous.replies.size()==2&&h.mrpGame.replies.isEmpty(),"stale MRP editor cannot reply to old or replacement runtime");
  listener.onTextInput("stale callback","ignored",0,0);check(h.overlay==null,"old MRP listener cannot create editor in newer session");
 }
 static void retainedMrpInputTests(){
   MainActivity h=new MainActivity();MrpGameView owner=new MrpGameView();h.mrpGame=owner;MainActivity.MrpInputCallbacks listener=h.new MrpInputCallbacks();
   MainActivity.ShellTaskSnapshot snapshot=new MainActivity.ShellTaskSnapshot(owner);h.retainedShellTasks.put("mrp",snapshot);h.mrpGame=null;
   listener.onTextInput("parked","draft",0,8);check(h.overlay==null&&snapshot.pendingMrpUi.size()==1&&owner.replies.isEmpty(),"retained MRP defers editor without replying or covering foreground page");
   listener.onHideDialog();check(snapshot.pendingMrpUi.isEmpty()&&h.overlay==null,"retained MRP hide clears deferred editor");
   listener.onTextInput("resume","123456",1,4);Runnable pending=snapshot.pendingMrpUi.remove(0);
   // Model only the restore boundary's owner handoff, then execute the real callback.
   h.retainedShellTasks.remove("mrp");h.mrpGame=owner;pending.run();
   check(h.editor().getText().equals("1234")&&h.editor().inputType==android.text.InputType.TYPE_CLASS_NUMBER,"deferred callback configures real editor after owner handoff");
   h.overlaySubmit.run();check(owner.replies.equals(Arrays.asList("true:1234"))&&h.overlay==null,"resumed retained request completes once to its original owner");
   h.mrpGame=null;snapshot.destroyed=true;h.retainedShellTasks.put("mrp",snapshot);listener.onTextInput("dead","ignored",0,0);
   check(h.overlay==null&&snapshot.pendingMrpUi.isEmpty(),"destroyed retained owner rejects late request");
   h=keyHost();check(h.dispatchKeyEvent(new KeyEvent(0,KeyEvent.KEYCODE_ENDCALL))&&h.dispatchKeyEvent(new KeyEvent(1,KeyEvent.KEYCODE_ENDCALL))&&h.hostKeys.equals(Arrays.asList("END"))&&h.platformEvents.isEmpty(),"hardware END bypasses native editor and invokes host boundary once");
  }
  %KEY_TESTS%
 public static void main(String[] args){
  keyOwnershipTests();mrpInputTests();retainedMrpInputTests();
  MainActivity h=new MainActivity();EditText original=new EditText(h);LinearLayout keyboard=h.vertical();View selection=new View();OfflinePinyinEngine engine=new OfflinePinyinEngine();Runnable complete=()->{};
  h.editing=original;h.keyboard=keyboard;h.keyboardComplete=complete;h.formSelection=selection;h.formFields.add(original);h.inputMode="中文";h.pinyin=engine;h.uppercase=true;h.calculatorKeyboard=true;h.lastDigit="4";h.lastTap=7;
  h.open("native",text->true,()->{});check(h.formFields.size()==1&&h.editor()!=original&&h.keyboard==null&&h.keyboardComplete==null&&h.pinyin==null,"overlay isolates previous form/editor/composition");
  int focuses=original.focuses;h.dismissOverlay();check(h.formFields.equals(Arrays.asList(original))&&h.editing==original&&h.keyboard==keyboard&&h.formSelection==selection&&h.keyboardComplete==complete,"close restores underlying form and callbacks");
  check(h.pinyin==engine&&h.inputMode.equals("中文")&&h.uppercase&&h.calculatorKeyboard&&h.lastDigit.isEmpty()&&h.lastTap==0&&original.focuses==focuses+1,"close restores composition but clears multi-tap state");
  h=new MainActivity();h.open("native",text->true,()->{});h.pageEpoch++;EditText navigated=new EditText(h);h.formFields.clear();h.formFields.add(navigated);h.editing=navigated;h.dismissOverlay();check(h.formFields.equals(Arrays.asList(navigated))&&h.editing==navigated,"navigation epoch never restores stale form snapshot");
  h=new MainActivity();h.open("native",text->true,()->{});MainActivity detached=h;int[] removals={0};h.lcd.onRemove=()->{removals[0]++;check(detached.overlay==null&&detached.guestServiceInputWindow==null,"identities cleared before focused editor detaches");};h.dismissOverlay();check(removals[0]==1,"focused overlay detached once");

  h=new MainActivity();h.mrpGame=new MrpGameView();h.brickGame=new MrpGameView();h.open("old",text->true,()->{});MainActivity replacement=h;int[] resumesAtReplacement={0,0};h.overlayCancel=()->{replacement.open("replacement",text->true,()->{});resumesAtReplacement[0]=replacement.mrpGame.resumes;resumesAtReplacement[1]=replacement.brickGame.resumes;};h.dismissOverlay();check(h.overlay!=null&&h.mrpGame.resumes==resumesAtReplacement[0]&&h.brickGame.resumes==resumesAtReplacement[1]&&imeAllowed(h),"reentrant cancel replacement stays paused with correct IME");
  h=new MainActivity();h.javaRunning=true;h.activeTaskId="java";h.inlineCurrent=new javax.microedition.lcdui.Displayable();h.inlineEditor=new EditText(h);h.open("service",text->true,()->{});h.dismissOverlay();check(h.inlineResumes==1&&imeAllowed(h),"close restores foreground Java native editor/IME");
  h.inlineEditor=null;h.open("empty-form",text->true,()->{});h.dismissOverlay();check(h.inlineResumes==2&&imeAllowed(h),"empty native Screen retains IME eligibility for later appended fields");
  h.inlineCurrent=new javax.microedition.lcdui.Canvas();h.open("canvas",text->true,()->{});h.dismissOverlay();check(h.inlineResumes==3&&!imeAllowed(h),"Canvas recovery restores presentation and blocks native IME");
  h.activeTaskId="other";int resumes=h.inlineResumes;h.open("background",text->true,()->{});h.dismissOverlay();check(h.inlineResumes==resumes&&!imeAllowed(h),"background Java runtime is not resumed or given IME");
  h=new MainActivity();h.nativeRunning=true;h.nativeTexture=new SisPresentationView();h.open("SIS",text->true,()->{});h.dismissOverlay();check(h.attaches==1&&h.nativeTexture.redraws==1&&h.page.invalidates==1&&h.lcd.invalidates==1,"SIS close reattaches surface and requests cached frame redraw");
  h.activeTaskId="other";h.open("other",text->true,()->{});h.dismissOverlay();check(h.attaches==1&&h.nativeTexture.redraws==1,"background SIS presentation is untouched");
  h=new MainActivity();h.javaRunning=true;h.activeTaskId="java";h.inlineCurrent=new javax.microedition.lcdui.Displayable();h.resumed=false;h.mrpGame=new MrpGameView();h.open("paused",text->true,()->{});h.mrpGame.resumes=0;h.dismissOverlay();check(h.inlineResumes==0&&h.mrpGame.resumes==0&&!imeAllowed(h),"paused activity is not resumed or given native IME");
  h=new MainActivity();h.powered=false;h.javaRunning=true;h.activeTaskId="java";h.inlineCurrent=new javax.microedition.lcdui.Displayable();h.restoreRuntimePresentationAfterOverlay();check(h.inlineResumes==0&&!imeAllowed(h),"powered-off handset cannot restore Java input");
  h=new MainActivity();h.javaRunning=true;h.activeTaskId="java";h.inlineCurrent=new javax.microedition.lcdui.Displayable();h.open("still open",text->true,()->{});h.restoreRuntimePresentationAfterOverlay();check(h.inlineResumes==0,"runtime restore does not run underneath live overlay");
  h.onInlineInputVisibilityChanged(true);check(!imeAllowed(h),"Java screen callback cannot steal service overlay IME ownership");h.dismissOverlay();h.onInlineInputVisibilityChanged(true);check(imeAllowed(h),"foreground native Screen lifecycle enables IME");h.onInlineInputVisibilityChanged(false);check(!imeAllowed(h),"Canvas/exit lifecycle disables IME");

  h=new MainActivity();int[] saves={0},cancels={0};h.openHost("host",text->{saves[0]++;return true;},()->cancels[0]++);h.ready=false;h.overlaySubmit.run();check(saves[0]==0&&h.overlay!=null,"existing host pinyin composition gate still blocks submission");h.ready=true;Runnable hostSubmit=h.overlaySubmit;h.overlaySubmit.run();hostSubmit.run();check(saves[0]==1&&cancels[0]==0&&h.overlay==null,"existing host input confirms once without cancel");
  h=new MainActivity();h.openHost("reject",text->false,()->cancels[0]++);h.overlaySubmit.run();check(h.overlay!=null,"host input validation rejection retains original overlay");h.dismissOverlay();h.dismissOverlay();check(cancels[0]==1,"host input cancellation remains exactly once");
  h=new MainActivity();MainActivity hostReentrant=h;h.openHost("reentry",text->{hostReentrant.dismissOverlay();hostReentrant.openHost("new",value->true,()->{});return true;},()->cancels[0]++);hostSubmit=h.overlaySubmit;hostSubmit.run();check(h.overlay!=null&&h.editor().getText().equals("new")&&cancels[0]==1,"existing host save reentry cannot cancel submitted request or close replacement");hostSubmit.run();check(h.overlay!=null&&h.editor().getText().equals("new"),"stale host submit cannot affect replacement");

  h=nativeHost();com.github.eka2l1.emu.Emulator.showInputDialog("名字超长",3);check(h.overlay==null&&h.handler.queued.size()==1,"native request schedules UI presentation");h.handler.drain();long first=h.nativeInputRequestId;
  check(first>0&&h.nativeInputOverlay==h.overlay&&h.guestServiceInputWindow==h.overlay&&h.editor().getText().equals("名字超"),"request token and max-length configuration belong to actual native editor");
  EditText editor=h.editor();editor.setText("中文回填");Runnable confirm=h.overlaySubmit,cancel=h.overlayCancel;h.button("确定").performClick();confirm.run();cancel.run();
  check(h.overlay==null&&h.nativeInputOverlay==null&&h.nativeInputRequestId==0&&h.formFields.isEmpty(),"submit cleans overlay/request/editor identities");check(results().isEmpty()&&h.worker.queued.size()==1,"JNI completion is queued off UI exactly once");h.worker.drain();check(results().equals(Arrays.asList("中文回")),"worker receives actual edited and filtered native text");

  h=nativeHost();request(h,"cancel",10);cancel=h.overlayCancel;h.button("取消").performClick();cancel.run();h.dismissOverlay();check(h.worker.queued.size()==1,"cancel replies exactly once on worker");h.worker.drain();check(results().equals(Arrays.asList("中文回","")),"cancel supplies native empty result");
  h=nativeHost();com.github.eka2l1.emu.Emulator.showInputDialog("old",10);com.github.eka2l1.emu.Emulator.showInputDialog("new",10);h.handler.drain();long second=h.nativeInputRequestId;check(second>first&&h.editor().getText().equals("new")&&h.lcd.getChildCount()==1,"unique request tokens drop superseded pending UI presentation");
  MainActivity.NativeHost owner=(MainActivity.NativeHost)com.github.eka2l1.emu.Emulator.host;owner.dismissGuestInput(first);h.handler.drain();check(h.overlay!=null&&h.nativeInputRequestId==second,"old request dismiss cannot close newer editor");
  Runnable staleSubmit=h.overlaySubmit;com.github.eka2l1.emu.Emulator.closeInputDialog();h.handler.drain();staleSubmit.run();check(h.overlay==null&&h.nativeInputRequestId==0&&h.worker.queued.isEmpty(),"native close cleans matching request without cancel or stale submit");

  h=nativeHost();request(h,"before-new",10);long older=h.nativeInputRequestId;cancel=h.overlayCancel;com.github.eka2l1.emu.Emulator.showInputDialog("newest",10);h.handler.drain();cancel.run();check(h.nativeInputRequestId>older&&h.editor().getText().equals("newest")&&h.worker.queued.isEmpty(),"replacement invalidates old cancel completion before enqueue");
  h=nativeHost();com.github.eka2l1.emu.Emulator.showInputDialog("closed-before-present",10);com.github.eka2l1.emu.Emulator.closeInputDialog();h.handler.drain();check(h.overlay==null&&h.worker.queued.isEmpty(),"native close before UI drain creates no stale editor");
  h=nativeHost();com.github.eka2l1.emu.Emulator.showInputDialog("wrong-generation",10);h.nativeSessionGeneration++;h.handler.drain();check(h.overlay==null&&h.worker.queued.isEmpty(),"session generation checked before presenting request");
  h=nativeHost();h.activeTaskId="other";request(h,"background",10);check(h.overlay==null&&h.worker.queued.size()==1,"background session never shows input and schedules cancellation");int count=results().size();h.worker.drain();check(results().size()==count+1&&results().get(count).isEmpty(),"current background request completes empty on worker");

  h=nativeHost();request(h,"stale-generation",20);h.overlaySubmit.run();count=results().size();h.nativeSessionGeneration++;h.worker.drain();check(results().size()==count,"worker rechecks captured session generation");
  h=nativeHost();request(h,"stale-task",20);h.overlaySubmit.run();h.nativeTaskId="replacement";h.worker.drain();check(results().size()==count,"worker rechecks captured session identity");
  h=nativeHost();request(h,"stopped",20);h.overlaySubmit.run();h.nativeRunning=false;h.worker.drain();check(results().size()==count,"worker rejects stopped native session");
  h=nativeHost();request(h,"stale-token",20);h.overlaySubmit.run();com.github.eka2l1.emu.Emulator.invalidatePendingInput();h.worker.drain();check(results().size()==count,"worker rechecks request token after UI completion");
  h=nativeHost();request(h,"shutdown",20);h.worker.shutdown=true;h.overlaySubmit.run();check(h.overlay==null&&h.worker.queued.isEmpty(),"shutdown worker never receives JNI completion");
  h=nativeHost();owner=(MainActivity.NativeHost)com.github.eka2l1.emu.Emulator.host;request(h,"live",20);long live=h.nativeInputRequestId;h.nativeSessionGeneration++;owner.dismissGuestInput(live);h.handler.drain();check(h.overlay!=null,"old session cannot dismiss live UI after generation changes");
  System.out.println("Host input return: "+checks+" checks passed (production request tokens, UI/worker session guards, overlay cleanup, IME flags and Java/SIS presentation restore)");
 }
}
'''.replace('%KEY_TESTS%', KEY_TESTS)
run_java(JAVA, {'com/github/eka2l1/emu/Emulator.java': emulator}, prefix='nokia-host-input-return-')
