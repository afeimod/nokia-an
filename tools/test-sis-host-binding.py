#!/usr/bin/env python3
"""Run actual SIS Host binding + Java JNI adapter callbacks with queued UI/worker doubles.

Guest editor construction is a boundary here; test-host-guest-editor.py exercises its real body.
No JNI library or Android device is loaded.
"""
from pathlib import Path
import os
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
MAIN = (ROOT / 'app/src/main/java/com/nokia/ultra/MainActivity.java').read_text()
ADAPTER = (ROOT / 'app/src/main/java/com/github/eka2l1/emu/Emulator.java').read_text()

def block(source, signature):
    masked = re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'', lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), source)
    start = masked.index(signature)
    opening = masked.index('{', start)
    depth = 0
    for end in range(opening, len(masked)):
        depth += (masked[end] == '{') - (masked[end] == '}')
        if not depth:
            return source[start:end+1]
    raise AssertionError(signature)

binding = '\n'.join(block(MAIN, signature) for signature in (
    'private boolean isCurrentNativeSession(',
    'private void submitNativeInput(',
    'private void bindNativeHost(String hostTaskId, long hostGeneration)',
))
fields = ADAPTER[ADAPTER.index('  public static volatile Host host;'):ADAPTER.index('  private static boolean initialized;')]
adapter_methods = '\n'.join(block(ADAPTER, signature) for signature in (
    'public interface Host',
    'public static void setInputCompletionExecutor(',
    'public static void invalidatePendingInput()',
    'public static boolean isInputRequestCurrent(',
    'public static void showInputDialog(',
    'public static void closeInputDialog()',
    'public static void exitInstance()',
))
ADAPTER_TEST = '''package com.github.eka2l1.emu;
import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.AtomicLong;
public class Emulator {
''' + fields + adapter_methods + '''
 public static final List<String> submitted=new ArrayList<>();
 public static void submitInput(String text){submitted.add(text);}
 public static void submitQuestionDialogResponse(long id,int result){}
}
'''
JAVA = r'''
import java.util.*;import java.util.concurrent.Executor;import com.github.eka2l1.emu.Emulator;
class Queue implements Executor {
 final ArrayDeque<Runnable> work=new ArrayDeque<>();boolean shutdown;
 public void execute(Runnable r){work.add(r);}void post(Runnable r){work.add(r);}
 boolean isShutdown(){return shutdown;}void first(){work.removeFirst().run();}void last(){work.removeLast().run();}void drain(){while(!work.isEmpty())first();}
}
class TaskPolicy {static boolean acceptsSessionCallback(String id,long gen,String live,long current){return id!=null&&id.equals(live)&&gen==current;}}
class Manifest {static class permission {static final String RECORD_AUDIO="audio";}}
class InputFilter {static class LengthFilter extends InputFilter{final int max;LengthFilter(int v){max=v;}}}
class EditText {InputFilter[] filters={};void setFilters(InputFilter[] v){filters=v;}}
class FrameLayout {}
class MainActivity {
 final Queue handler=new Queue(),worker=new Queue();boolean nativeRunning=true;
 String nativeTaskId="sis",activeTaskId="sis";long nativeSessionGeneration=7,nativeInputRequestId,questionId;
 FrameLayout overlay,nativeInputOverlay;Runnable overlayCancel;TextResult saved;EditText configured;
 int presented,dismissed,finished;String initial;
 interface TextResult {boolean apply(String text);}interface InputConfiguration {void accept(EditText e);}
 void bind(){bindNativeHost(nativeTaskId,nativeSessionGeneration);}
 void guestInputOverlay(String title,String value,TextResult save,Runnable cancel,InputConfiguration config){dismissOverlay();overlay=new FrameLayout();saved=save;overlayCancel=cancel;configured=new EditText();config.accept(configured);initial=value;presented++;}
 void dismissOverlay(){FrameLayout old=overlay;Runnable cancel=overlayCancel;overlayCancel=null;overlay=null;if(old==nativeInputOverlay){nativeInputOverlay=null;nativeInputRequestId=0;}if(old!=null)dismissed++;if(cancel!=null)cancel.run();}
 void sheetContent(String a,String b,String[] c,Runnable[] d){}void onNativeTaskFinished(String id,long generation){finished++;}
 void requestPermissionsAndWait(String[] p)throws InterruptedException{}void push(Runnable r){r.run();}void webPage(String url){}
 %BINDING%
}
public class Test {
 static int checks;static void check(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
 static MainActivity fresh(){Emulator.invalidatePendingInput();Emulator.submitted.clear();MainActivity h=new MainActivity();h.bind();return h;}
 public static void main(String[] args){
  MainActivity h=fresh();Emulator.showInputDialog("原文",4);
  check(h.presented==0&&h.handler.work.size()==1&&h.worker.work.isEmpty(),"native callback must queue guest UI without completing input");h.handler.drain();
  check(h.presented==1&&h.initial.equals("原文")&&h.overlay==h.nativeInputOverlay&&h.nativeInputRequestId>0,"guest UI bound to native request identity");
  check(((InputFilter.LengthFilter)h.configured.filters[0]).max==4&&Emulator.submitted.isEmpty(),"native max length config retained without guest reply");
  h.saved.apply("中文12345");check(Emulator.submitted.isEmpty()&&h.worker.work.size()==1,"guest completion uses worker rather than JNI on UI");h.worker.drain();check(Emulator.submitted.equals(Arrays.asList("中文12")),"guest completion carries configured text length");
  h=fresh();Emulator.showInputDialog("旧",20);Emulator.showInputDialog("新",20);h.handler.drain();check(h.presented==1&&h.initial.equals("新"),"queued superseded show does not present old editor");
  MainActivity.TextResult oldSave=h.saved;Runnable oldCancel=h.overlayCancel;long oldId=h.nativeInputRequestId;Emulator.showInputDialog("替换",20);h.handler.drain();FrameLayout replacement=h.overlay;long newId=h.nativeInputRequestId;
  oldSave.apply("旧回填");oldCancel.run();h.worker.drain();check(h.overlay==replacement&&newId!=oldId&&Emulator.submitted.isEmpty(),"old completion and cancellation cannot reply to newer request");
  Emulator.host.dismissGuestInput(oldId);h.handler.drain();check(h.overlay==replacement&&h.nativeInputRequestId==newId,"old close cannot dismiss replacement editor");
  Emulator.closeInputDialog();h.handler.drain();check(h.overlay==null&&h.nativeInputOverlay==null&&h.nativeInputRequestId==0,"matching native close removes its guest editor");check(Emulator.submitted.isEmpty()&&h.worker.work.isEmpty(),"native close does not send a second cancellation reply");
  h=fresh();Emulator.showInputDialog("旧窗口",20);h.handler.drain();oldId=h.nativeInputRequestId;Emulator.closeInputDialog();Emulator.showInputDialog("先显示新窗",20);h.handler.last();replacement=h.overlay;newId=h.nativeInputRequestId;h.handler.drain();
  check(h.overlay==replacement&&h.nativeInputRequestId==newId&&newId!=oldId,"delayed old close arriving after replacement show cannot close it");
  h=fresh();Emulator.showInputDialog("排队后失效",20);Emulator.invalidatePendingInput();h.handler.drain();check(h.presented==0&&h.worker.work.isEmpty(),"invalidated request cannot present UI");
  h=fresh();Emulator.showInputDialog("旧会话",20);h.nativeSessionGeneration++;h.handler.drain();check(h.presented==0&&h.worker.work.isEmpty(),"old session show is discarded before UI");
  h=fresh();Emulator.showInputDialog("已停止",20);h.nativeRunning=false;h.handler.drain();check(h.presented==0&&h.worker.work.isEmpty(),"stopped session show is discarded");
  h=fresh();h.activeTaskId="other";Emulator.showInputDialog("后台请求",20);h.handler.drain();check(h.presented==0&&Emulator.submitted.isEmpty()&&h.worker.work.size()==1,"background request cancelled asynchronously without taking foreground");h.worker.drain();check(Emulator.submitted.equals(Arrays.asList("")),"background request receives one empty completion");
  h=fresh();Emulator.showInputDialog("旧host",20);h.handler.drain();Emulator.Host oldHost=Emulator.host;h.nativeSessionGeneration++;h.bind();Emulator.showInputDialog("新host",20);h.handler.drain();replacement=h.overlay;newId=h.nativeInputRequestId;oldHost.dismissGuestInput(newId);h.handler.drain();check(h.overlay==replacement&&h.nativeInputRequestId==newId,"old host session cannot close new host editor even with its ID");
  h=fresh();Emulator.showInputDialog("待回调",20);h.handler.drain();long id=h.nativeInputRequestId;FrameLayout unrelated=new FrameLayout();h.overlay=unrelated;Emulator.host.dismissGuestInput(id);h.handler.drain();check(h.overlay==unrelated,"native close cannot dismiss unrelated overlay");
  h=fresh();Emulator.showInputDialog("零token",20);h.handler.drain();replacement=h.overlay;Emulator.host.dismissGuestInput(0);h.handler.drain();check(h.overlay==replacement,"invalid close token ignored");
  h=fresh();Emulator.host.input("legacy",0);h.handler.drain();check(h.presented==1&&h.initial.equals("legacy")&&h.nativeInputRequestId>0,"legacy input enters numbered guest-editor protocol without recursive callback");
  h=fresh();Emulator.showInputDialog("先接受",20);h.handler.drain();h.saved.apply("过期结果");Emulator.showInputDialog("后请求",20);h.worker.drain();check(Emulator.submitted.isEmpty(),"worker rejects accepted completion after request supersession");
  System.out.println("SIS host binding: "+checks+" checks passed; actual adapter + bindNativeHost, request/session ownership, delayed-close isolation and serialized completion");
 }
}
'''.replace('%BINDING%', binding)
# Exercise the real launch body separately from the editor binding fixture. Runtime
# dispatch is a boundary so a direct Emulator.launchApp bypass cannot compile here.
LAUNCH_METHODS = '\n'.join(block(MAIN, signature) for signature in (
    'private void startSymbian(int uid, String name)',
    'private boolean isCurrentNativeSession(',
    'private void symbianLaunchFailed(',
))
LAUNCH = r'''package com.nokia.ultra;
import java.util.*;
public class MainActivity {
 static int checks;static void check(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
 static class Queue{final ArrayDeque<Runnable> work=new ArrayDeque<>();void execute(Runnable r){work.add(r);}void post(Runnable r){work.add(r);}void first(){check(!work.isEmpty(),"queued action");work.remove().run();}void all(){while(!work.isEmpty())first();}}
 static class TaskPolicy{static boolean acceptsSessionCallback(String id,long gen,String live,long current){return id!=null&&id.equals(live)&&gen==current;}}
 static class Surface{}
 static class FrameLayout{static class LayoutParams{LayoutParams(int w,int h){}}void addView(Object v,Object p){}}
 static class Title{void setOnClickListener(java.util.function.Consumer<Object> listener){}}
 static class SisPresentationView{
  interface Listener{void onSurfaceReady(Surface s);void onSurfaceSizeChanged();void onSurfaceDestroyed();void onRenderError(String m);void onRenderFatal(String m);}
  final Listener listener;SisPresentationView(MainActivity h,int filter,int upscale,boolean auto,Listener l){listener=l;check(auto,"legacy profile enabled at launch");}
  void setOnTouchListener(Object input){}
 }
 static class GameGraphicsSettings{GameGraphicsSettings(MainActivity h){}boolean isSisBitmapReconstructionEnabled(){return true;}int getFilter(boolean b){return 0;}int getUpscale(boolean b){return 0;}}
 static class GameFrameRateSettings{final MainActivity host;GameFrameRateSettings(MainActivity h){host=h;}void applySis(EkaRuntime runtime,int uid){host.trace.add("fps:"+uid);}}
 static class EkaRuntime{
  interface Progress{void report(String s,int done,int total);}final MainActivity host;int launches,lastUid;boolean fail;
  EkaRuntime getProfile(){return this;}boolean supportsBitmapReconstruction(){return true;}
  EkaRuntime(MainActivity h){host=h;}void prepare(Progress p){host.trace.add("prepare");}void refreshInstalledAppsWhenIdle(boolean idle){check(idle,"prepare reset before guest launch");host.trace.add("reset");}
  void launchUid(int uid){host.trace.add("launch:"+uid);if(fail)throw new IllegalStateException("missing executable");launches++;lastUid=uid;}
 }
 final Object sisTouchInput=new Object();boolean isV5Handset(){return false;}void beginGameLayout(String id,int w,int h,boolean keys){}void applyGameViewport(){}
 final Queue worker=new Queue(),handler=new Queue();final List<String> trace=new ArrayList<>();final Map<String,TaskSession> taskSessions=new HashMap<>();final EkaRuntime eka=new EkaRuntime(this);
 final FrameLayout body=new FrameLayout();final Title title=new Title();
 boolean nativeRunning,nativeClosePending,nativeLaunchReady,installedCatalogDestroyed,javaRunning,blocked,destroyed,finishing;
 String nativeTaskId="";long nativeSessionGeneration;Surface nativeSurface;SisPresentationView nativeTexture,nativePresentation;int switches,failed;
 void switchToTask(String id){switches++;}boolean blockSecondRuntime(String id){return blocked;}
 void runtimeBase(String n,Runnable r){}void bindNativeHost(String id,long g){trace.add("bind:"+id+":"+g);}
 void registerTask(String id,TaskSession.Kind kind,String name,Object icon){taskSessions.put(id,new TaskSession(id,kind,name));}Object taskIcon(String id,String type){return null;}
 void updateBackdropPlayback(){}void attachNativeSurface(){if(nativeLaunchReady)trace.add("surface");}void detachNativeSurface(){}
 void foot(String l,Runnable a,String r,Runnable b){}void tapRuntime(String key){}void runtimeExitMenu(){}
 boolean isDestroyed(){return destroyed;}boolean isFinishing(){return finishing;}
 void onNativeTaskFinished(String id,long gen){failed++;nativeRunning=false;}void notice(String title,String text){trace.add("notice:"+title);}static String errorText(Throwable t){return t.toString();}
 __METHODS__
 static MainActivity begin(int uid){MainActivity h=new MainActivity();h.startSymbian(uid,"actual game");check(h.nativeRunning&&h.taskSessions.containsKey("sis:"+uid),"UID owns task before surface");return h;}
 static void surface(MainActivity h){h.nativeTexture.listener.onSurfaceReady(new Surface());}
 public static void main(String[] args){
  for(int uid:new int[]{19,0x101f6b2a,0x80000001}){
   MainActivity h=begin(uid);check(h.eka.launches==0&&h.worker.work.isEmpty(),"no launch before surface");surface(h);surface(h);
   check(h.worker.work.size()==1,"surface recreation coalesces launch request");h.worker.first();
   check(h.trace.subList(1,h.trace.size()).equals(Arrays.asList("prepare","reset"))&&h.eka.launches==0,"prepare reset complete before UI surface attach");
   h.handler.first();check(h.nativeLaunchReady&&h.trace.get(3).equals("surface")&&h.eka.launches==0,"surface attached before dispatch");h.worker.first();
   check(h.eka.launches==1&&h.eka.lastUid==uid&&h.trace.subList(4,6).equals(Arrays.asList("fps:"+uid,"launch:"+uid)),"exact signed UID reaches runtime after frame-rate settings");
   h.startSymbian(uid,"same task");surface(h);check(h.switches==1&&h.worker.work.isEmpty()&&h.eka.launches==1,"retained task does not relaunch executable");
  }
  for(int stage=0;stage<3;stage++)for(int reason=0;reason<3;reason++){
   MainActivity h=begin(31);surface(h);if(stage>=1)h.worker.first();if(stage>=2)h.handler.first();
   if(reason==0)h.nativeSessionGeneration++;if(reason==1)h.nativeRunning=false;if(reason==2)h.installedCatalogDestroyed=true;
   h.worker.all();h.handler.all();h.worker.all();check(h.eka.launches==0,"obsolete session rejected at launch stage "+stage+" reason "+reason);
  }
  MainActivity blocked=new MainActivity();blocked.blocked=true;blocked.startSymbian(41,"blocked");check(blocked.taskSessions.isEmpty()&&!blocked.nativeRunning&&blocked.worker.work.isEmpty(),"second runtime rejected before session mutation");
  MainActivity failed=begin(51);failed.eka.fail=true;surface(failed);failed.worker.all();failed.handler.all();failed.worker.all();check(failed.failed==0,"runtime launch failure posts UI completion");failed.handler.all();check(failed.failed==1&&!failed.nativeRunning&&failed.trace.contains("notice:运行失败"),"launch failure closes matching session and reports error");
  MainActivity stale=begin(61);stale.eka.fail=true;surface(stale);stale.worker.all();stale.handler.all();stale.worker.all();stale.nativeSessionGeneration++;stale.handler.all();check(stale.failed==0&&stale.nativeRunning,"late launch failure cannot finish replacement session");
  System.out.println("SIS runtime launch: "+checks+" checks passed; actual startSymbian, exact UID dispatch, serialized prepare/surface/launch, session guards and retained-task ownership");
 }
}
'''.replace('__METHODS__', LAUNCH_METHODS)
jdk = Path(os.environ.get('NOKIA_TEST_JAVA_HOME', os.environ.get('JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64')))
with tempfile.TemporaryDirectory(prefix='nokia-sis-host-binding-') as temporary:
    base = Path(temporary)
    test = base / 'Test.java'
    adapter = base / 'com/github/eka2l1/emu/Emulator.java'
    adapter.parent.mkdir(parents=True)
    test.write_text(JAVA)
    adapter.write_text(ADAPTER_TEST)
    launch = base / 'com/nokia/ultra/MainActivity.java'
    launch.parent.mkdir(parents=True)
    launch.write_text(LAUNCH)
    log = base / 'android/util/Log.java'
    log.parent.mkdir(parents=True)
    log.write_text('package android.util;public class Log{public static void w(String a,String b){}public static void w(String a,String b,Throwable t){}}')
    task = ROOT / 'app/src/main/java/com/nokia/ultra/TaskSession.java'
    subprocess.run([str(jdk / 'bin/javac'), '-encoding', 'UTF-8', '-d', str(base / 'classes'), str(test), str(adapter), str(launch), str(log), str(task)], check=True)
    subprocess.run([str(jdk / 'bin/java'), '-cp', str(base / 'classes'), 'Test'], check=True, timeout=10)
    subprocess.run([str(jdk / 'bin/java'), '-cp', str(base / 'classes'), 'com.nokia.ultra.MainActivity'], check=True, timeout=10)
