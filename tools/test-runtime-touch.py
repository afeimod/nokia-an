#!/usr/bin/env python3
"""Extract real MainActivity runtime touch/feedback methods and run them without Gradle.

Pass --n88 to run just the N88 touch and alias contracts.
Uses production handset geometry, TaskSession, TaskPolicy, PowerButton and motion curves.
Only Android surfaces, clocks, native/Java event sinks, and unrelated host UIs are doubles.
The Shell onDraw method is real; a renderer spy records physical anchors and strengths.
"""
from pathlib import Path
import hashlib
import os
import sys
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / 'app/src/main/java/com/nokia/ultra'
SOURCE = (JAVA / 'MainActivity.java').read_text()


def masked(text):
    pattern = r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\''
    return re.sub(pattern, lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), text)


def block(text, signature):
    clean = masked(text)
    positions = [m.start() for m in re.finditer(re.escape(signature), clean)]
    if len(positions) != 1:
        raise AssertionError(f'Expected unique production declaration: {signature}; found {positions}')
    start = positions[0]
    opening = clean.index('{', start)
    depth = 0
    for end in range(opening, len(clean)):
        depth += (clean[end] == '{') - (clean[end] == '}')
        if depth == 0:
            return text[start:end + 1]
    raise AssertionError(f'Unclosed declaration: {signature}')


ROOT_METHODS = [
    'private boolean isRuntimeForeground()',
    'private boolean runtimeKey(String key, boolean down)',
    'private int nativeKey(String key)',
    'private int androidRuntimeKey(String key)',
    'private void releaseRuntimeInput()',
]
SHELL_METHODS = [
    'String touchKeyAt(float x, float y)',
    'private boolean isDirectionKey(String key)',
    'private boolean changedCap(String key, float startX, float startY, float x, float y)',
    'private boolean runtimeTouchHeld(String key)',
    'private boolean dispatchRuntimeContact(String key, boolean down)',
    'private void moveTouchContacts(MotionEvent event, Map<Integer, String> keys,',
    'private void beginDirectionHold(String key, float x, float y, int pointer)',
    'private void dispatchHostDirection(String key)',
    'private boolean canBeginRuntimeTouch(String key)',
    'private void beginRuntimeTouch(MotionEvent event, int index)',
    'private void releaseRuntimeTouch(int pointer)',
    'private void releaseRuntimeTouches()',
    'private boolean handleRuntimeTouch(MotionEvent event)',
    'public boolean onTouchEvent(android.view.MotionEvent e)',
    'void beginHold(String key, float x, float y)',
    'void cancelHold()',
    'void cancelHold(boolean releaseExternal)',
    'void endHold(boolean activate)',
    'void resetFeedback()',
    'void pulse(String key)',
    'private void pulseAt(String key, float[] point, Long started)',
    'private boolean physicalTouchHeld(String key, float[] bounds,',
    'private boolean physicalTouchHeld(String key, float[] bounds)',
    'private boolean physicalPadHeld(String key, Map<Integer, String> keys,',
    'private boolean browserComponentHeld(String component, int exceptPointer)',
    'private boolean dispatchBrowserContact(String key, boolean down, int pointer)',
    'private void drawTouchReleases(Canvas canvas, Bitmap image, long now)',
    'private void drawTouchFeedback(Canvas canvas, Bitmap image, String key, float[] point, float amount)',
    'private void drawRocker(Canvas canvas, Bitmap image, String key, float amount)',
    'private void drawPressedKey(Canvas canvas, Bitmap image, String key, float amount)',
    'protected void onDraw(Canvas canvas)',
    'private boolean canBeginBrowserTouch(String key)',
    'private void beginBrowserTouch(MotionEvent event, int index)',
    'private boolean handleBrowserTouch(MotionEvent event)',
    'private void releaseBrowserTouch(int pointerId)',
    'private void releaseBrowserTouches()',
    'private void releaseBrickTouch(int pointer)',
    'private void releaseBrickTouches()',
    'private void releaseMrpTouch(int pointer)',
    'private void releaseMrpTouches()',
]
key_method = block(SOURCE, 'private void key(String key)')
key_preamble = key_method[key_method.index('{') + 1:key_method.index('    if (taskSwitcherOpen)')]
root_methods = block(SOURCE, 'private interface TouchContactAction') + '\n' + '\n'.join(block(SOURCE, signature) for signature in ROOT_METHODS)
shell_source = block(SOURCE, 'private final class Shell extends ViewGroup')
shell_methods = '\n'.join(block(shell_source, signature) for signature in SHELL_METHODS)
shell_fields = shell_source[shell_source.index('final PowerButton power ='):shell_source.index('final Runnable hold =')]
callbacks = '\n'.join(block(shell_source, signature) + ';' for signature in ['final Runnable hold =', 'final Runnable endPowerHold =', 'final Runnable menuHold ='])

MOTION = r'''
package android.view;
public final class MotionEvent {
 public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,ACTION_POINTER_DOWN=5,ACTION_POINTER_UP=6;
 final int action,index;final int[] ids;final float[] xs,ys;
 public MotionEvent(int action,int index,int[] ids,float[] xs,float[] ys){this.action=action;this.index=index;this.ids=ids;this.xs=xs;this.ys=ys;}
 public int getActionMasked(){return action;}public int getActionIndex(){return index;}
 public int getPointerId(int i){return ids[i];}public int findPointerIndex(int id){for(int i=0;i<ids.length;i++)if(ids[i]==id)return i;return -1;}
 public float getX(){return xs[0];}public float getY(){return ys[0];}public float getX(int i){return xs[i];}public float getY(int i){return ys[i];}
}
'''
EMULATOR = r'''
package com.github.eka2l1.emu;
public final class Emulator {
 public static final java.util.List<String> events=new java.util.ArrayList<>();
 public static final java.util.Set<Integer> held=new java.util.HashSet<>();
 public static void pressKey(int code,int action){boolean down=action==0;
 if(down&&!held.add(code))throw new AssertionError("duplicate native down "+code);
 if(!down&&!held.remove(code))throw new AssertionError("native up without down "+code);
 events.add((down?"D":"U")+code);}
 public static void reset(){events.clear();held.clear();}
}
'''
HOST = r'''
package com.nokia.ultra;
import java.util.*;import android.view.MotionEvent;
import com.github.eka2l1.emu.Emulator;
final class Bitmap {}
final class Paint {Paint(int flags){}void setColor(int c){}}
final class Color {static final int BLACK=0xff000000,WHITE=-1;}
final class Rect {Rect(int l,int t,int r,int b){}}
final class Canvas {void drawColor(int c){}void save(){}void restore(){}void translate(float x,float y){}void scale(float x,float y){}void drawBitmap(Bitmap b,Object s,Rect d,Paint p){}}
final class HandsetSkinRenderer {
 static record Draw(String key,float x,float y,float amount,float[] bounds){}
 final List<Draw> draws=new ArrayList<>();
 void drawFeedback(Canvas c,Bitmap b,HandsetModel m,String k,float x,float y,float amount){
 if(amount>0&&k!=null&&!k.isEmpty())draws.add(new Draw(k,x,y,amount,m.keyBounds(k,x,y)));}
}
final class EditText {}
final class Browser {final List<String> events=new ArrayList<>();final Set<String> held=new HashSet<>();
 boolean hasHandsetMapping(String k){return Arrays.asList("UP","DOWN","LEFT","RIGHT","OK","5","8","*","#","SOFT_LEFT").contains(k);}
 boolean dispatchHandsetKey(String k,boolean d){check(d?held.add(k):held.remove(k),"browser balanced ownership "+k);events.add((d?"D":"U")+k);return true;}
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}}
public final class MainActivity {
 boolean isV5Handset(){return false;} boolean showVirtualKeys(){return false;} int lcdContentWidth(){return 352;}int lcdContentHeight(){return 416;}
 static class Mock {String getString(String k,String d){return d;}float getScaleX(){return 1;}float getScaleY(){return 1;}float getTranslationX(){return 0;}float getTranslationY(){return 0;}}
 Mock getPreferences(int i){return new Mock();}Mock lcd=new Mock();int lcdRotation; String gameLayoutId="";boolean gameLayoutVisible;Object mrpGame,brickGame;
 static class PortableGamesPage{void releaseKeys(){}boolean handleKey(String s,boolean b,String a){return false;}}PortableGamesPage portableGames;int portableTapSerial;
 static class AudioManager { static int STREAM_MUSIC,ADJUST_RAISE,ADJUST_LOWER,FLAG_SHOW_UI;void adjustStreamVolume(int a,int b,int c){}} int AUDIO_SERVICE; Object getSystemService(int x){return null;}
 void back(){}void home(){}void cancelMenuNavigation(){}boolean beginMenuNavigation(String s,String d){return false;}
 static final class SystemClock {static long now=100;static long uptimeMillis(){return now;}}
 static final class KeyEvent {
 static final int KEYCODE_UNKNOWN=0,KEYCODE_0=7,KEYCODE_STAR=17,KEYCODE_POUND=18,KEYCODE_DPAD_UP=19,KEYCODE_DPAD_DOWN=20,
 KEYCODE_DPAD_LEFT=21,KEYCODE_DPAD_RIGHT=22,KEYCODE_DPAD_CENTER=23,KEYCODE_SOFT_LEFT=1,KEYCODE_SOFT_RIGHT=2,
 KEYCODE_DEL=67,KEYCODE_SHIFT_LEFT=59,KEYCODE_CALL=5,KEYCODE_ENDCALL=6;
 }
 static class ViewGroup {int invalidates,animations,clicks;boolean onTouchEvent(MotionEvent e){return false;}
 boolean performClick(){clicks++;return true;}protected void onDraw(Canvas c){}void invalidate(){invalidates++;}void postInvalidateOnAnimation(){animations++;}}
 static final class Handler {
 static record Pending(Runnable action,long due){}final List<Pending> pending=new ArrayList<>();
 void postDelayed(Runnable r,long delay){pending.add(new Pending(r,SystemClock.now+delay));}
 void removeCallbacks(Runnable r){pending.removeIf(p->p.action==r);}
 void advance(long ms){long target=SystemClock.now+ms;while(true){Pending next=null;for(Pending p:pending)if(p.due<=target&&(next==null||p.due<next.due))next=p;
 if(next==null)break;pending.remove(next);SystemClock.now=next.due;next.action.run();}SystemClock.now=target;}
 }
 static final class Media {boolean handleKey(String k,boolean d){return false;}}
 final Handler handler=new Handler();final Map<String,Bitmap> assets=new HashMap<>();
 HandsetModel handset=HandsetModel.NGAGE_QD;
 boolean powered=true,booting,taskSwitcherOpen,nativeRunning=true,javaRunning,nativeLaunchReady=true;
 String activeTaskId="runtime",runtimeHeld="",browserHeld="",mediaHeld="",brickHeld="";
 Object overlay;Media mediaPanel;Browser browser,flashPlayer;
 final Set<String> runtimePressedKeys=new LinkedHashSet<>();final Map<Integer,EditText> javaEditorHandsetKeys=new HashMap<>();
 final Map<String,TaskSession> taskSessions=new HashMap<>();final List<String> javaEvents=new ArrayList<>(),commands=new ArrayList<>(),otherEvents=new ArrayList<>();
 final Set<Integer> javaHeld=new HashSet<>();EditText editor;int runtimeMenus,powerMenus,taskSwitches,sounds,haptics,boots,standbyCommands;
 final Shell shell;
 MainActivity(){SystemClock.now=100;Emulator.reset();taskSessions.put(activeTaskId,new TaskSession(activeTaskId,TaskSession.Kind.SYMBIAN,"runtime"));
 for(HandsetModel model:HandsetModel.all())assets.put(model.assetName,new Bitmap());shell=new Shell();}
 void javaMode(){nativeRunning=false;javaRunning=true;taskSessions.put(activeTaskId,new TaskSession(activeTaskId,TaskSession.Kind.JAVA,"runtime"));}
 EditText getInlineTextInputEditor(){return editor;}
 boolean dispatchInlineTextInputKey(int code,boolean down){if(editor==null)return false;if(down)inlineKeyDown(code);else inlineKeyUp(code);return true;}
 void inlineKeyDown(int code){if(!javaHeld.add(code))throw new AssertionError("duplicate Java down");javaEvents.add("D"+code);}
 void inlineKeyUp(int code){if(!javaHeld.remove(code))throw new AssertionError("unowned Java up");javaEvents.add("U"+code);}
 boolean brickKey(String key,boolean down){return false;}
 boolean brickKey(String key,boolean down,String owner){otherEvents.add("brick:"+owner+":"+(down?"D":"U")+key);return true;}
 boolean mrpKey(String key,boolean down,String owner){otherEvents.add("mrp:"+owner+":"+(down?"D":"U")+key);return true;}
 boolean browserKey(String key,boolean down){return false;}
 void playKeySound(){sounds++;}void keyHaptic(boolean strong){haptics++;}
 void startBoot(){boots++;powered=true;booting=true;}
 void runtimeExitMenu(){runtimeMenus++;overlay=new Object();shell.cancelHold();}
 void powerMenu(){powerMenus++;overlay=new Object();shell.cancelHold();}
 void showTaskSwitcher(){taskSwitches++;taskSwitcherOpen=true;shell.cancelHold();}
 void endToStandby(){standbyCommands++;shell.cancelHold();releaseRuntimeInput();}
 void key(String key){/*KEY_PREAMBLE*/commands.add(key);if(key.equals("MENU"))runtimeKey(key,true);}
 /*ROOT_METHODS*/
 final class Shell extends ViewGroup {
 final Paint paint=new Paint(3);
 /*SHELL_FIELDS*/
 /*CALLBACKS*/
 Shell(){scale=.75f;ox=17.25f;oy=31.5f;}
 boolean canBeginPortableTouch(String k){return false;}void beginPortableTouch(MotionEvent e,int i){throw new AssertionError();}boolean handlePortableTouch(MotionEvent e){throw new AssertionError();}void releasePortableTouches(){}
 boolean canBeginMrpTouch(String key){return false;}void beginMrpTouch(MotionEvent e,int i){throw new AssertionError("unexpected mrp begin");}
 boolean handleMrpTouch(MotionEvent e){throw new AssertionError("unexpected mrp route");}
 boolean canBeginBrickTouch(String key){return false;}void beginBrickTouch(MotionEvent e,int i){throw new AssertionError("unexpected brick begin");}
 boolean handleBrickTouch(MotionEvent e){throw new AssertionError("unexpected brick route");}
 
 
 /*SHELL_METHODS*/
 }
 static int checks,contracts;static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
 static void run(String name,Runnable body){body.run();contracts++;System.out.println("PASS "+name);}
 static void near(float actual,float expected,String why){check(Math.abs(actual-expected)<.001f,why+": "+actual+" != "+expected);}
 static void events(String... expected){check(Emulator.events.equals(Arrays.asList(expected)),"native events "+Emulator.events+" != "+Arrays.toString(expected));}
 static float[] point(String key){return switch(key){
 case "UP"->new float[]{321,290};case "LEFT"->new float[]{242,365};case "RIGHT"->new float[]{401,365};case "DOWN"->new float[]{321,438};
 case "OK","OK_CHECK"->new float[]{451,523};case "SOFT_LEFT"->new float[]{435,735};case "SOFT_PADDLE"->new float[]{310,535};
 case "SOFT_RIGHT"->new float[]{1260,731};case "MENU"->new float[]{355,641};case "CALL"->new float[]{351,756};case "POWER"->new float[]{1405,760};
 case "CLEAR"->new float[]{1340,184};case "EDIT"->new float[]{1255,214};case "5"->new float[]{1380,417};case "1"->new float[]{1245,308};
 case ""->new float[]{800,400};case "END"->new float[]{790,620};default->throw new AssertionError("unknown fixture "+key);};}
 void event(int action,int index,int[] ids,String... keys){float[] xs=new float[ids.length],ys=new float[ids.length];check(ids.length==keys.length,"fixture pointer count");
 for(int i=0;i<ids.length;i++){float[] p=point(keys[i]);xs[i]=shell.ox+p[0]*shell.scale;ys[i]=shell.oy+p[1]*shell.scale;}
 check(shell.onTouchEvent(new MotionEvent(action,index,ids,xs,ys))||action==0&&keys[0].isEmpty(),"event consumed");}
 void down(int id,String key){event(0,0,new int[]{id},key);}void up(int id,String key){event(1,0,new int[]{id},key);}
 void chord(){down(11,"LEFT");event(5,1,new int[]{11,47},"LEFT","5");}
 void clean(){check(shell.runtimeTouchKeys.isEmpty()&&shell.runtimeTouchPressTimes.isEmpty()&&shell.runtimeTouchPositions.isEmpty(),"runtime maps clean");
 check(!shell.runtimeTouchGesture&&shell.runtimeEscapePointer==-1&&!shell.holding&&shell.pressed.isEmpty(),"gesture/hold clean");
  check(shell.runtimeDirectionPointers.isEmpty()&&shell.browserDirectionPointers.isEmpty()&&shell.holdPointer==-1&&!shell.directionHoldGesture,"direction capture clean");
 check(runtimeHeld.isEmpty()&&runtimePressedKeys.isEmpty()&&Emulator.held.isEmpty()&&javaHeld.isEmpty(),"logical keys clean");
 check(handler.pending.isEmpty(),"hold callbacks clean");}
 List<HandsetSkinRenderer.Draw> render(){shell.skinRenderer.draws.clear();shell.onDraw(new Canvas());return new ArrayList<>(shell.skinRenderer.draws);}
 HandsetSkinRenderer.Draw drawnAt(String key,String physical){float[] p=point(physical);float[] bounds=handset.keyBounds(key,p[0],p[1]);
 for(HandsetSkinRenderer.Draw d:render())if(d.key().equals(key)&&Arrays.equals(d.bounds(),bounds))return d;throw new AssertionError("missing physical draw "+physical);}
 void settle(){handler.advance(HandsetPressMotion.RELEASE_MILLIS);render();check(shell.touchReleases.isEmpty(),"all release frames expire");}
 static void bounds(HandsetSkinRenderer.Draw draw,HandsetModel model,String key,String physical){float[] p=point(physical);
 check(Arrays.equals(draw.bounds(),model.keyBounds(key,p[0],p[1])),"physical bounds "+physical);near(draw.x(),p[0],"source anchor x");near(draw.y(),p[1],"source anchor y");}
 public static void main(String[] args){
 run("N88 keypad aliases have separate animation and share only one logical hold",()->{
 int[][] pairs={{660,1276,450,1650,53},{772,1279,450,1743,56},{661,1380,180,1836,42},{772,1380,700,1836,127}};
 for(int[] pair:pairs)for(boolean browser:new boolean[]{false,true})for(int first:new int[]{0,1}){
 MainActivity h=new MainActivity();h.handset=HandsetModel.N88;if(browser){h.nativeRunning=false;h.browser=new Browser();}
 float[][] points={{pair[0],pair[1]},{pair[2],pair[3]}};int[] ids={11,45};String key=h.handset.keyAt(pair[0],pair[1]);
 h.eventAt(0,0,new int[]{11},points);h.handler.advance(100);h.eventAt(5,1,ids,points);h.handler.advance(20);
 List<HandsetSkinRenderer.Draw> held=h.render();check(held.size()==2,"both caps held");check(!Arrays.equals(held.get(0).bounds(),held.get(1).bounds()),"distinct cap bounds");
 near(held.get(0).amount(),1,"first held");near(held.get(1).amount(),HandsetPressMotion.pressAmount(20),"second pressed");
 h.eventAt(6,first,ids,points);if(browser)check(h.browser.events.equals(List.of("D"+key)),"browser held");else events("D"+pair[4]);
 check(h.render().size()==2,"released and held caps drawn");h.handler.advance(210);check(h.render().size()==1,"one cap held");
 h.eventAt(1,0,new int[]{ids[1-first]},new float[][]{points[1-first]});if(browser)check(h.browser.events.equals(List.of("D"+key,"U"+key)),"browser final release");else events("D"+pair[4],"U"+pair[4]);h.clean();h.settle();}});
 run("N88 shared axis",()->{MainActivity h=new MainActivity();h.handset=HandsetModel.N88;
 float[][] points={{120,1320},{370,1250}};h.eventAt(0,0,new int[]{2},points);h.eventAt(5,1,new int[]{2,4},points);events("D14","D16");
 h.eventAt(6,0,new int[]{2,4},points);events("D14","D16");h.eventAt(1,0,new int[]{4},new float[][]{points[1]});events("D14","D16","U16","U14");h.clean();h.settle();});
 run("N88 left cross diagonal dispatches both directions and releases cleanly",()->{
 for(float[] p:new float[][]{{150,1280},{236,1280},{150,1362},{236,1362}}){
 MainActivity h=new MainActivity();h.handset=HandsetModel.N88;
 String key=h.handset.keyAt(p[0],p[1]);check(EightWayDirectionPolicy.isChord(key),"cross corner gives diagonal "+key);
 check(h.handset.wholePadFeedback(key)&&Arrays.equals(h.handset.feedbackBounds(key,p[0],p[1]),h.handset.feedbackBounds("UP",192,1321)),"cross animates as one rigid rocker");
 h.eventAt(0,0,new int[]{9},new float[][]{p});
 if(key.equals("UP+LEFT"))events("D16","D14");else if(key.equals("UP+RIGHT"))events("D16","D15");else if(key.equals("DOWN+LEFT"))events("D17","D14");else events("D17","D15");
 h.eventAt(1,0,new int[]{9},new float[][]{p});h.clean();h.settle();
 }
 });
 run("N88 host diagonal routes both axes",()->{
 for(String[] fixture:new String[][]{{"UP+LEFT","UP","LEFT"},{"UP+RIGHT","UP","RIGHT"},{"DOWN+LEFT","DOWN","LEFT"},{"DOWN+RIGHT","DOWN","RIGHT"}}){
 MainActivity h=new MainActivity();h.handset=HandsetModel.N88;h.nativeRunning=false;
 float[] p=switch(fixture[0]){case "UP+LEFT"->new float[]{150,1280};case "UP+RIGHT"->new float[]{236,1280};case "DOWN+LEFT"->new float[]{150,1362};default->new float[]{236,1362};};
 check(h.handset.keyAt(p[0],p[1]).equals(fixture[0]),"host cross maps "+fixture[0]);h.eventAt(0,0,new int[]{12},new float[][]{p});
 check(h.commands.equals(Arrays.asList(fixture[1],fixture[2])),"host receives both "+fixture[0]);h.eventAt(1,0,new int[]{12},new float[][]{p});h.clean();h.settle();
 }});
 run("N88 alias slide cancels",()->{MainActivity h=new MainActivity();h.handset=HandsetModel.N88;
 h.eventAt(0,0,new int[]{2},new float[][]{{660,1276}});h.eventAt(2,0,new int[]{2},new float[][]{{450,1650}});events("D53","U53");
 h.eventAt(1,0,new int[]{2},new float[][]{{450,1650}});events("D53","U53");h.clean();h.settle();});
 run("N88 power on and cancel",()->{for(boolean cancel:new boolean[]{true,false}){MainActivity h=new MainActivity();h.handset=HandsetModel.N88;h.powered=false;float[][] points={{701,1465}};h.eventAt(0,0,new int[]{2},points);h.handler.advance(999);check(h.boots==0,"not early");if(cancel)h.eventAt(2,0,new int[]{2},new float[][]{{500,1500}});h.handler.advance(50);check(h.boots==(cancel?0:1),"boot count");h.eventAt(1,0,new int[]{2},points);h.clean();}});
 run("N88 rotated rocker and cancellation",()->{MainActivity h=new MainActivity();h.handset=HandsetModel.N88;h.gameLayoutId="a";h.gameLayoutVisible=true;h.lcdRotation=90;
 float[][] points={{530,1250}};h.eventAt(0,0,new int[]{11},points);events("D16","D14");h.handler.advance(100);check(Arrays.equals(h.render().get(0).bounds(),h.handset.keyBounds("UP+RIGHT",530,1250)),"physical feedback");h.eventAt(3,0,new int[]{11},points);events("D16","D14","U16","U14");h.clean();h.settle();});
 if(args.length==0){
 run("external and touch ownership preserve one down until final release or cancellation",()->{
 for(boolean externalFirst:new boolean[]{false,true})for(boolean touchReleasesFirst:new boolean[]{false,true}){
 MainActivity h=new MainActivity();
 if(externalFirst){h.shell.externalRuntimeKeys.put("7:21","LEFT");h.runtimeKey("LEFT",true);h.down(1,"LEFT");}
 else {h.down(1,"LEFT");h.shell.externalRuntimeKeys.put("7:21","LEFT");}
 events("D14");if(touchReleasesFirst){h.up(1,"LEFT");events("D14");}
 h.shell.cancelHold();events("D14","U14");h.clean();check(h.shell.externalRuntimeKeys.isEmpty(),"external owners cleared");
 }});
 run("cancel releases every external MRP brick and joystick owner",()->{
 MainActivity h=new MainActivity();ExternalGamepad pad=new ExternalGamepad();pad.update(-1,1,0,0);h.shell.gamepads.put(7,pad);
 for(String key:new String[]{"UP","DOWN","LEFT","RIGHT"}){h.shell.externalMrpKeys.put("7:"+key,key);h.shell.externalBrickKeys.put("8:"+key,key);}
 h.shell.cancelHold();check(h.otherEvents.size()==8,"all external route releases dispatched");
 for(String key:new String[]{"UP","DOWN","LEFT","RIGHT"}){
 check(h.otherEvents.contains("mrp:physical:7:"+key+":U"+key),"MRP release "+key);
 check(h.otherEvents.contains("brick:physical:8:"+key+":U"+key),"brick release "+key);}
 check(h.shell.externalMrpKeys.isEmpty()&&h.shell.externalBrickKeys.isEmpty()&&h.shell.gamepads.isEmpty(),"all source registries cleared");
 check(pad.horizontal()==0&&pad.vertical()==0,"joystick axes reset");h.shell.cancelHold();check(h.otherEvents.size()==8,"repeated cancel emits no releases");
 });
 run("Flash touch holds chords aliases and cancellation without timer pulses",()->{
 MainActivity h=new MainActivity();h.nativeRunning=false;h.flashPlayer=new Browser();h.chord();
 check(h.flashPlayer.events.equals(Arrays.asList("DLEFT","D5")),"Flash chord down");h.handler.advance(1500);
 check(h.flashPlayer.events.size()==2,"Flash keys stay held beyond pulse interval");
 h.event(6,0,new int[]{11,47},"LEFT","5");check(h.flashPlayer.held.equals(new HashSet<>(Arrays.asList("5"))),"Flash separate release");
 h.shell.cancelHold();check(h.flashPlayer.events.equals(Arrays.asList("DLEFT","D5","ULEFT","U5"))&&h.flashPlayer.held.isEmpty(),"Flash cancel releases final owner");
 h=new MainActivity();h.nativeRunning=false;h.flashPlayer=new Browser();h.down(2,"SOFT_LEFT");h.event(5,1,new int[]{2,3},"SOFT_LEFT","SOFT_PADDLE");
 check(h.flashPlayer.events.equals(Arrays.asList("DSOFT_LEFT")),"Flash alias owns one down");h.event(6,0,new int[]{2,3},"SOFT_LEFT","SOFT_PADDLE");
 check(h.flashPlayer.events.size()==1,"Flash alias does not release early");h.up(3,"SOFT_PADDLE");check(h.flashPlayer.events.equals(Arrays.asList("DSOFT_LEFT","USOFT_LEFT")),"Flash final alias up");
 });
 run("distinct native keys hold until their separate ups",()->{
 MainActivity h=new MainActivity();h.chord();events("D14","D53");h.handler.advance(1500);events("D14","D53");
 check(h.render().size()==2,"both held keys drawn");h.event(6,0,new int[]{11,47},"LEFT","5");events("D14","D53","U14");
 check(h.shell.runtimeTouchKeys.get(47).equals("5"),"other pointer remains held");h.up(47,"5");events("D14","D53","U14","U53");h.clean();
 check(h.shell.touchReleases.size()==2,"two independent release records");check(h.render().size()==2,"both releases drawn");h.settle();});
 run("QD two physical SOFT_LEFT targets own one logical key and independent animation",()->{
 MainActivity h=new MainActivity();h.down(7,"SOFT_LEFT");h.handler.advance(20);h.event(5,1,new int[]{7,8},"SOFT_LEFT","SOFT_PADDLE");events("D164");
 check(h.shell.runtimeTouchPositions.size()==2&&h.shell.runtimeTouchPressTimes.size()==2,"two physical contacts tracked");h.handler.advance(10);
 bounds(h.drawnAt("SOFT_LEFT","SOFT_LEFT"),h.handset,"SOFT_LEFT","SOFT_LEFT");bounds(h.drawnAt("SOFT_LEFT","SOFT_PADDLE"),h.handset,"SOFT_LEFT","SOFT_PADDLE");
 h.handler.advance(90);h.event(6,0,new int[]{7,8},"SOFT_LEFT","SOFT_PADDLE");events("D164");
 check(h.shell.touchReleases.size()==1,"released bar recorded despite other SOFT_LEFT still held");check(h.render().size()==2,"bar release and separate paddle hold both drawn");
 bounds(h.drawnAt("SOFT_LEFT","SOFT_LEFT"),h.handset,"SOFT_LEFT","SOFT_LEFT");bounds(h.drawnAt("SOFT_LEFT","SOFT_PADDLE"),h.handset,"SOFT_LEFT","SOFT_PADDLE");
 h.up(8,"SOFT_PADDLE");events("D164","U164");h.clean();check(h.shell.touchReleases.size()==2,"both physical releases retained");h.settle();});
 run("same physical key retains depression until final pointer",()->{
 MainActivity h=new MainActivity();h.down(2,"OK_CHECK");h.event(5,1,new int[]{2,3},"OK_CHECK","OK_CHECK");h.handler.advance(100);
 h.event(6,0,new int[]{2,3},"OK_CHECK","OK_CHECK");events("D167");check(h.shell.touchReleases.isEmpty(),"no premature same-physical release");
 h.up(3,"OK_CHECK");events("D167","U167");check(h.shell.touchReleases.size()==1,"one final physical release");h.clean();h.settle();});
 run("release timing and strength belong to each physical contact",()->{
 MainActivity h=new MainActivity();h.down(2,"SOFT_LEFT");h.handler.advance(100);h.event(5,1,new int[]{2,3},"SOFT_LEFT","SOFT_PADDLE");h.handler.advance(10);
 h.event(6,0,new int[]{2,3},"SOFT_LEFT","SOFT_PADDLE");near(h.drawnAt("SOFT_LEFT","SOFT_LEFT").amount(),1,"long first contact full release");
 h.handler.advance(30);h.up(3,"SOFT_PADDLE");near(h.drawnAt("SOFT_LEFT","SOFT_PADDLE").amount(),HandsetPressMotion.pressAmount(40),"second contact independent press strength");
 near(h.drawnAt("SOFT_LEFT","SOFT_LEFT").amount(),HandsetPressMotion.releaseAmount(30),"first contact retains its own release time");
 h.handler.advance(180);check(h.render().size()==1,"first release expires without removing second");bounds(h.render().get(0),h.handset,"SOFT_LEFT","SOFT_PADDLE");h.clean();h.settle();});
 run("pointer IDs survive index reorder and missing-pointer move",()->{
 MainActivity h=new MainActivity();h.chord();h.event(2,0,new int[]{47,11},"5","LEFT");events("D14","D53");
 h.event(2,0,new int[]{47},"5");events("D14","D53","U14");h.up(47,"5");events("D14","D53","U14","U53");h.clean();h.settle();});
 run("direction slide releases old before new and returns left",()->{
 MainActivity h=new MainActivity();h.chord();h.event(2,0,new int[]{11,47},"RIGHT","5");events("D14","D53","U14","D15");
 h.event(2,0,new int[]{47,11},"5","LEFT");events("D14","D53","U14","D15","U15","D14");
 h.event(6,1,new int[]{47,11},"5","LEFT");h.up(47,"5");events("D14","D53","U14","D15","U15","D14","U14","U53");h.clean();h.settle();});
 run("direction neutral and OK release but retain reentry qualification",()->{
 for(String neutral:new String[]{"","OK","5"}){MainActivity h=new MainActivity();h.down(11,"LEFT");
 h.event(2,0,new int[]{11},neutral);events("D14","U14");check(h.shell.runtimeTouchKeys.isEmpty()&&h.shell.runtimeDirectionPointers.contains(11),"neutral keeps only direction qualification");
 h.event(2,0,new int[]{11},neutral);events("D14","U14");h.event(2,0,new int[]{11},"RIGHT");events("D14","U14","D15");h.up(11,"RIGHT");events("D14","U14","D15","U15");h.clean();h.settle();}});
 run("non-direction origin never retargets or resurrects",()->{
 for(String origin:new String[]{"5","OK"}){MainActivity h=new MainActivity();h.down(47,origin);int code=origin.equals("5")?53:167;
 h.event(2,0,new int[]{47},"RIGHT");events("D"+code,"U"+code);check(h.shell.runtimeDirectionPointers.isEmpty(),"non-direction has no direction qualification");
 h.event(2,0,new int[]{47},origin);h.event(2,0,new int[]{47},"LEFT");events("D"+code,"U"+code);h.up(47,"LEFT");h.clean();h.settle();}});
 run("neutral direction qualification ends on up cancel or missing pointer",()->{
 for(int finish:new int[]{1,3,6,2}){MainActivity h=new MainActivity();h.down(11,"LEFT");h.event(2,0,new int[]{11},"OK");
 if(finish==2){h.event(2,0,new int[]{47},"RIGHT");check(h.shell.runtimeDirectionPointers.isEmpty(),"missing neutral pointer loses qualification");h.up(47,"RIGHT");}
 else {h.event(finish,0,new int[]{11},"OK");if(finish==6)h.up(47,"RIGHT");}
 events("D14","U14");h.clean();h.settle();}});
 run("CANCEL releases all logical and physical contacts exactly once",()->{
 MainActivity h=new MainActivity();h.down(2,"SOFT_LEFT");h.event(5,1,new int[]{2,3},"SOFT_LEFT","SOFT_PADDLE");h.handler.advance(100);
 h.event(3,0,new int[]{2,3},"SOFT_LEFT","SOFT_PADDLE");events("D164","U164");check(h.shell.touchReleases.size()==2,"cancel retains both release animations");h.clean();
 h.event(3,0,new int[]{2},"SOFT_LEFT");events("D164","U164");h.clean();h.settle();});
 run("cancelHold clears runtime maps and owned keys without double up",()->{
 MainActivity h=new MainActivity();h.chord();h.handler.advance(50);h.shell.cancelHold();events("D14","D53","U14","U53");h.clean();
 h.shell.cancelHold();events("D14","D53","U14","U53");h.shell.resetFeedback();check(h.shell.touchReleases.isEmpty()&&h.render().isEmpty(),"reset removes all pending feedback");});
 run("repress same physical key supersedes its old release only",()->{
 MainActivity h=new MainActivity();h.down(7,"SOFT_LEFT");h.handler.advance(100);h.up(7,"SOFT_LEFT");h.down(8,"SOFT_PADDLE");h.handler.advance(20);
 check(h.render().size()==2,"other physical SOFT_LEFT release remains visible");h.event(5,1,new int[]{8,9},"SOFT_PADDLE","SOFT_LEFT");h.handler.advance(20);
 check(h.render().size()==2&&h.shell.touchReleases.isEmpty(),"same physical repress removes old release, not active duplicate");
 h.event(3,0,new int[]{8,9},"SOFT_PADDLE","SOFT_LEFT");events("D164","U164","D164","U164");h.clean();h.settle();});
 run("MENU short escape releases chord then opens runtime menu once",()->{
 MainActivity h=new MainActivity();h.chord();h.event(5,2,new int[]{11,47,99},"LEFT","5","MENU");events("D14","D53","U14","U53");
 check(h.shell.holding&&h.shell.runtimeEscapePointer==99,"menu escape capture");h.event(6,0,new int[]{11,47,99},"LEFT","5","MENU");
 check(h.commands.isEmpty(),"unrelated up cannot activate menu");h.handler.advance(100);h.up(99,"MENU");
 check(h.runtimeMenus==1&&h.commands.equals(Arrays.asList("MENU")),"short menu once");h.handler.advance(1000);check(h.taskSwitches==0,"short menu cancels hold callback");h.clean();});
 run("MENU long escape fires task switcher without short menu",()->{
 MainActivity h=new MainActivity();h.chord();h.event(5,2,new int[]{11,47,90},"LEFT","5","MENU");
 h.handler.advance(TaskPolicy.MENU_HOLD_MILLIS);check(h.taskSwitches==1,"long menu fired");h.up(90,"MENU");h.handler.advance(1000);
 check(h.taskSwitches==1&&h.runtimeMenus==0&&h.commands.isEmpty(),"no duplicate/short action after long menu");h.clean();});
 run("POWER short and long escape preserve power policy",()->{
 MainActivity h=new MainActivity();h.chord();h.event(5,2,new int[]{11,47,90},"LEFT","5","POWER");h.handler.advance(100);h.up(90,"POWER");
 check(h.powerMenus==0&&h.commands.equals(List.of("POWER")),"QD sends a short POWER command on release");h.clean();
 MainActivity c=new MainActivity();c.chord();c.event(5,2,new int[]{11,47,90},"LEFT","5","POWER");c.handler.advance(PowerButton.HOLD_MILLIS-1);
 check(c.powerMenus==0,"power never early");c.handler.advance(1);check(c.powerMenus==1,"power hold fired");c.up(90,"POWER");c.handler.advance(1000);
 check(c.powerMenus==1&&c.commands.isEmpty(),"long power consumed once");c.clean();});
 run("END escape releases guest chord and performs one host standby operation",()->{
 MainActivity h=new MainActivity();h.handset=HandsetModel.ULTRA;
 // Use real Ultra source coordinates for the END key; runtime chord uses direct source points.
 h.eventAt(0,0,new int[]{1},new float[][]{{174,1070}});h.eventAt(5,1,new int[]{1,2},new float[][]{{174,1070},{790,620}});
 events("D16","U16");check(h.shell.runtimeEscapePointer==2&&h.shell.runtimeHeldKey().isEmpty(),"host END capture after chord release");
 h.handler.advance(2000);h.eventAt(1,0,new int[]{2},new float[][]{{790,620}});events("D16","U16");check(h.commands.equals(List.of("END")),"END reaches host once without guest END");h.clean();});
 run("escape move-off, missing pointer and CANCEL cancel every timer",()->{
 for(String escape:new String[]{"MENU","POWER"})for(int mode=0;mode<3;mode++){
 MainActivity h=new MainActivity();h.chord();h.event(5,2,new int[]{11,47,70},"LEFT","5",escape);
 if(mode==0)h.event(2,0,new int[]{70},"RIGHT");else if(mode==1)h.event(2,0,new int[]{11},"LEFT");else h.event(3,0,new int[]{70},escape);
 h.handler.advance(2000);check(h.taskSwitches==0&&h.powerMenus==0&&h.commands.isEmpty(),"escape canceled without action");h.clean();}});
 run("EDIT uses real native pencil and Java SHIFT mapping",()->{
 MainActivity h=new MainActivity();check(h.nativeKey("EDIT")==0x12&&h.androidRuntimeKey("EDIT")==59,"production pencil/SHIFT codes");
 h.down(8,"EDIT");h.handler.advance(1000);events("D18");h.up(8,"EDIT");events("D18","U18");h.clean();
 MainActivity j=new MainActivity();j.javaMode();j.down(8,"EDIT");j.up(8,"EDIT");check(j.javaEvents.equals(Arrays.asList("D59","U59")),"Java SHIFT held/released");j.clean();
 MainActivity e=new MainActivity();e.javaMode();e.editor=new EditText();e.down(8,"EDIT");check(e.javaEditorHandsetKeys.size()==1,"inline editor owns pencil hold");e.up(8,"EDIT");
 check(e.javaEvents.equals(Arrays.asList("D59","U59"))&&e.javaEditorHandsetKeys.isEmpty(),"inline editor receives one SHIFT up");e.clean();});
 run("runtime touch gates and native not-ready consume without key residue",()->{
 MainActivity h=new MainActivity();check(h.shell.canBeginRuntimeTouch("OK"),"foreground runtime admitted");
 for(String key:new String[]{"","MENU","POWER","END","MEDIA"})check(!h.shell.canBeginRuntimeTouch(key),"gate "+key);
 h.powered=false;check(!h.shell.canBeginRuntimeTouch("OK"),"power gate");h.powered=true;h.booting=true;check(!h.shell.canBeginRuntimeTouch("OK"),"boot gate");h.booting=false;
 h.overlay=new Object();check(!h.shell.canBeginRuntimeTouch("OK"),"overlay gate");h.overlay=null;h.taskSwitcherOpen=true;check(!h.shell.canBeginRuntimeTouch("OK"),"task gate");h.taskSwitcherOpen=false;
 h.taskSessions.get(h.activeTaskId).background();check(!h.shell.canBeginRuntimeTouch("OK"),"background runtime gate");h.taskSessions.get(h.activeTaskId).foreground();
 h.nativeLaunchReady=false;h.down(5,"OK_CHECK");h.up(5,"OK_CHECK");events();h.clean();
 MainActivity inert=new MainActivity();inert.down(1,"");inert.clean();});
 run("all four real release methods retain their own physical anchors",()->{
 MainActivity h=new MainActivity();h.browser=new Browser();h.handler.advance(100);long start=SystemClock.now-100;
 h.browser.held.add("OK");h.shell.browserTouchKeys.put(1,"OK");h.shell.browserTouchPositions.put(1,point("OK_CHECK"));h.shell.browserTouchPressTimes.put(1,start);
 h.shell.mrpTouchKeys.put(2,"SOFT_LEFT");h.shell.mrpTouchPositions.put(2,point("SOFT_PADDLE"));h.shell.mrpTouchPressTimes.put(2,start);
 h.shell.brickTouchKeys.put(3,"5");h.shell.brickTouchPositions.put(3,point("5"));h.shell.brickTouchPressTimes.put(3,start);
 h.shell.releaseBrowserTouch(1);h.shell.releaseMrpTouch(2);h.shell.releaseBrickTouch(3);
 check(h.shell.touchReleases.size()==3&&h.render().size()==3,"browser/MRP/brick releases coexist");
 bounds(h.drawnAt("OK","OK_CHECK"),h.handset,"OK","OK_CHECK");bounds(h.drawnAt("SOFT_LEFT","SOFT_PADDLE"),h.handset,"SOFT_LEFT","SOFT_PADDLE");
 check(h.browser.events.equals(Arrays.asList("UOK")),"browser guest release once");
 check(h.otherEvents.equals(Arrays.asList("mrp:mrp-touch:2:USOFT_LEFT","brick:touch:3:U5")),"MRP/brick owner release once");
 check(h.shell.browserTouchPositions.isEmpty()&&h.shell.mrpTouchPositions.isEmpty()&&h.shell.brickTouchPositions.isEmpty(),"all physical maps clear");h.clean();h.settle();});
 run("browser duplicate direction pointers send first down and final up",()->{
 MainActivity h=new MainActivity();h.nativeRunning=false;h.browser=new Browser();h.down(7,"LEFT");h.event(5,1,new int[]{7,8},"LEFT","LEFT");
 check(h.browser.events.equals(Arrays.asList("DLEFT")),"browser first down only");h.event(2,0,new int[]{8,7},"LEFT","RIGHT");
 check(h.browser.events.equals(Arrays.asList("DLEFT","DRIGHT")),"other left owner suppresses premature up");h.event(2,0,new int[]{8,7},"RIGHT","RIGHT");
 check(h.browser.events.equals(Arrays.asList("DLEFT","DRIGHT","ULEFT")),"slide into held right emits no duplicate down");
 h.event(6,1,new int[]{8,7},"RIGHT","RIGHT");check(h.browser.held.equals(Collections.singleton("RIGHT")),"right held until final pointer");h.up(8,"RIGHT");
 check(h.browser.events.equals(Arrays.asList("DLEFT","DRIGHT","ULEFT","URIGHT")),"browser final up only");
 check(h.shell.browserTouchKeys.isEmpty()&&h.shell.browserTouchPositions.isEmpty()&&h.shell.browserTouchPressTimes.isEmpty()&&h.browser.held.isEmpty(),"browser maps clean");h.clean();h.settle();});
 run("browser direction neutral reentry and non-direction origin",()->{
 MainActivity h=new MainActivity();h.nativeRunning=false;h.browser=new Browser();h.down(7,"LEFT");h.event(2,0,new int[]{7},"OK");
 check(h.shell.browserDirectionPointers.contains(7)&&h.browser.held.isEmpty(),"browser neutral retains qualification without OK");h.event(2,0,new int[]{7},"RIGHT");h.up(7,"RIGHT");
 h.down(8,"5");h.event(2,0,new int[]{8},"LEFT");h.event(2,0,new int[]{8},"5");h.up(8,"5");
 check(h.browser.events.equals(Arrays.asList("DLEFT","ULEFT","DRIGHT","URIGHT","D5","U5")),"browser reentry only for direction origin");h.clean();h.settle();});
 run("fallback directions fire immediately and follow original pointer through reorder",()->{
 MainActivity h=new MainActivity();h.nativeRunning=false;h.down(11,"LEFT");
 check(h.commands.equals(Arrays.asList("LEFT"))&&h.shell.fired,"fallback down immediately invokes direction");
 h.event(5,1,new int[]{11,47},"LEFT","5");h.event(2,0,new int[]{47,11},"5","RIGHT");
 check(h.commands.equals(Arrays.asList("LEFT","RIGHT"))&&h.shell.holdPointer==11,"fallback tracks pointer ID rather than index zero");
 h.event(6,0,new int[]{47,11},"5","RIGHT");check(h.shell.holding,"unrelated pointer up preserves fallback hold");
 h.event(2,0,new int[]{11},"RIGHT");check(h.commands.size()==2,"stationary move emits no repeated command");
 h.event(2,0,new int[]{11},"LEFT");h.up(11,"LEFT");
 check(h.commands.equals(Arrays.asList("LEFT","RIGHT","LEFT")),"fallback returns left without duplicate command on release");h.clean();h.settle();});
 run("fallback neutral and OK retain qualification until original pointer ends",()->{
 for(String neutral:new String[]{"","OK","5"}){MainActivity h=new MainActivity();h.nativeRunning=false;h.down(11,"LEFT");
 h.event(2,0,new int[]{11},neutral);check(!h.shell.holding&&h.shell.directionHoldGesture&&h.shell.holdPointer==11,"fallback neutral retains original pointer only");
 h.event(2,0,new int[]{11},neutral);h.event(2,0,new int[]{11},"RIGHT");h.up(11,"RIGHT");
 check(h.commands.equals(Arrays.asList("LEFT","RIGHT")),"fallback reentry invokes only directions");h.clean();h.settle();}});
 run("fallback neutral cleanup and non-direction origins do not redirect",()->{
 for(int finish:new int[]{1,3,6,2}){MainActivity h=new MainActivity();h.nativeRunning=false;h.down(11,"LEFT");h.event(2,0,new int[]{11},"OK");
 h.event(finish,0,new int[]{finish==2?47:11},"OK");check(h.commands.equals(Arrays.asList("LEFT")),"ending neutral gesture cannot activate OK");h.clean();h.settle();}
 for(String origin:new String[]{"5","OK"}){MainActivity h=new MainActivity();h.nativeRunning=false;h.down(11,origin);
 check(h.commands.isEmpty(),"non-direction waits for release");h.event(2,0,new int[]{11},"RIGHT");h.event(2,0,new int[]{11},origin);h.up(11,origin);
 check(h.commands.isEmpty(),"non-direction move off cancels without resurrection");h.clean();h.settle();}});
 }
 System.out.println("OK: "+contracts+" production runtime touch contracts; "+checks+" assertions");
 }
 void eventAt(int action,int index,int[] ids,float[][] points){float[] xs=new float[ids.length],ys=new float[ids.length];for(int i=0;i<ids.length;i++){
 xs[i]=shell.ox+points[i][0]*shell.scale;ys[i]=shell.oy+points[i][1]*shell.scale;}shell.onTouchEvent(new MotionEvent(action,index,ids,xs,ys));}
}
'''
# A tiny test accessor avoids changing the extracted methods or production fields.
HOST = HOST.replace('/*ROOT_METHODS*/', root_methods).replace('/*KEY_PREAMBLE*/', key_preamble).replace('/*SHELL_FIELDS*/', shell_fields).replace('/*CALLBACKS*/', callbacks)
HOST = HOST.replace('/*SHELL_METHODS*/', shell_methods + '\nString runtimeHeldKey(){return runtimeHeld;}')
from frameless_host_test_support import support as frameless_support
HOST = frameless_support(HOST).replace('final class FramelessView {', 'final class FramelessView {String virtualKeyAt(float x,float y){return "";}')


def executable(name):
    for key in ('NOKIA_TEST_JAVA_HOME', 'JAVA_HOME'):
        home = os.environ.get(key)
        if home and (Path(home) / 'bin' / name).is_file():
            return str(Path(home) / 'bin' / name)
    found = shutil.which(name)
    fallback = Path('/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64/bin') / name
    if found:
        return found
    if fallback.is_file():
        return str(fallback)
    raise SystemExit(f'{name} unavailable; set NOKIA_TEST_JAVA_HOME or JAVA_HOME')


def main():
    with tempfile.TemporaryDirectory(prefix='nokia-runtime-touch-') as temporary:
        directory = Path(temporary)
        sources = {'android/view/MotionEvent.java': MOTION,
                   'com/github/eka2l1/emu/Emulator.java': EMULATOR,
                   'com/nokia/ultra/MainActivity.java': HOST}
        inputs = []
        for relative, content in sources.items():
            path = directory / relative
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content)
            inputs.append(str(path))
        inputs += [str(JAVA / f'{name}.java') for name in ['HandsetModel', 'EightWayDirectionPolicy','LcdDisplayPolicy','KeyMap', 'HandsetPressMotion', 'PowerButton', 'TaskPolicy', 'TaskSession']]
        print('Production MainActivity SHA256:', hashlib.sha256(SOURCE.encode()).hexdigest(), flush=True)
        print(f'Extracted {len(ROOT_METHODS) + len(SHELL_METHODS)} production methods, real Shell fields and three hold callbacks', flush=True)
        subprocess.run([executable('javac'), '-encoding', 'UTF-8', '-d', str(directory / 'classes'), *inputs], check=True)
        subprocess.run([executable('java'), '-ea', '-cp', str(directory / 'classes'), 'com.nokia.ultra.MainActivity', *(['--n88'] if '--n88' in sys.argv else [])], check=True)


if __name__ == '__main__':
    main()
