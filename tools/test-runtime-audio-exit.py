#!/usr/bin/env python3
"""Run production Java MIDlet/MRP exit methods with controlled Android/JNI boundaries.
No device audio output, native execution or Android lifecycle is claimed.
"""
from pathlib import Path
import os,re,subprocess,tempfile
ROOT=Path(__file__).resolve().parents[1]
JDK=Path(os.environ.get('NOKIA_TEST_JAVA_HOME','/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
COMMON={
'android/os/Looper.java':'package android.os;public class Looper {public static Looper getMainLooper(){return new Looper();}}',
'android/os/Handler.java':'''package android.os;public class Handler {public interface Callback {boolean handleMessage(Message m);}public Handler(Looper l){}public Handler(Looper l,Callback c){}public boolean post(Runnable r){r.run();return true;}public Message obtainMessage(int n){Message m=new Message();m.what=n;return m;}}''',
'android/os/Message.java':'package android.os;public class Message {public int what;public void sendToTarget(){}}',
'android/os/HandlerThread.java':'package android.os;public class HandlerThread extends Thread {public HandlerThread(String n){super(n);}public Looper getLooper(){return new Looper();}public boolean quitSafely(){return true;}}',
'android/util/Log.java':'package android.util;public class Log {public static int e(String a,String b,Throwable c){return 0;}public static int w(String a,String b,Throwable c){return 0;}}',
'android/content/Context.java':'package android.content;public class Context {public Context getApplicationContext(){return this;}public java.io.File getCacheDir(){return new java.io.File(System.getProperty("test.cache"));}public android.content.res.AssetManager getAssets(){return new android.content.res.AssetManager();}}',
'android/content/res/AssetManager.java':'package android.content.res;public class AssetManager {public String[] list(String s){return new String[0];}public java.io.InputStream open(String s){return new java.io.ByteArrayInputStream(new byte[0]);}}',
'android/graphics/Bitmap.java':'package android.graphics;public class Bitmap {}',
'android/view/KeyEvent.java':'package android.view;public class KeyEvent {}',
'android/media/MediaPlayer.java':'''package android.media;public class MediaPlayer {public interface OnCompletionListener {void onCompletion(MediaPlayer p);}public static int starts,releases;boolean playing;public void release(){releases++;playing=false;}public void setDataSource(String s){}public void setLooping(boolean b){}public void setVolume(float l,float r){}public void prepare()throws java.io.IOException {}public void setOnCompletionListener(OnCompletionListener l){}public void start(){starts++;playing=true;}public void pause(){playing=false;}public boolean isPlaying(){return playing;}}''',
'androidx/annotation/NonNull.java':'package androidx.annotation;public @interface NonNull {}',
'androidx/lifecycle/LifecycleOwner.java':'package androidx.lifecycle;public interface LifecycleOwner {}',
'androidx/lifecycle/Lifecycle.java':'package androidx.lifecycle;public class Lifecycle {public enum Event {ON_CREATE,ON_START,ON_STOP,ON_DESTROY}public void removeObserver(LifecycleEventObserver o){}public void addObserver(LifecycleEventObserver o){}}',
'androidx/lifecycle/LifecycleEventObserver.java':'package androidx.lifecycle;public interface LifecycleEventObserver {void onStateChanged(LifecycleOwner o,Lifecycle.Event e);}',
'javax/microedition/lcdui/Displayable.java':'package javax.microedition.lcdui;public class Displayable {}',
'javax/microedition/lcdui/Canvas.java':'package javax.microedition.lcdui;public class Canvas extends Displayable {public static final int KEY_END=-11;public void postKeyPressed(int k){}public void postKeyReleased(int k){}}',
'javax/microedition/midlet/MIDlet.java':'package javax.microedition.midlet;public class MIDlet {public static int destroys;public void startApp()throws MIDletStateChangeException {}public void pauseApp(){}public void destroyApp(boolean b)throws MIDletStateChangeException {destroys++;}}',
'javax/microedition/midlet/MIDletStateChangeException.java':'package javax.microedition.midlet;public class MIDletStateChangeException extends Exception {}',
'javax/microedition/util/ContextHolder.java':'package javax.microedition.util;public class ContextHolder {static final javax.microedition.shell.MicroActivity host=new javax.microedition.shell.MicroActivity();public static javax.microedition.shell.MicroActivity getActivity(){return host;}}',
'javax/microedition/shell/MicroActivity.java':'package javax.microedition.shell;public class MicroActivity {public static int exits;public boolean isInlineHostMode(){return true;}public boolean isVisible(){return true;}public void runOnUiThread(Runnable r){r.run();}public androidx.lifecycle.Lifecycle getLifecycle(){return new androidx.lifecycle.Lifecycle();}public void onInlineRuntimeDestroyed(){exits++;}public void onInlineRuntimeError(String s,Throwable t){}public void finish(){}public javax.microedition.lcdui.Displayable getCurrent(){return null;}}',
'javax/microedition/shell/MicroLoader.java':'package javax.microedition.shell;public class MicroLoader {public static class Params {public boolean skipResumeCall;}public Params params=new Params();public javax.microedition.midlet.MIDlet loadMIDlet(String n){return new javax.microedition.midlet.MIDlet();}}',
'javax/microedition/media/ExitProbe.java':'''package javax.microedition.media;public class ExitProbe {public static int closes;public static void player()throws MediaException {RuntimeAudio.track(RuntimeAudio.creationTicket(),new BasePlayer(){public void close(){closes++;}});}public static void rejected()throws Exception {try{player();throw new AssertionError("closed gate reopened");}catch(MediaException expected){}}}''',
# BasePlayer uses Manager only for the system TimeBase default; no factory fake is involved here.
'javax/microedition/media/Manager.java':'package javax.microedition.media;public class Manager {public static TimeBase getSystemTimeBase(){return ()->0;}}',
'com/nokia/ultra/MrpGameView.java':'package com.nokia.ultra;public class MrpGameView {public static final int GUEST_WIDTH=240,GUEST_HEIGHT=320;public interface Listener {void onStarted();void onError(String m);void onDialog(String t,String m,int type);void onTextInput(String t,String v,int type,int max);void onHideDialog();void onExit();}}',
'com/nokia/ultra/MrpRuntimeKeys.java':'package com.nokia.ultra;public class MrpRuntimeKeys {static int map(int n){return n;}}',
'com/nokia/ultra/MrpPackageStore.java':'package com.nokia.ultra;public class MrpPackageStore {static class Metadata {String internalName="game";}static Metadata readMetadata(java.io.File f){return new Metadata();}}',
'javax/microedition/shell/MidletExitTest.java':'''package javax.microedition.shell;
import javax.microedition.media.*;import android.os.Message;
public class MidletExitTest {
 static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
 static void message(MidletThread t,int n){Message m=new Message();m.what=n;t.handleMessage(m);}
 public static void main(String[] args)throws Exception {
  MidletThread first=new MidletThread(new MicroLoader(),"game");Thread.UncaughtExceptionHandler oldCrash=first.getUncaughtExceptionHandler();first.start();first.join(2000);message(first,0);message(first,1);
  long old=RuntimeAudio.currentSession();Long prior=RuntimeAudio.enter(old);ExitProbe.player();RuntimeAudio.restore(prior);
  MidletThread.destroyApp();check(ExitProbe.closes==1,"audio must close before queued guest destroyApp executes");
  check(javax.microedition.midlet.MIDlet.destroys==0,"host exit must not synchronously invoke guest destruction");ExitProbe.rejected();
  MidletThread next=new MidletThread(new MicroLoader(),"replacement");next.start();next.join(2000);message(next,0);message(next,1);
  long fresh=RuntimeAudio.currentSession();ExitProbe.player();
  prior=RuntimeAudio.enter(old);message(first,3);MidletThread.notifyDestroyed();RuntimeAudio.restore(prior);
  check(MicroActivity.exits==0&&ExitProbe.closes==1,"stale destroy cannot finish replacement or its audio");
  oldCrash.uncaughtException(first,new IllegalStateException("stale guest crash"));
  check(MicroActivity.exits==0&&ExitProbe.closes==1,"stale uncaught handler cannot close replacement after run binding restored");
  prior=RuntimeAudio.enter(fresh);MidletThread.notifyDestroyed();RuntimeAudio.restore(prior);
  check(MicroActivity.exits==1&&ExitProbe.closes==2,"self notifyDestroyed closes audio and host once");
  MidletThread.notifyDestroyed();check(MicroActivity.exits==1,"duplicate notifyDestroyed harmless");
  MidletThread crashing=new MidletThread(new MicroLoader(),"crashing");ExitProbe.player();
  crashing.getUncaughtExceptionHandler().uncaughtException(crashing,new IllegalStateException("current guest crash"));
  check(MicroActivity.exits==2&&ExitProbe.closes==3,"current uncaught handler restores owner and closes audio");
  System.out.println("MidletExitTest: 9 lifecycle checks passed");
 }
}''',
'com/nokia/ultra/MrpAudioExitTest.java':'''package com.nokia.ultra;
import java.lang.reflect.*;import java.util.concurrent.*;import android.media.MediaPlayer;
public class MrpAudioExitTest {
 static int checks;static CountDownLatch stopping=new CountDownLatch(1),allowStop=new CountDownLatch(1);static int stops;
 static void check(boolean b,String m){checks++;if(!b)throw new AssertionError(m);}
 static void stop(){stops++;stopping.countDown();try{if(!allowStop.await(3,TimeUnit.SECONDS))throw new AssertionError("stop timeout");}catch(InterruptedException e){throw new AssertionError(e);}}
 static Object field(String name)throws Exception {Field f=MrpRuntime.class.getDeclaredField(name);f.setAccessible(true);return f.get(null);}
 static void active(MrpRuntime value)throws Exception {Field f=MrpRuntime.class.getDeclaredField("active");f.setAccessible(true);f.set(null,value);}
 static Object call(String name,Class<?>[] types,Object... args)throws Exception {Method m=MrpRuntime.class.getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(null,args);}
 static void drain(String queue)throws Exception {((ExecutorService)field(queue)).submit(()->{}).get(2,TimeUnit.SECONDS);}
 static class Listener implements MrpGameView.Listener {int exits;public void onStarted(){}public void onError(String s){}public void onDialog(String a,String b,int c){}public void onTextInput(String a,String b,int c,int d){}public void onHideDialog(){}public void onExit(){exits++;}}
 public static void main(String[] args)throws Exception {
  Listener listener=new Listener();MrpRuntime runtime=new MrpRuntime(new android.content.Context(),listener);active(runtime);
  check((int)call("playSoundFromNative",new Class[]{int.class,byte[].class,int.class},0,new byte[]{1,2},1)==0,"native sound accepted");drain("AUDIO");check(MediaPlayer.starts==1,"sound started");
  runtime.close();check(stopping.await(2,TimeUnit.SECONDS),"native stop entered controlled blocked boundary");drain("AUDIO");
  check(MediaPlayer.releases==1,"sound released while native stop/join still blocked");
  check((int)call("playSoundFromNative",new Class[]{int.class,byte[].class,int.class},0,new byte[]{1},1)==-1,"late native play rejected");
  runtime.resume();runtime.close();drain("AUDIO");check(MediaPlayer.starts==1,"resume and duplicate close cannot restart sound");
  allowStop.countDown();drain("ENGINE");check(stops==1,"native stop runs once");
  Listener second=new Listener();MrpRuntime natural=new MrpRuntime(new android.content.Context(),second);active(natural);
  call("playSoundFromNative",new Class[]{int.class,byte[].class,int.class},0,new byte[]{1},1);drain("AUDIO");
  call("exitFromNative",new Class[]{});drain("ENGINE");drain("AUDIO");
  check(second.exits==1&&MediaPlayer.releases==2,"guest native exit notifies host and releases sound");
  call("exitFromNative",new Class[]{});check(second.exits==1,"duplicate native exit harmless");
  check(new java.io.File(System.getProperty("test.cache")).list().length==0,"audio temporary files removed");
  System.out.println("MrpAudioExitTest: "+checks+" checks passed; native stop is a blocking test double");
 }
}'''
}
with tempfile.TemporaryDirectory(prefix='nokia-audio-exit-') as directory:
    out=Path(directory);sources=[]
    for name,text in COMMON.items():
        p=out/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(text);sources.append(str(p))
    src=ROOT/'runtime/jlmod/src/java'
    sources += [str(src/'javax/microedition/media'/f'{n}.java') for n in ['RuntimeAudio','Player','BasePlayer','Controllable','Control','TimeBase','MediaException','PlayerListener']]
    sources.append(str(src/'javax/microedition/shell/MidletThread.java'))
    mrp=(ROOT/'app/src/main/java/com/nokia/ultra/MrpRuntime.java').read_text()
    methods={'nativeConfigure':'','nativeStart':'','nativeStop':'MrpAudioExitTest.stop();','nativeKey':'','nativeMouse':'','nativeDialogResult':'','nativePause':'','nativeResume':'','nativeCopyFrame':'return false;'}
    for name,body in methods.items():
        mrp,count=re.subn(r'private static native (void|boolean) '+name+r'\(([^;]*)\);',lambda m:'private static '+m[1]+' '+name+'('+m[2]+') {'+body+'}',mrp)
        assert count==1,name
    p=out/'com/nokia/ultra/MrpRuntime.java';p.write_text(mrp);sources.append(str(p))
    subprocess.run([str(JDK/'bin/javac'),'-d',str(out/'classes'),*sources],check=True)
    cache=out/'cache';cache.mkdir()
    for suite in ['javax.microedition.shell.MidletExitTest','com.nokia.ultra.MrpAudioExitTest']:
        subprocess.run([str(JDK/'bin/java'),'-Dtest.cache='+str(cache),'-cp',str(out/'classes'),suite],check=True,timeout=15)
