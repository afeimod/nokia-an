#!/usr/bin/env python3
"""Execute extracted MainActivity navigation methods with deterministic JVM boundaries.

The method bodies are copied verbatim at run time, and the real Android-free
TaskSession/TaskPolicy sources are compiled alongside them. Android views, guest
key delivery, effects, page rendering and Handler time are boundary doubles.
This is a host regression, not Android lifecycle, JNI or on-device validation.
"""
from pathlib import Path
import os
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JAVA_ROOT = ROOT / 'app/src/main/java/com/nokia/ultra'
SOURCE = (JAVA_ROOT / 'MainActivity.java').read_text(encoding='utf-8')


def block(signature):
    """Find a complete production method without counting literal/comment braces."""
    masked = re.sub(
        r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'',
        lambda match: ''.join('\n' if char == '\n' else ' ' for char in match[0]),
        SOURCE,
    )
    if masked.count(signature) != 1:
        raise AssertionError('Expected one production method: ' + signature)
    start = masked.index(signature)
    opening = masked.index('{', start)
    depth = 0
    for end in range(opening, len(masked)):
        depth += (masked[end] == '{') - (masked[end] == '}')
        if not depth:
            return SOURCE[start:end + 1]
    raise AssertionError('Unterminated production method: ' + signature)


SIGNATURES = (
    'private void key(String key)',
    'private void endToStandby()',
    'private void retainShellPageForEnd()',
    'private void foot(String l, Runnable la, String r, Runnable ra)',
    'private void exitActiveRuntime()',
    'private void stopRuntime()',
    'private void finishTask(String id)',
    'private void back()',
    'private void openMainMenu()',
    'private void backFromMaopao()',
    'private boolean isRuntimeForeground()',
    'private void tapRuntime(String key)',
    'private void scheduleRuntimeKeyUp(String key)',
    'private boolean runtimeKey(String key, boolean down)',
    'private void releaseRuntimeInput()',
    'private int nativeKey(String key)',
    'private int androidRuntimeKey(String key)',
    'private int mrpKeyCode(String key)',
    'private boolean mrpKey(String key, boolean down, String owner)',
    'private void releaseMrpInput()',
    'private boolean mrpCommand(String key)',
)
METHODS = '\n\n'.join(block(signature) for signature in SIGNATURES)
# Execute the actual hidden-footer binding as well as physical key dispatch.
MRP_RIGHT_ACTION = re.search(r'(?m)^\s*rightAction\s*=\s*[^;]+;', block('private void runMrp(String id)'))[0].strip()
COMMUNITY_RIGHT_ACTION = re.search(r'(?m)^\s*rightAction\s*=\s*[^;]+;', block('private void maopaoCommunityPage()'))[0].strip()

KEY_EVENT = '''package android.view;
public final class KeyEvent {
  public static final int KEYCODE_UNKNOWN=0, KEYCODE_SOFT_LEFT=1,
      KEYCODE_SOFT_RIGHT=2, KEYCODE_CALL=5, KEYCODE_ENDCALL=6,
      KEYCODE_0=7, KEYCODE_STAR=17, KEYCODE_POUND=18,
      KEYCODE_DPAD_UP=19, KEYCODE_DPAD_DOWN=20, KEYCODE_DPAD_LEFT=21,
      KEYCODE_DPAD_RIGHT=22, KEYCODE_DPAD_CENTER=23, KEYCODE_SHIFT_LEFT=59, KEYCODE_DEL=67;
}
'''

CALL = '''package android.telecom;
public class Call { public void playDtmfTone(char digit) {} public void stopDtmfTone() {} }
'''

EMULATOR = '''package com.github.eka2l1.emu;
import java.util.*;
public final class Emulator {
  public static final List<String> events = new ArrayList<>();
  public static void pressKey(int code, int action) { events.add(code+":"+action); }
}
'''

HARNESS = r'''
package com.nokia.ultra;
import java.util.*;
import android.view.KeyEvent;
import com.github.eka2l1.emu.Emulator;

final class NokiaSoundEffects { enum Effect { BACK } }
final class UltraCallService {
  static final class Active extends android.telecom.Call { int disconnects;void disconnect() { disconnects++; } }
  static Active active;
}
final class DeviceServices { static class Row {} }

public final class Test {
  static class View {
    static final int FOCUS_UP=1, FOCUS_DOWN=2, FOCUS_FORWARD=3;
    Object getTag() { return null; }
    View findFocus() { return null; }
    View focusSearch(int direction) { return null; }
    List<View> getFocusables(int direction) { return Collections.emptyList(); }
    View findViewWithTag(Object tag) { return null; }
    boolean dispatchKeyEvent(KeyEvent event) { return false; }
    boolean performClick() { return true; }
    boolean isShown() { return true; }
    boolean isEnabled() { return true; }
    boolean isSelected() { return true; }
    boolean isClickable() { return true; }
    int getWidth() { return 0; }
    int getHeight() { return 0; }
    void requestFocusFromTouch() {}
    void requestRectangleOnScreen(Object rect) {}
  }
  static class TextView extends View {
    String text="";
    CharSequence getText() { return text; }
    void setText(String value) { text=value; }
  }
  static class MediaPlayerPanel { boolean handleKey(String key, boolean down) { return false; } boolean dismissSettings() { return false; } boolean isVideoMode(){return false;} boolean isFullscreen(){return false;} }
  static class FlashPanel { boolean onBackPressed() { return false; } }
  static class TtpodOnlinePage extends View { boolean handleKey(String key) { return false; } boolean dismissSettings() { return false; } boolean isVideoMode(){return false;} boolean isFullscreen(){return false;} }
  static class SnakeView { void key(String key) {} }
  static class HomeNavigation { static int move(int index,int shortcut,String key) { return index; } }
  // Deterministic boundary: no sleeping and no execution before the requested due time.
  static final class Handler {
    static final class Pending {
      final long due, sequence; final Runnable callback;
      Pending(long due, long sequence, Runnable callback) {
        this.due=due; this.sequence=sequence; this.callback=callback;
      }
    }
    long now, sequence;
    final List<Pending> pending=new ArrayList<>();
    boolean postDelayed(Runnable callback, long delay) {
      if (delay < 0) throw new AssertionError("negative Handler delay");
      pending.add(new Pending(now+delay, sequence++, callback)); return true;
    }
    void advance(long millis) {
      final long limit=now+millis;
      int executed=0;
      while (true) {
        Pending next=pending.stream().filter(p -> p.due<=limit)
            .min(Comparator.comparingLong((Pending p)->p.due)
                .thenComparingLong(p->p.sequence)).orElse(null);
        if (next==null) break;
        if (++executed>1000) throw new AssertionError("unbounded Handler callbacks");
        pending.remove(next); now=next.due; next.callback.run();
      }
      now=limit;
    }
  }
  static final class MrpGameView {
    final List<String> events=new ArrayList<>();
    final Set<Integer> down=new LinkedHashSet<>();
    void keyDown(int code) { events.add("D"+code); down.add(code); }
    void keyUp(int code) { events.add("U"+code); down.remove(code); }
    void releaseAllKeys() { for (int code:new ArrayList<>(down)) keyUp(code); }
  }
  final class MaopaoCommunityView {
    boolean consumes=true;
    boolean back() { trace.add("community"); return consumes; }
    void keyDown(int code) { trace.add("community:D"+code); }
    void keyUp(int code) { trace.add("community:U"+code); }
  }
  final class CameraPanel {
    boolean consumes=true;
    boolean handleKey(String key) { trace.add("camera:"+key); return consumes; }
    void capture() {}
  }
  final class BrowserPanel {
    boolean consumes=true;
    boolean onBackPressed() { trace.add("browser"); return consumes; }
    boolean exitFullscreenForBack() { trace.add("browser-fullscreen"); return false; }
    boolean hasHandsetMapping(String key) { return false; }
    void showMenu() {}
  }
  static final class HandsetModel {
    boolean qd,endAsPower;
    boolean usesEndAsPower() { return endAsPower; }
    boolean isQd() { return qd; }
  }
  static class EditText extends View {}
  final class QdShellView {
    boolean menuVisible=true,consumes=true;
    final List<String> events=new ArrayList<>();
    boolean isMenuVisible() { return menuVisible; }
    boolean handleKey(String key,boolean down) { events.add(key+":"+down); return consumes; }
  }
  static final class Shell { int releases; void releaseMrpTouches() { releases++; } }

  // Snapshot resource destruction is a boundary here; finishTask itself is real.
  static final class ShellTaskSnapshot { int destroys;void destroy(){destroys++;} }
  static final class Guide {int closes;void closeGuide(){closes++;}}
  Guide handsetGuide;View page;long shellTaskSequence;
  final Map<String,ShellTaskSnapshot> retainedShellTasks=new LinkedHashMap<>();
  final Handler handler=new Handler();
  final ArrayDeque<Runnable> history=new ArrayDeque<>();
  final Map<String,TaskSession> taskSessions=new LinkedHashMap<>();
  final LinkedHashSet<String> runtimePressedKeys=new LinkedHashSet<>();
  final Map<String,Integer> mrpPressedKeys=new LinkedHashMap<>();
  final Map<Integer,EditText> javaEditorHandsetKeys=new HashMap<>();
  final List<String> editorEvents=new ArrayList<>();
  EditText nativeEditor;
  QdShellView qdShell;
  Object keyboard;
  boolean calculatorKeyboard,editorConsumes=true;
  String javaTaskId="",inputMode="abc",lastDigit="";
  int inlineInputRequests,keyboardRenders;
  final List<String> trace=new ArrayList<>(), javaEvents=new ArrayList<>();
  final String[] mainItems={"fixture app one", "fixture app two"};
  final HandsetModel handset=new HandsetModel();
  final Shell shell=new Shell();
  final TextView left=new TextView(),right=new TextView();
  View overlay, overlayLastFocus, body;
  Runnable overlayMenuBack, overlaySubmit, leftAction=()->{}, rightAction=()->{}, optionAction;
  Object editing, brickGame, nativeTexture;
  MediaPlayerPanel mediaPanel;
  SnakeView snakeView;
  boolean taskSwitcherOpen, ttpodScreen;
  String pageName="fixture",browserHeld="",dial="";
  int pageEpoch,index,columns=1,homeShortcutIndex,closeCalls,managerCalls;
  long choiceGeneration;
  int[] shortcuts=new int[0];
  final List<View> choices=new ArrayList<>();
  final List<Runnable> actions=new ArrayList<>();
  final Map<String,Object> retainedTaskViews=new HashMap<>(), retainedTaskIcons=new HashMap<>(),
      retainedBrowserFullscreen=new HashMap<>();
  java.util.function.Consumer<String> pageDirection;
  boolean powered=true, booting, resumed=true, nativeRunning, javaRunning, javaClosePending,
      nativeLaunchReady=true;
  boolean mediaWindowFullscreen;
  FlashPanel flashPlayer;
  TtpodOnlinePage onlineMusicPage;
  String activeTaskId="", runtimeHeld="";
  MrpGameView mrpGame;
  MaopaoCommunityView maopaoCommunity;
  CameraPanel camera;
  BrowserPanel browser;
  long brickTapSerial;
  int effects, historyAtMenu=-1;
  String menuTitle;
  String[] receivedMenuItems;

  void playEffect(NokiaSoundEffects.Effect effect) {
    if (effect!=NokiaSoundEffects.Effect.BACK) throw new AssertionError("wrong effect");
    effects++;
  }
  void dismissOverlay() { trace.add("dismiss"); overlay=null; overlayMenuBack=null; }
  void home() { trace.add("home"); }
  Object taskIcon(String name,String fallback){return null;}
  void registerTask(String id,TaskSession.Kind kind,String name,Object icon){taskSessions.put(id,new TaskSession(id,kind,name));activeTaskId=id;trace.add("register:"+id);}
  void parkActiveTask(){TaskSession task=taskSessions.get(activeTaskId);if(task!=null)task.background();activeTaskId="";trace.add("park");}
  void qdMainMenu() { trace.add("qd-menu"); historyAtMenu=history.size(); }
  EditText getInlineTextInputEditor() { return nativeEditor; }
  boolean requestInlineTextInput() { inlineInputRequests++; return nativeEditor!=null; }
  boolean dispatchInlineTextInputKey(int code,boolean down) { editorEvents.add(code+":"+down); return editorConsumes; }
  void renderKeyboard(boolean calculator) { keyboardRenders++; }
  void menu(String title, String[] items) {
    trace.add("menu"); menuTitle=title; receivedMenuItems=items;
    historyAtMenu=history.size();
  }
  void runtimeExitMenu() { trace.add("runtime-options"); }
  void mrpOptions() { trace.add("mrp-options"); }
  void mrpCommunityOptions() { trace.add("community-options"); }
  void detachNativeSurface() {}
  void closeNativeSession() { closeCalls++; nativeRunning=false; trace.add("close-runtime"); }
  void closeInlineMidlet() { closeCalls++; trace.add("close-runtime"); }
  void runtimeManager() { managerCalls++; trace.add("runtime-manager"); }
  void bindMrpFooter() { %MRP_RIGHT_ACTION% }
  void bindCommunityFooter() { %COMMUNITY_RIGHT_ACTION% }
  void handleTaskSwitcherKey(String key) { trace.add("task-switcher:"+key); }
  void erase() {}
  void typeDigit(String value) {}
  boolean scrollReadingPage(View scope,String key) { return false; }
  boolean brickCommand(String key) { return false; }
  boolean browserKey(String key,boolean down){return false;}
  boolean embeddedMusicKey(View root,String key) { return false; }
  void setMediaFullscreen(boolean fullscreen) { mediaWindowFullscreen=fullscreen; }
  void confirmCall() {}
  void callPage() {}
  void dialer() {}
  void push(Runnable action) { action.run(); }
  DeviceServices.Row selectedInstalledGame() { return null; }
  void confirmUninstallGame(DeviceServices.Row row) {}
  void toggleMedia() {}
  void mediaHome(boolean video) {}
  void cameraPage() {}
  void profiles() {}
  void accept() { trace.add("accept"); }
  boolean navigateForm(String key) { return false; }
  void select(int value) { index=value; }
  void inlineKeyDown(int code) { javaEvents.add("D"+code); }
  void inlineKeyUp(int code) { javaEvents.add("U"+code); }

  // Everything between these markers is an unmodified source slice.
  // BEGIN PRODUCTION METHODS
  %METHODS%
  // END PRODUCTION METHODS

  static int checks, contracts;
  static void check(boolean condition, String why) {
    checks++; if (!condition) throw new AssertionError(why);
  }
  static void contract(String name, Runnable run) {
    try { run.run(); contracts++; }
    catch (AssertionError error) { throw new AssertionError(name+": "+error.getMessage(), error); }
  }
  static Test host() { Emulator.events.clear(); return new Test(); }
  TaskSession runtime(TaskSession.Kind kind, String id) {
    TaskSession session=new TaskSession(id, kind, id);
    taskSessions.put(id, session); activeTaskId=id;
    nativeRunning=kind==TaskSession.Kind.SYMBIAN;
    javaRunning=kind==TaskSession.Kind.JAVA;
    if (javaRunning) javaTaskId=id;
    return session;
  }
  void trail() {
    history.push(()->trace.add("history:older"));
    history.push(()->trace.add("history:newer"));
  }
  void lowerRoutes() {
    maopaoCommunity=new MaopaoCommunityView(); camera=new CameraPanel(); browser=new BrowserPanel();
  }
  static Test foreground(String route) {
    Test h=host(); h.trail(); h.lowerRoutes();
    switch (route) {
      case "java": h.runtime(TaskSession.Kind.JAVA,"java:old"); break;
      case "sis": h.runtime(TaskSession.Kind.SYMBIAN,"sis:old"); break;
      case "mrp": h.mrpGame=new MrpGameView(); break;
      case "community": break;
      case "camera": h.maopaoCommunity=null; break;
      case "browser": h.maopaoCommunity=null; h.camera=null; break;
      case "history": h.maopaoCommunity=null; h.camera=null; h.browser=null; break;
      default: throw new AssertionError(route);
    }
    return h;
  }
  static void trace(Test h, String... expected) {
    check(h.trace.equals(Arrays.asList(expected)), "navigation trace "+h.trace+" != "+Arrays.toString(expected));
  }
  static void runtimeEvents(Test h, TaskSession.Kind kind, boolean released) {
    List<String> expected=kind==TaskSession.Kind.JAVA
        ? (released ? Arrays.asList("D2","U2") : Arrays.asList("D2"))
        : (released ? Arrays.asList("165:0","165:1") : Arrays.asList("165:0"));
    check((kind==TaskSession.Kind.JAVA ? h.javaEvents : Emulator.events).equals(expected),
        "SOFT_RIGHT down/up mapping for "+kind+": java="+h.javaEvents+", native="+Emulator.events);
    check((kind==TaskSession.Kind.JAVA ? Emulator.events : h.javaEvents).isEmpty(),
        "only foreground engine receives the key");
  }
  static int delivered(Test h) { return h.javaEvents.size()+Emulator.events.size(); }
  static void noGuestInput(Test h) {
    check(h.javaEvents.isEmpty()&&Emulator.events.isEmpty(),"no Java/SIS key dispatch");
    check(h.mrpGame==null||h.mrpGame.events.isEmpty(),"no MRP key dispatch");
    check(h.runtimePressedKeys.isEmpty()&&h.mrpPressedKeys.isEmpty(),"no new key owners");
    check(h.handler.pending.isEmpty(),"no delayed guest key dispatch");
  }
  static void oneTimer(Test h, long due) {
    check(h.handler.pending.size()==1,"one delayed key-up");
    check(h.handler.pending.get(0).due==due,"key-up must be due at "+due+"ms");
  }
  static final String[] ROUTES={"java","sis","mrp","community","camera","browser","history"};
  static final TaskSession.Kind[] RUNTIMES={TaskSession.Kind.JAVA,TaskSession.Kind.SYMBIAN};

  public static void main(String[] args) {
    contract("overlay back and nested menu precede every application and startup gate",()->{
      for (String route:ROUTES) for (int state=0; state<3; state++) for (boolean nested:new boolean[]{false,true}) {
        Test h=foreground(route); h.booting=state==1; h.powered=state!=2;
        View original=new View(); h.overlay=original;
        if (nested) h.overlayMenuBack=()->h.trace.add("overlay-menu-back");
        h.back(); trace(h,nested ? "overlay-menu-back" : "dismiss");
        check(nested ? h.overlay==original : h.overlay==null,"nested overlay retained or ordinary overlay dismissed");
        check(h.effects==1&&h.history.size()==2,"one Back effect without leaving application trail");
        noGuestInput(h);
      }
    });
    contract("booting and powered-off Back do not dispatch or navigate",()->{
      for (String route:ROUTES) for (boolean boot:new boolean[]{false,true}) {
        Test h=foreground(route); h.booting=boot; h.powered=boot;
        h.back(); trace(h); noGuestInput(h);
        check(h.effects==1&&h.history.size()==2,"startup guard preserves trail after effect");
      }
      Test h=host(); h.powered=false; h.back(); trace(h); noGuestInput(h);
      h.powered=true; h.booting=true; h.back(); trace(h); noGuestInput(h);
      check(h.effects==2,"empty history cannot bypass startup gate");
    });
    contract("foreground Java and SIS Back deliver the real right-soft-key pair at 90ms",()->{
      for (TaskSession.Kind kind:RUNTIMES) {
        Test h=host(); h.trail(); h.lowerRoutes(); h.mrpGame=new MrpGameView();
        h.runtime(kind,"current"); h.back(); runtimeEvents(h,kind,false); oneTimer(h,90);
        check(h.runtimePressedKeys.contains("SOFT_RIGHT"),"runtime owns SOFT_RIGHT down");
        check(h.history.size()==2&&h.effects==1,"runtime Back retains folder trail");
        check(h.mrpGame.events.isEmpty(),"Java/SIS route precedes MRP"); trace(h);
        h.handler.advance(89); runtimeEvents(h,kind,false);
        h.handler.advance(1); runtimeEvents(h,kind,true);
        check(h.runtimePressedKeys.isEmpty()&&h.handler.pending.isEmpty(),"runtime key and timer balanced");
        trace(h);
      }
    });
    contract("background, missing, non-runtime and stopped sessions use shell history",()->{
      for (TaskSession.Kind kind:RUNTIMES) for (int state=0;state<7;state++) {
        Test h=host(); h.trail(); TaskSession session=h.runtime(kind,"runtime");
        switch (state) {
          case 0: session.background(); break;
          case 1: session.finish(); break;
          case 2: h.taskSessions.remove("runtime"); break;
          case 3: h.activeTaskId=""; break;
          case 4: h.taskSessions.put("runtime",new TaskSession("runtime",TaskSession.Kind.BROWSER,"browser")); break;
          case 5: h.nativeRunning=false; h.javaRunning=false; break;
          case 6: h.taskSessions.put("browser",new TaskSession("browser",TaskSession.Kind.BROWSER,"browser")); h.activeTaskId="browser"; break;
        }
        h.back(); trace(h,"history:newer"); noGuestInput(h);
        check(h.history.size()==1,"inactive engine cannot consume shell Back: "+kind+":"+state);
      }
    });
    contract("rejected runtime down cannot schedule a synthetic up",()->{
      for (TaskSession.Kind kind:RUNTIMES) for (int state=0;state<6;state++) {
        Test h=host(); h.runtime(kind,"current"); String key="SOFT_RIGHT";
        switch (state) {
          case 0: h.nativeRunning=false; h.javaRunning=false; break;
          case 1: h.activeTaskId=""; break;
          case 2: h.taskSessions.clear(); break;
          case 3: h.taskSessions.put("current",new TaskSession("current",TaskSession.Kind.BROWSER,"browser")); break;
          case 4: h.overlay=new View(); break;
          case 5: key="POWER"; break;
        }
        h.tapRuntime(key); noGuestInput(h); trace(h);
      }
    });
    contract("runtime delayed up captures session identity even with the same task ID",()->{
      for (TaskSession.Kind kind:RUNTIMES) for (boolean sameId:new boolean[]{false,true}) {
        Test h=host(); TaskSession old=h.runtime(kind,"old"); h.back(); h.handler.advance(45);
        TaskSession.Kind replacementKind=kind==TaskSession.Kind.JAVA ? TaskSession.Kind.SYMBIAN : TaskSession.Kind.JAVA;
        TaskSession replacement=h.runtime(replacementKind,sameId ? "old" : "replacement");
        check(old!=replacement&&old.inputGeneration()==replacement.inputGeneration(),"identity check is not hidden by unequal generations");
        h.back(); check(delivered(h)==2,"both sessions receive their own down");
        h.handler.advance(45); check(delivered(h)==2,"old timer cannot release replacement session key");
        check(h.runtimePressedKeys.contains("SOFT_RIGHT"),"replacement remains held after stale timer");
        h.handler.advance(44); check(delivered(h)==2,"replacement stays down through its 89th millisecond");
        h.handler.advance(1); check(delivered(h)==3,"replacement timer releases its own key at 90ms");
        check(h.handler.pending.isEmpty()&&h.runtimePressedKeys.isEmpty(),"replacement timer and held set drained");
      }
    });
    contract("runtime delayed up captures input generation across release and repress",()->{
      for (TaskSession.Kind kind:RUNTIMES) {
        Test h=host(); TaskSession session=h.runtime(kind,"current"); h.runtimeHeld="SOFT_RIGHT";
        h.back(); h.handler.advance(45); long before=session.inputGeneration(); h.releaseRuntimeInput();
        check(session.inputGeneration()==before+1,"production release invalidates pending key-up generation");
        check(h.runtimeHeld.isEmpty()&&h.runtimePressedKeys.isEmpty(),"production release clears held runtime input");
        check(delivered(h)==2,"production release balances original down");
        h.back(); check(delivered(h)==3,"same session receives new down");
        h.handler.advance(45); check(delivered(h)==3,"old generation must not release new press in same session");
        check(h.runtimePressedKeys.contains("SOFT_RIGHT"),"new generation still owns key");
        h.handler.advance(45); check(delivered(h)==4,"new generation receives its own up");
        check(h.handler.pending.isEmpty()&&h.runtimePressedKeys.isEmpty(),"generation case balances keys and timers");
      }
    });
    contract("delayed runtime up rejects removed, background, exited and absent owners",()->{
      for (TaskSession.Kind kind:RUNTIMES) for (int state=0;state<3;state++) {
        Test h=host(); TaskSession session=h.runtime(kind,"current"); h.back();
        switch (state) {
          case 0: h.taskSessions.remove("current"); break;
          case 1: session.background(); break;
          case 2: session.finish(); break;
        }
        h.handler.advance(90); check(delivered(h)==1,"invalid owner cannot receive delayed up");
        check(h.handler.pending.isEmpty(),"invalid-owner callback consumed");
      }
      Test h=host(); h.scheduleRuntimeKeyUp("SOFT_RIGHT"); h.handler.advance(45);
      h.runtime(TaskSession.Kind.JAVA,"new"); h.back(); h.handler.advance(45);
      check(delivered(h)==1,"timer scheduled without owner cannot release a later session");
      h.handler.advance(45); check(delivered(h)==2,"later session's own timer still releases");
    });
    contract("foreground MRP Back uses SOFT_RIGHT and balances at 90ms",()->{
      Test h=foreground("mrp"); MrpGameView game=h.mrpGame; h.back();
      check(game.events.equals(Arrays.asList("D2")),"MRP receives right soft key down rather than options or shell Back");
      check(h.mrpPressedKeys.size()==1&&h.mrpPressedKeys.containsValue(KeyEvent.KEYCODE_SOFT_RIGHT),"MRP tap owns mapped right soft key");
      oneTimer(h,90); trace(h); check(h.history.size()==2,"MRP Back preserves shell history");
      h.handler.advance(89); check(game.events.equals(Arrays.asList("D2")),"MRP key stays down for 89ms");
      h.handler.advance(1); check(game.events.equals(Arrays.asList("D2","U2")),"MRP right soft key up at 90ms");
      check(h.mrpPressedKeys.isEmpty()&&game.down.isEmpty(),"MRP short tap releases ownership");
      check(h.javaEvents.isEmpty()&&Emulator.events.isEmpty(),"MRP Back does not enter Java/SIS");
    });
    contract("overlapping MRP Back taps retain distinct owners",()->{
      Test h=foreground("mrp"); h.back(); h.handler.advance(45); h.back();
      check(h.mrpPressedKeys.size()==2&&h.brickTapSerial==2,"two MRP Back taps have distinct ownership");
      check(h.mrpGame.events.equals(Arrays.asList("D2")),"overlapping MRP taps do not duplicate native down");
      h.handler.advance(45); check(h.mrpGame.events.equals(Arrays.asList("D2")),"first timer cannot release second owner");
      check(h.mrpPressedKeys.size()==1,"first tap owner removed at its deadline");
      h.handler.advance(45); check(h.mrpGame.events.equals(Arrays.asList("D2","U2")),"last MRP tap releases at its own deadline");
      check(h.mrpPressedKeys.isEmpty()&&h.handler.pending.isEmpty(),"overlapping MRP taps balance");
    });
    contract("MRP delayed up captures view identity before touching input ownership",()->{
      Test h=foreground("mrp"); MrpGameView old=h.mrpGame; h.back(); h.handler.advance(45);
      MrpGameView replacement=new MrpGameView(); h.mrpGame=replacement;
      // Leave the old owner deliberately: a stale callback must not even consume it
      // through the replacement view. Normal cleanup is exercised separately below.
      h.handler.advance(45);
      check(replacement.events.isEmpty(),"old MRP timer must not call keyUp on replacement view");
      check(h.mrpPressedKeys.size()==1,"view mismatch must reject callback before removing old ownership");
      check(old.events.equals(Arrays.asList("D2")),"view mismatch cannot retarget old view either");
      check(h.handler.pending.isEmpty(),"stale MRP view callback consumed");
    });
    contract("MRP replacement cleanup and new Back remain independent of old timer",()->{
      Test h=foreground("mrp"); MrpGameView old=h.mrpGame; h.back(); h.handler.advance(45);
      h.releaseMrpInput(); check(old.events.equals(Arrays.asList("D2","U2")),"production cleanup releases old view");
      check(h.shell.releases==1&&h.mrpPressedKeys.isEmpty(),"production cleanup clears touch and tap ownership");
      h.mrpGame=new MrpGameView(); MrpGameView replacement=h.mrpGame; h.back();
      h.handler.advance(45); check(replacement.events.equals(Arrays.asList("D2")),"stale callback cannot release replacement press");
      h.handler.advance(45); check(replacement.events.equals(Arrays.asList("D2","U2")),"replacement releases on its own timer");
      check(old.events.equals(Arrays.asList("D2","U2")),"replacement timer cannot revisit old game");
      check(h.mrpPressedKeys.isEmpty()&&h.handler.pending.isEmpty(),"replacement MRP ownership balanced");
    });
    contract("community, camera and browser internal Back have priority",()->{
      Test h=foreground("community"); h.back(); trace(h,"community");
      check(h.history.size()==2,"community handles its own Back first"); noGuestInput(h);
      h=foreground("community"); h.maopaoCommunity.consumes=false; h.back();
      trace(h,"community","camera:BACK"); check(h.history.size()==2,"camera handles BACK before browser or shell"); noGuestInput(h);
      h=foreground("community"); h.maopaoCommunity.consumes=false; h.camera.consumes=false; h.back();
      trace(h,"community","camera:BACK","browser"); check(h.history.size()==2,"browser handles internal Back before shell"); noGuestInput(h);
    });
    contract("unhandled internal Back falls through to LIFO history and home",()->{
      Test h=foreground("community"); h.maopaoCommunity.consumes=false;
      h.camera.consumes=false; h.browser.consumes=false; h.back();
      trace(h,"community","camera:BACK","browser","history:newer"); check(h.history.size()==1,"only newest history entry consumed");
      h.back(); check(h.history.isEmpty(),"second Back consumes older history entry");
      check(h.trace.get(h.trace.size()-1).equals("history:older"),"history uses LIFO order");
      h.back(); check(h.trace.get(h.trace.size()-1).equals("home"),"exhausted history returns home");
      check(h.effects==3,"each Back plays one effect"); noGuestInput(h);
      h=host(); h.back(); trace(h,"home"); noGuestInput(h);
      Test stale=host(); stale.trail(); stale.overlayMenuBack=()->stale.trace.add("stale-overlay-action"); stale.back();
      trace(stale,"history:newer"); check(stale.history.size()==1,"overlay callback without overlay cannot capture Back");
    });
    contract("openMainMenu clears cross-app history before rendering the root menu",()->{
      Test h=host(); h.trail(); h.openMainMenu();
      trace(h,"menu"); check(h.history.isEmpty()&&h.historyAtMenu==0,"cross-app trail cleared before menu callback");
      check("主菜单".equals(h.menuTitle)&&h.receivedMenuItems==h.mainItems,"production main menu caption and items preserved");
      noGuestInput(h); h.back(); trace(h,"menu","home");
      check(h.effects==1,"opening main menu does not synthesize Back");
      Test folders=host(); folders.openMainMenu(); folders.history.push(()->folders.trace.add("main-menu-folder"));
      folders.back(); trace(folders,"menu","main-menu-folder");
      check(folders.history.isEmpty(),"new menu folder trail remains usable");
    });
    contract("community Exit goes directly to the main menu without replaying stale folders",()->{
      Test h=host(); h.trail(); h.backFromMaopao(); trace(h,"menu");
      check(h.history.isEmpty()&&h.historyAtMenu==0,"Exit discards the old import/source trail");
      check("主菜单".equals(h.menuTitle)&&h.receivedMenuItems==h.mainItems,"Exit enters the root menu");
      check(h.effects==0,"explicit Exit does not synthesize Android Back"); noGuestInput(h);
      h.backFromMaopao(); trace(h,"menu","menu");
      check(h.history.isEmpty(),"repeated Exit cannot revive the previous application");
    });
    contract("shell right soft key executes the currently displayed action, not Android Back",()->{
      for (String caption:new String[]{"退出","返回","取消","选项"}) {
        Test h=host(); h.trail();
        h.foot("选择",()->h.trace.add("left"),caption,()->h.trace.add("action:"+caption));
        h.key("SOFT_RIGHT"); trace(h,"action:"+caption);
        check(h.right.text.equals(caption),"displayed caption retained");
        check(h.history.size()==2&&h.effects==0,"rightAction bypasses generic Back and history");
        noGuestInput(h);
      }
      Test android=host(); android.trail(); android.rightAction=()->android.trace.add("right-action");
      android.back(); trace(android,"history:newer");
      check(android.effects==1&&android.history.size()==1,"Android Back remains its independent route");
    });
    contract("explicit runtime Exit stops and finishes the active task before navigation",()->{
      for(TaskSession.Kind kind:RUNTIMES) {
        Test h=host(); TaskSession session=h.runtime(kind,"active"); h.trail();
        h.retainedTaskViews.put("active",new Object()); h.retainedTaskIcons.put("active",new Object());
        h.retainedBrowserFullscreen.put("active",true);
        h.foot("选项",()->{},"退出",h::exitActiveRuntime); h.rightAction.run();
        trace(h,"close-runtime","runtime-manager");
        check(h.closeCalls==1&&h.managerCalls==1,"explicit Exit reaches close boundary once before returning to manager");
        check(!session.isLive()&&h.activeTaskId.isEmpty()&&!h.taskSessions.containsKey("active"),"Exit finishes identity, does not park it");
        check(h.retainedTaskViews.isEmpty()&&h.retainedTaskIcons.isEmpty()&&h.retainedBrowserFullscreen.isEmpty(),"Exit removes retained task references");
        check(!h.javaRunning&&!h.nativeRunning,"stop boundary reached"); noGuestInput(h);
      }
    });
    contract("physical Java and SIS right soft keys reach guest rather than host rightAction",()->{
      for(TaskSession.Kind kind:RUNTIMES) {
        Test h=host(); h.trail(); h.runtime(kind,"guest"); h.rightAction=()->h.trace.add("host-action");
        h.key("SOFT_RIGHT"); runtimeEvents(h,kind,false); trace(h); oneTimer(h,90);
        h.handler.advance(90); runtimeEvents(h,kind,true);
        check(h.history.size()==2&&h.effects==0,"guest right soft key leaves shell trail untouched");
      }
    });
    contract("physical and footer MRP right soft keys both reach guest without opening host options",()->{
      for(boolean footer:new boolean[]{false,true}) {
        Test h=host(); h.trail(); h.mrpGame=new MrpGameView(); h.bindMrpFooter();
        if(footer) h.rightAction.run(); else h.key("SOFT_RIGHT");
        trace(h); check(h.mrpGame.events.equals(Arrays.asList("D2")),"MRP receives right key, never host options");
        oneTimer(h,90); h.handler.advance(90);
        check(h.mrpGame.events.equals(Arrays.asList("D2","U2")),"MRP right key balances");
        check(h.history.size()==2&&h.effects==0,"MRP command does not call host Back");
      }
    });
    contract("community handset and footer right keys stay inside its own input policy",()->{
      for(boolean footer:new boolean[]{false,true}) {
        Test h=host(); h.trail(); h.maopaoCommunity=h.new MaopaoCommunityView();
        h.bindCommunityFooter();
        if(footer) h.rightAction.run(); else h.key("SOFT_RIGHT");
        trace(h,"community:D2","community:U2");
        check(h.history.size()==2&&h.effects==0,"community determines return or exit internally"); noGuestInput(h);
      }
    });
    System.out.println("Original navigation coverage retained: "+contracts+" contracts, "+checks+" checks");
    contract("QD main menu clears history before entering its own menu renderer",()->{
      Test h=host();h.handset.qd=true;h.trail();h.openMainMenu();trace(h,"qd-menu");
      check(h.history.isEmpty()&&h.historyAtMenu==0,"QD menu cannot retain cross-application trail");
      check(h.receivedMenuItems==null,"QD root never invokes standard menu renderer");noGuestInput(h);
    });
    contract("QD keys stay paired in QD policy and center is translated once",()->{
      for(String key:new String[]{"UP","DOWN","LEFT","RIGHT","SOFT_LEFT","SOFT_RIGHT","OK","5"}){
        Test h=host();h.qdShell=h.new QdShellView();h.trail();h.key(key);String qdKey=key.equals("OK") ? "CENTER" : key;
        check(h.qdShell.events.equals(Arrays.asList(qdKey+":true",qdKey+":false")),"QD receives one native down/up pair for "+key);
        check(h.history.size()==2&&h.effects==0,"QD consumes command without shell history or Back");trace(h);noGuestInput(h);
      }
    });
    contract("QD standby center enters menu and unconsumed digit enters dialer",()->{
      Test h=host();h.handset.qd=true;h.qdShell=h.new QdShellView();h.qdShell.menuVisible=false;h.trail();h.key("OK");
      trace(h,"qd-menu");check(h.qdShell.events.isEmpty()&&h.history.isEmpty(),"standby center opens QD menu before local event route");noGuestInput(h);
      h=host();h.qdShell=h.new QdShellView();h.qdShell.menuVisible=false;h.qdShell.consumes=false;h.key("7");
      check(h.dial.equals("7")&&h.qdShell.events.equals(Arrays.asList("7:true","7:false")),"standby unconsumed digit starts dialing with original digit");trace(h);noGuestInput(h);
    });
    contract("EDIT opens real Java input while QD and game key routes remain untouched",()->{
      Test h=host();h.runtime(TaskSession.Kind.JAVA,"java");h.nativeEditor=new EditText();h.qdShell=h.new QdShellView();h.trail();h.key("EDIT");
      check(h.inlineInputRequests==1&&h.qdShell.events.isEmpty(),"pencil bypasses QD menu key handling and requests actual Java editor");
      check(h.inputMode.equals("abc")&&h.keyboardRenders==0&&h.history.size()==2,"Java EDIT does not cycle host composition or navigate");trace(h);noGuestInput(h);
      h=host();h.runtime(TaskSession.Kind.JAVA,"java");h.javaTaskId="background";h.editing=new EditText();h.keyboard=new Object();h.inputMode="123";h.lastDigit="9";h.key("EDIT");
      check(h.inlineInputRequests==0&&h.inputMode.equals("abc")&&h.lastDigit.isEmpty()&&h.keyboardRenders==1,"background Java cannot capture active host EDIT");
      h.key("EDIT");check(h.inputMode.equals("中文")&&h.keyboardRenders==2,"host EDIT cycles alphabet to Chinese");
      h.key("EDIT");check(h.inputMode.equals("123")&&h.keyboardRenders==3,"host EDIT cycles Chinese to numeric");trace(h);noGuestInput(h);
    });
    contract("overlay and task switcher retain EDIT routing priority",()->{
      Test h=host();h.runtime(TaskSession.Kind.JAVA,"java");h.nativeEditor=new EditText();h.overlay=new View();h.key("EDIT");
      check(h.inlineInputRequests==0,"live overlay cannot open Java IME underneath");trace(h);noGuestInput(h);
      h.overlay=null;h.taskSwitcherOpen=true;h.key("EDIT");trace(h,"task-switcher:EDIT");check(h.inlineInputRequests==0,"task switcher retains pencil key");noGuestInput(h);
    });
    contract("native editor handset ownership balances through release and field switch",()->{
      Test h=host();h.runtime(TaskSession.Kind.JAVA,"java");h.nativeEditor=new EditText();h.tapRuntime("5");
      check(h.javaEditorHandsetKeys.get(12)==h.nativeEditor&&h.runtimePressedKeys.contains("5"),"native DOWN records field ownership");oneTimer(h,90);
      h.handler.advance(90);check(h.editorEvents.equals(Arrays.asList("12:true","12:false"))&&h.javaEditorHandsetKeys.isEmpty()&&h.runtimePressedKeys.isEmpty(),"native timer returns UP to same field");
      h.tapRuntime("CLEAR");h.nativeEditor=new EditText();int events=h.editorEvents.size();h.handler.advance(90);
      check(h.editorEvents.size()==events&&h.javaEditorHandsetKeys.isEmpty()&&h.runtimePressedKeys.isEmpty(),"stale field timer consumes UP without retargeting replacement");
      h.runtimeKey("1",true);h.releaseRuntimeInput();check(h.javaEditorHandsetKeys.isEmpty()&&h.runtimePressedKeys.isEmpty(),"runtime release clears native editor key owners");
      check(h.javaEvents.isEmpty()&&Emulator.events.isEmpty(),"native editor ownership never leaks key-up to Canvas/JNI");trace(h);
    });
    contract("host END precedes guest overlay switcher and closes guide exactly once",()->{
      for(String route:ROUTES)for(int ui=0;ui<3;ui++)for(boolean power:new boolean[]{false,true}){
        Test h=foreground(route);h.handset.endAsPower=power;h.handsetGuide=new Guide();
        if(ui==1)h.overlay=new View();if(ui==2)h.taskSwitcherOpen=true;
        h.key(power?"POWER":"END");trace(h,"dismiss","home");
        check(h.handsetGuide.closes==1,"END closes guide once");noGuestInput(h);
        check(h.history.size()==2&&h.closeCalls==0,"END does not stop runtime or replay history");
      }
    });
    contract("END retention registers shell pages but excludes runtime standby and QD",()->{
      Test h=host();h.page=new View();h.key("END");trace(h,"dismiss","register:shell:1","park","home");
      check(h.taskSessions.get("shell:1").state()==TaskSession.State.BACKGROUND&&h.activeTaskId.isEmpty(),"ordinary shell page receives retained task identity");
      for(int state=0;state<3;state++){
        Test excluded=host();excluded.page=new View();
        if(state==0)excluded.pageName="待机";if(state==1)excluded.qdShell=excluded.new QdShellView();if(state==2)excluded.runtime(TaskSession.Kind.JAVA,"java");
        excluded.key("END");trace(excluded,"dismiss","home");check(excluded.shellTaskSequence==0,"excluded page never registers shell task");
      }
      Test call=host();UltraCallService.Active active=new UltraCallService.Active();UltraCallService.active=active;
      try{call.key("END");check(active.disconnects==1,"call END disconnects once");trace(call);}finally{UltraCallService.active=null;}
    });
    contract("finishTask removes and destroys retained snapshot before dropping active identity",()->{
      Test h=host();TaskSession task=new TaskSession("shell",TaskSession.Kind.SHELL,"shell");h.taskSessions.put("shell",task);h.activeTaskId="shell";
      ShellTaskSnapshot snapshot=new ShellTaskSnapshot();h.retainedShellTasks.put("shell",snapshot);h.finishTask("shell");h.finishTask("shell");
      check(snapshot.destroys==1&&h.retainedShellTasks.isEmpty()&&!task.isLive()&&h.activeTaskId.isEmpty(),"snapshot and identity disposed once");
    });
    System.out.println("Host navigation regression passed: "+contracts+" contracts, "+checks+" checks");
    System.out.println("Executed %METHOD_COUNT% extracted production methods plus real TaskSession/TaskPolicy; "
        +"Android UI, Handler time and guest/JNI boundaries are doubles.");
  }
}
'''.replace('%METHODS%', METHODS).replace('%METHOD_COUNT%', str(len(SIGNATURES))).replace('%MRP_RIGHT_ACTION%', MRP_RIGHT_ACTION).replace('%COMMUNITY_RIGHT_ACTION%', COMMUNITY_RIGHT_ACTION)


def main():
    jdk = Path(os.environ.get(
        'JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
    for tool in ('javac', 'java'):
        if not (jdk / 'bin' / tool).is_file():
            raise SystemExit('Missing ' + tool + '; set JAVA_HOME to a working JDK')
    with tempfile.TemporaryDirectory(prefix='nokia-host-navigation-') as directory:
        root = Path(directory)
        test = root / 'com/nokia/ultra/Test.java'
        key_event = root / 'android/view/KeyEvent.java'
        emulator = root / 'com/github/eka2l1/emu/Emulator.java'
        call = root / 'android/telecom/Call.java'
        for path, content in ((test, HARNESS), (key_event, KEY_EVENT), (emulator, EMULATOR), (call, CALL)):
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content, encoding='utf-8')
        subprocess.run([
            str(jdk / 'bin/javac'), '-encoding', 'UTF-8', '-d', str(root / 'classes'),
            str(test), str(key_event), str(emulator), str(call),
            str(JAVA_ROOT / 'TaskSession.java'), str(JAVA_ROOT / 'TaskPolicy.java'),
        ], check=True, timeout=30)
        subprocess.run([
            str(jdk / 'bin/java'), '-cp', str(root / 'classes'), 'com.nokia.ultra.Test',
        ], check=True, timeout=10)


if __name__ == '__main__':
    main()
