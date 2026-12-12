#!/usr/bin/env python3
"""Exercise production WIE normal-exit/error lifecycle at the JNI boundary."""
from pathlib import Path
import importlib.util
import subprocess
import tempfile

MODULE = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location('key_test_support', MODULE / 'scripts/run-key-regression.py')
support = importlib.util.module_from_spec(spec)
spec.loader.exec_module(support)
stubs = dict(support.STUBS)
stubs['android/graphics/Bitmap.java'] = '''package android.graphics;
public class Bitmap {
  public enum Config { ARGB_8888 }
  private boolean recycled;
  public static Bitmap createBitmap(int w,int h,Config config){return new Bitmap();}
  public void setPixels(int[] p,int o,int s,int x,int y,int w,int h){}
  public boolean isRecycled(){return recycled;}
  public void recycle(){recycled=true;}
}'''
stubs['android/graphics/Color.java'] = '''package android.graphics;
public class Color {public static int rgb(int r,int g,int b){return 0xff000000|(r<<16)|(g<<8)|b;}}'''
stubs['com/jjongjjongs/minimobile/MidiSynthBridge.java'] = '''package com.jjongjjongs.minimobile;
public final class MidiSynthBridge {
 public static boolean nativeAvailable(){return false;} public static byte[] handle(byte[] b){return new byte[0];}
 public static byte[] render(int n){return new byte[0];} public static void reset(){}
}'''
stubs['com/jjongjjongs/minimobile/NativeBridge.java'] = '''package com.jjongjjongs.minimobile;
public final class NativeBridge {
 public static int running,exitFlag,starts,stops,ticks,keys,frames,mode;
 public static String error="",result="";
 public static String nativeStart(byte[] b,String d,String m){starts++;running=1;exitFlag=0;error="";return "";}
 public static void nativeStop(){stops++;running=0;exitFlag=0;}
 public static int nativeRunning(){return running;} public static int nativeExitedByTitle(){return exitFlag;}
 public static String nativeLastError(){return error;}
 public static String nativeTick(int n){ticks++;if(mode!=0){running=0;exitFlag=mode==1?1:0;}return result;}
 public static void nativeKey(int n,int d){keys++;if(mode!=0){running=0;exitFlag=mode==1?1:0;}}
 public static short[] nativeFrame(){frames++;return null;}
 public static byte[] nativePollOutput(){return null;} public static byte[] nativeRenderAudio(int n){return null;}
 public static void nativeSetSpeed(float f){} public static void nativeSetTouch(int n){}
 public static int nativeSleepHintMs(){return -1;}
}'''
stubs['com/nokia/ultra/wie/SessionRegression.java'] = '''package com.nokia.ultra.wie;
import com.jjongjjongs.minimobile.NativeBridge;
import android.graphics.Bitmap;
import java.nio.file.*;
public final class SessionRegression {
 static int checks;
 static void check(boolean b,String m){checks++;if(!b)throw new AssertionError(m);}
 static WieCore load(String zip,String dir){
  NativeBridge.mode=0;NativeBridge.result="";NativeBridge.error="";
  WieCore core=new WieCore();check(core.load(zip,dir,240,320),"load");
  check(core.isRunning()&&!core.exitedByTitle(),"new run clears exit state");return core;
 }
 public static void main(String[] a)throws Exception {
  Path root=Path.of(a[0]);Path zip=root.resolve("package.zip");Files.write(zip,new byte[]{80,75,3,4});
  String dir=root.resolve("saves").toString();
  WieCore normal=load(zip.toString(),dir);Bitmap finalFrame=normal.frame();
  Files.writeString(Path.of(dir,"guest-save"),"progress");
  NativeBridge.mode=1;int starts=NativeBridge.starts;normal.tick();
  check(!normal.isRunning()&&normal.exitedByTitle(),"title exit is distinct terminal state");
  check(normal.getLastError().isEmpty(),"normal exit has no synthetic guest stopped error");
  int calls=NativeBridge.ticks,keys=NativeBridge.keys,frames=NativeBridge.frames;
  normal.tick();normal.input(1);check(normal.frame()==finalFrame,"retained terminal frame");
  check(NativeBridge.ticks==calls&&NativeBridge.keys==keys&&NativeBridge.frames==frames,"no stopped guest JNI work");
  check(normal.getLastError().isEmpty(),"post-exit calls preserve clean terminal state");
  check(NativeBridge.starts==starts,"no automatic restart loop");normal.close();
  check(!normal.exitedByTitle()&&!normal.isRunning(),"close clears title exit flag");
  check(Files.readString(Path.of(dir,"guest-save")).equals("progress"),"close retains guest data");
  check(normal.load(zip.toString(),dir,240,320),"explicit restart");
  check(normal.isRunning()&&!normal.exitedByTitle(),"restart clean state");normal.close();
  WieCore fault=load(zip.toString(),dir);NativeBridge.mode=2;NativeBridge.error="InvalidMemoryAccess(1234)";fault.tick();
  check(!fault.isRunning()&&!fault.exitedByTitle(),"fault is not normal exit");
  check(fault.getLastError().equals("InvalidMemoryAccess(1234)"),"native fault retained");fault.tick();fault.input(0);fault.frame();
  check(fault.getLastError().equals("InvalidMemoryAccess(1234)"),"terminal calls retain actual fault");fault.close();
  WieCore unknown=load(zip.toString(),dir);NativeBridge.mode=2;unknown.tick();
  check(!unknown.exitedByTitle()&&unknown.getLastError().contains("guest stopped"),"unexplained stop stays error");unknown.close();
  WieCore conflict=load(zip.toString(),dir);NativeBridge.mode=1;NativeBridge.error="explicit failure";conflict.tick();
  check(!conflict.exitedByTitle()&&conflict.getLastError().equals("explicit failure"),"error overrides title exit flag");conflict.close();
  WieCore keyed=load(zip.toString(),dir);NativeBridge.mode=1;keyed.input(1);
  check(keyed.exitedByTitle()&&keyed.getLastError().isEmpty(),"exit observed after key dispatch");keyed.close();
  System.out.println("WIE session regression: "+checks+" checks passed");
 }
}'''
with tempfile.TemporaryDirectory(prefix='wie-session-regression-') as temporary:
    root = Path(temporary)
    sources=[]
    for relative,text in stubs.items():
        file=root/relative;file.parent.mkdir(parents=True,exist_ok=True);file.write_text(text);sources.append(file)
    for name in ('WieCore.java','WieNative.java','WieKey.java','WieSpeedPolicy.java','WieTickPolicy.java','ReferenceAudio.java'):
        sources.append(MODULE/'src/main/java/com/nokia/ultra/wie'/name)
    subprocess.run(['javac','-encoding','UTF-8','-d',str(root/'classes'),*[str(x) for x in sources]],check=True)
    subprocess.run(['java','-cp',str(root/'classes'),'com.nokia.ultra.wie.SessionRegression',str(root)],check=True)
