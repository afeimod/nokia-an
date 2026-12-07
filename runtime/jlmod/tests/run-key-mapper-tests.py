#!/usr/bin/env python3
"""Run real handset/host key maps and Canvas callbacks on a tiny JVM host.

Compiles production KeyMapper, KeyModel, HandsetModel and KeyMap without edits.
Extracts the actual MainActivity Android map and Canvas key callbacks unchanged.
Android key events, collections and the Canvas event sink are deterministic
boundary doubles. This checks routing, not Android focus or real-device input.
"""
from pathlib import Path
import os
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[3]
APP = ROOT / 'app/src/main/java/com/nokia/ultra'
SRC = ROOT / 'runtime/jlmod/src/java'


def method(source, signature):
    pattern = r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\''
    clean = re.sub(pattern, lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), source)
    starts = [match.start() for match in re.finditer(re.escape(signature), clean)]
    if len(starts) != 1:
        raise AssertionError(f'Expected unique production method {signature}: {starts}')
    start = starts[0]
    depth = 0
    for end in range(clean.index('{', start), len(clean)):
        depth += (clean[end] == '{') - (clean[end] == '}')
        if depth == 0:
            return source[start:end + 1]
    raise AssertionError(f'Unclosed method {signature}')


canvas = (SRC / 'javax/microedition/lcdui/Canvas.java').read_text()
constants = '\n'.join(re.findall(r'public static final int \w+\s*=\s*-?\d+\s*;', canvas))
assert 'KEY_FIRE = -5;' in constants, 'Production Canvas constants not found'
callbacks = '\n'.join(method(canvas, signature) for signature in (
    'public boolean onKeyDown(int keyCode, KeyEvent event)',
    'public boolean onKeyUp(int keyCode, KeyEvent event)',
))
android_map = method((APP / 'MainActivity.java').read_text(), 'private int androidRuntimeKey(String key)')

STUBS = {
    'android/util/SparseIntArray.java': '''package android.util;
public class SparseIntArray {
 private final java.util.TreeMap<Integer,Integer> data=new java.util.TreeMap<>();
 public void put(int k,int v){data.put(k,v);} public void append(int k,int v){put(k,v);}
 public int get(int k){return get(k,0);} public int get(int k,int fallback){return data.getOrDefault(k,fallback);}
 public void delete(int k){data.remove(k);} public int size(){return data.size();}
 public int keyAt(int i){return (int)data.keySet().toArray()[i];}
 public int valueAt(int i){return (int)data.values().toArray()[i];}
}''',
    'androidx/collection/SparseArrayCompat.java': '''package androidx.collection;
public class SparseArrayCompat<T> {
 private final java.util.Map<Integer,T> data=new java.util.HashMap<>();
 public T get(int k){return data.get(k);} public void put(int k,T v){data.put(k,v);}
 public void remove(int k){data.remove(k);}
}''',
    'android/view/KeyCharacterMap.java': 'package android.view; public class KeyCharacterMap { public static final int COMBINING_ACCENT_MASK=0x7fffffff; }',
    'android/view/KeyEvent.java': '''package android.view;
public class KeyEvent {
 public static final int KEYCODE_UNKNOWN=0,KEYCODE_SOFT_LEFT=1,KEYCODE_SOFT_RIGHT=2,
 KEYCODE_BACK=4,KEYCODE_CALL=5,KEYCODE_ENDCALL=6,KEYCODE_0=7,KEYCODE_1=8,KEYCODE_2=9,
 KEYCODE_3=10,KEYCODE_4=11,KEYCODE_5=12,KEYCODE_6=13,KEYCODE_7=14,KEYCODE_8=15,
 KEYCODE_9=16,KEYCODE_STAR=17,KEYCODE_POUND=18,KEYCODE_DPAD_UP=19,KEYCODE_DPAD_DOWN=20,
 KEYCODE_DPAD_LEFT=21,KEYCODE_DPAD_RIGHT=22,KEYCODE_DPAD_CENTER=23,KEYCODE_SHIFT_LEFT=59,KEYCODE_ENTER=66,KEYCODE_DEL=67;
 private final boolean shift; private final int unicode,repeat;
 public KeyEvent(){this(false,0,0);} public KeyEvent(boolean s,int u,int r){shift=s;unicode=u;repeat=r;}
 public boolean isShiftPressed(){return shift;} public int getUnicodeChar(){return unicode;}
 public int getRepeatCount(){return repeat;}
}''',
    'com/google/gson/annotations/SerializedName.java': 'package com.google.gson.annotations; public @interface SerializedName { String value(); }',
    'ru/playsoftware/j2meloader/config/ProfileModel.java': '''package ru.playsoftware.j2meloader.config;
public class ProfileModel {
 public int keyCodesLayout; public android.util.SparseIntArray keyMappings;
 public java.util.List<javax.microedition.lcdui.keyboard.KeyModel> customKeys;
}''',
    'javax/microedition/lcdui/Canvas.java': '''package javax.microedition.lcdui;
import javax.microedition.lcdui.keyboard.KeyMapper;
import android.view.KeyEvent;
public class Canvas {
 %CONSTANTS%
 public interface Overlay { boolean keyPressed(int c);boolean keyRepeated(int c);boolean keyReleased(int c); }
 public Overlay overlay;
 public final java.util.List<String> events=new java.util.ArrayList<>();
 void postKeyPressed(int c){events.add("D"+c);} void postKeyRepeated(int c){events.add("R"+c);}
 void postKeyReleased(int c){events.add("U"+c);}
 %CALLBACKS%
}'''.replace('%CONSTANTS%', constants).replace('%CALLBACKS%', callbacks),
}

TEST = r'''package com.nokia.ultra;
import android.util.SparseIntArray;
import android.view.KeyEvent;
import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.keyboard.KeyMapper;
import ru.playsoftware.j2meloader.config.ProfileModel;
import java.util.*;
public class KeyMapperRegression {
 static int checks;
 static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
 static void equal(int actual,int wanted,String message){check(actual==wanted,message+": "+actual+" != "+wanted);}
 %ANDROID_MAP%
 static int converted(int code){return KeyMapper.convertAndroidKeyCode(code,new KeyEvent());}
 static void defaults(){KeyMapper.setKeyMapping(new ProfileModel());}
 static void pair(int code,int midp,String message){
  Canvas view=new Canvas();
  check(view.onKeyDown(code,new KeyEvent()),message+" down consumed");
  check(view.onKeyDown(code,new KeyEvent(false,0,1)),message+" repeat consumed");
  check(view.onKeyUp(code,new KeyEvent()),message+" up consumed");
  check(view.events.equals(Arrays.asList("D"+midp,"R"+midp,"U"+midp)),message+" paired events "+view.events);
 }
 public static void main(String[] args){
  defaults();
  equal(converted(KeyEvent.KEYCODE_DPAD_CENTER),Canvas.KEY_FIRE,"Android center maps to MIDP FIRE");
  equal(converted(KeyEvent.KEYCODE_ENTER),Canvas.KEY_FIRE,"Enter remains FIRE");
  pair(KeyEvent.KEYCODE_DPAD_CENTER,Canvas.KEY_FIRE,"center");
  pair(KeyEvent.KEYCODE_ENTER,Canvas.KEY_FIRE,"enter");
  equal(KeyMapper.getGameAction(Canvas.KEY_FIRE),Canvas.FIRE,"MIDP FIRE game action");
  equal(KeyMapper.getKeyCode(Canvas.FIRE),Canvas.KEY_FIRE,"canonical FIRE key");
  check("SELECT".equals(KeyMapper.getKeyName(Canvas.KEY_FIRE)),"FIRE name preserved");
  KeyMapperRegression host=new KeyMapperRegression();
  for(HandsetModel handset:HandsetModel.all()){
   float[] b=handset.keyBounds("OK",0,0);
   float x=(b[0]+b[2])/2f,y=(b[1]+b[3])/2f;
   for(float[] offset:new float[][]{{0,0},{-12,0},{12,0},{0,-12},{0,12}}){
    String key=handset.keyAt(x+offset[0],y+offset[1]);
    check("OK".equals(key),handset.id+" center hit "+key);
    int android=host.androidRuntimeKey(key);
    equal(android,KeyEvent.KEYCODE_DPAD_CENTER,handset.id+" host center");
    pair(android,Canvas.KEY_FIRE,handset.id+" handset center");
   }
  }
  String[] logical={"UP","DOWN","LEFT","RIGHT","SOFT_LEFT","SOFT_RIGHT","CLEAR","CALL","END","5","*","#"};
  int[] wanted={Canvas.KEY_UP,Canvas.KEY_DOWN,Canvas.KEY_LEFT,Canvas.KEY_RIGHT,Canvas.KEY_SOFT_LEFT,
   Canvas.KEY_SOFT_RIGHT,Canvas.KEY_CLEAR,Canvas.KEY_SEND,Canvas.KEY_END,Canvas.KEY_NUM5,Canvas.KEY_STAR,Canvas.KEY_POUND};
  for(int i=0;i<logical.length;i++){
   int android=host.androidRuntimeKey(logical[i]);
   equal(converted(android),wanted[i],logical[i]+" unchanged mapping");
   pair(android,wanted[i],logical[i]);
  }
  ProfileModel custom=new ProfileModel();custom.keyMappings=new SparseIntArray();
  custom.keyMappings.put(KeyEvent.KEYCODE_DPAD_CENTER,Canvas.KEY_NUM5);
  KeyMapper.setKeyMapping(custom);
  pair(KeyEvent.KEYCODE_DPAD_CENTER,Canvas.KEY_NUM5,"explicit center custom map wins");
  equal(converted(KeyEvent.KEYCODE_ENTER),Canvas.KEY_FIRE,"center override does not rewrite enter");
  defaults();
  custom=new ProfileModel();custom.keyMappings=new SparseIntArray();
  custom.keyMappings.put(KeyEvent.KEYCODE_ENTER,Canvas.KEY_SOFT_LEFT);
  KeyMapper.setKeyMapping(custom);
  equal(converted(KeyEvent.KEYCODE_DPAD_CENTER),Canvas.KEY_FIRE,"enter override does not rewrite center");
  equal(converted(KeyEvent.KEYCODE_ENTER),Canvas.KEY_SOFT_LEFT,"explicit enter custom map retained");
  defaults();
  equal(host.androidRuntimeKey("EDIT"),KeyEvent.KEYCODE_SHIFT_LEFT,"EDIT handset control maps to Android left shift");
   equal(converted(host.androidRuntimeKey("EDIT")),0,"EDIT does not invent a MIDP game key in default layout");
   Canvas editIgnored=new Canvas();
   check(!editIgnored.onKeyDown(host.androidRuntimeKey("EDIT"),new KeyEvent())
     && !editIgnored.onKeyUp(host.androidRuntimeKey("EDIT"),new KeyEvent())
     && editIgnored.events.isEmpty(),"default EDIT leaves Canvas event stream unchanged");
   float[] editBounds=HandsetModel.NGAGE_QD.keyBounds("EDIT",0,0);
   String editHit=HandsetModel.NGAGE_QD.keyAt((editBounds[0]+editBounds[2])/2f,(editBounds[1]+editBounds[3])/2f);
   check("EDIT".equals(editHit),"physical QD pencil region produces EDIT");
   equal(host.androidRuntimeKey(editHit),KeyEvent.KEYCODE_SHIFT_LEFT,"physical QD pencil uses host EDIT map");
   custom=new ProfileModel();custom.keyMappings=new SparseIntArray();
   custom.keyMappings.put(KeyEvent.KEYCODE_SHIFT_LEFT,Canvas.KEY_NUM5);KeyMapper.setKeyMapping(custom);
   pair(host.androidRuntimeKey("EDIT"),Canvas.KEY_NUM5,"explicit EDIT custom map remains available");
   defaults();
   equal(converted(host.androidRuntimeKey("EDIT")),0,"reset clears EDIT custom game mapping");
   equal(KeyMapper.convertAndroidKeyCode(KeyEvent.KEYCODE_DPAD_CENTER,new KeyEvent(true,'X',0)),'X',"shift unicode fallback unchanged");
  equal(converted(KeyEvent.KEYCODE_UNKNOWN),0,"unknown non-character key remains ignored");
  Canvas ignored=new Canvas();check(!ignored.onKeyDown(KeyEvent.KEYCODE_UNKNOWN,new KeyEvent())&&ignored.events.isEmpty(),"unknown down not delivered");
  Canvas overlay=new Canvas();final List<String> seen=new ArrayList<>();
  overlay.overlay=new Canvas.Overlay(){
   public boolean keyPressed(int c){seen.add("D"+c);return true;}
   public boolean keyRepeated(int c){seen.add("R"+c);return true;}
   public boolean keyReleased(int c){seen.add("U"+c);return true;}
  };
  overlay.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER,new KeyEvent());
  overlay.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER,new KeyEvent(false,0,2));
  overlay.onKeyUp(KeyEvent.KEYCODE_DPAD_CENTER,new KeyEvent());
  check(seen.equals(Arrays.asList("D-5","R-5","U-5"))&&overlay.events.isEmpty(),"existing overlay owns mapped center");
  System.out.println("Key mapper regression passed: "+checks+" checks");
 }
}'''.replace('%ANDROID_MAP%', android_map)


def java_tools():
    for value in (os.environ.get('NOKIA_TEST_JAVA_HOME'), os.environ.get('JAVA_HOME'),
                  '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'):
        if value:
            home=Path(value)
            if (home/'bin/javac').is_file() and (home/'bin/java').is_file():
                return str(home/'bin/javac'),str(home/'bin/java')
    javac,java=shutil.which('javac'),shutil.which('java')
    if not javac or not java:
        raise SystemExit('A JDK is required; set NOKIA_TEST_JAVA_HOME or JAVA_HOME.')
    return javac,java


def main():
    javac,java=java_tools()
    with tempfile.TemporaryDirectory(prefix='nokia-key-mapper-') as temporary:
        tmp=Path(temporary)
        sources=[]
        for name,content in STUBS.items():
            path=tmp/name
            path.parent.mkdir(parents=True,exist_ok=True)
            path.write_text(content)
            sources.append(str(path))
        test=tmp/'com/nokia/ultra/KeyMapperRegression.java'
        test.parent.mkdir(parents=True,exist_ok=True)
        test.write_text(TEST)
        sources.append(str(test))
        sources += [str(SRC/f'javax/microedition/lcdui/keyboard/{name}.java') for name in ('KeyMapper','KeyModel')]
        sources += [str(APP/f'{name}.java') for name in ('HandsetModel','KeyMap')]
        subprocess.run([javac,'-d',str(tmp/'classes'),*sources],check=True)
        subprocess.run([java,'-cp',str(tmp/'classes'),'com.nokia.ultra.KeyMapperRegression'],check=True,timeout=15)


if __name__=='__main__':
    main()
