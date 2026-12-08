#!/usr/bin/env python3
"""Run real MainActivity brick input methods against a tiny JVM host, without Gradle.

Uses javac/java on PATH, JAVA_HOME, or NOKIA_TEST_JAVA_HOME. Production Java is
read, extracted without logic changes, and compiled in a temporary directory.
The Android event/view/clock, game sink, handset geometry, and external host UI
are doubles; game rules and Android rendering are outside this contract test.
"""
from pathlib import Path
import hashlib
import os
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / 'app/src/main/java/com/nokia/ultra'
SOURCE = (JAVA / 'MainActivity.java').read_text()


def masked(text):
    """Blank Java comments/literals while preserving offsets and braces in code."""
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
    raise AssertionError(f'Unclosed production declaration: {signature}')


ROOT_METHODS = [
    'private int brickKeyCode(String key)',
    'private boolean brickKey(String key, boolean down)',
    'private boolean brickKey(String key, boolean down, String owner)',
    'private void releaseBrickInput()',
    'private void tapBrickKey(String key)',
]
SHELL_METHODS = [
    'String touchKeyAt(float x, float y)',
    'private boolean isDirectionKey(String key)',
    'private void moveTouchContacts(MotionEvent event, Map<Integer, String> keys,',
    'private void beginDirectionHold(String key, float x, float y, int pointer)',
    'private boolean canBeginBrickTouch(String key)',
    'private void beginBrickTouch(MotionEvent event, int index)',
    'private void releaseBrickTouch(int pointer)',
    'private void releaseBrickTouches()',
    'private boolean handleBrickTouch(MotionEvent event)',
    'private boolean physicalTouchHeld(String key, float[] bounds,',
    'private boolean physicalTouchHeld(String key, float[] bounds)',
    'private void pulseAt(String key, float[] point, Long started)',
    'public boolean onTouchEvent(android.view.MotionEvent e)',
    'void beginHold(String key, float x, float y)',
    'void cancelHold()',
    'void cancelHold(boolean releaseExternal)',
    'void endHold(boolean activate)',
]
root_methods = block(SOURCE, 'private interface TouchContactAction') + '\n' + '\n'.join(block(SOURCE, signature) for signature in ROOT_METHODS)
shell_methods = '\n'.join(block(SOURCE, signature) for signature in SHELL_METHODS)
# Preserve the production field types and initializers, including pointer maps.
root_fields = SOURCE[SOURCE.index('private BrickGameView brickGame;'):SOURCE.index('private EditText editing;')]
shell_fields = SOURCE[SOURCE.index('final PowerButton power ='):SOURCE.index('final Runnable hold =')]
callbacks = '\n'.join(block(SOURCE, signature) + ';' for signature in ['final Runnable hold =', 'final Runnable menuHold ='])
policy = (JAVA / 'TaskPolicy.java').read_text()
policy_methods = '\n'.join(block(policy, signature) for signature in [
    'static boolean isLongMenuPress(long elapsedMillis)',
    'static boolean shouldRunShortMenuAction(long elapsedMillis, boolean longPressFired)',
])
menu_constant = re.search(r'static final long MENU_HOLD_MILLIS\s*=\s*\d+\s*;', policy)
assert menu_constant, 'Missing production menu-hold constant'
# Structural host check: the large Android sheet is not reproduced in this fake.
sheet = block(SOURCE, 'private void sheetContent(String name, String text, String[] labels, Runnable[] run)')
assert sheet.index('releaseBrickInput();') < sheet.index('brickGame.onHostPause();'), 'Overlay must release input before pausing'
assert 'releaseBrickInput();' in block(SOURCE, 'public void onPause()'), 'Activity suspension must release input'

MOTION = r'''
package android.view;
public final class MotionEvent {
  public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,
      ACTION_POINTER_DOWN=5,ACTION_POINTER_UP=6;
  private final int action,index; private final int[] ids; private final float[] xs,ys;
  public MotionEvent(int action,int index,int[] ids,float[] xs,float[] ys) {
    this.action=action;this.index=index;this.ids=ids;this.xs=xs;this.ys=ys;
  }
  public int getActionMasked(){return action;}
  public int getActionIndex(){return index;}
  public int getPointerId(int i){return ids[i];}
  public int findPointerIndex(int id){for(int i=0;i<ids.length;i++)if(ids[i]==id)return i;return -1;}
  public float getX(){return xs[0];} public float getY(){return ys[0];}
  public float getX(int i){return xs[i];} public float getY(int i){return ys[i];}
}
'''

# Execute the production key preamble unchanged; unrelated UI command bodies are
# the harness sink. If END moves behind that UI boundary these contracts fail.
key_method = block(SOURCE, 'private void key(String key)')
key_preamble = key_method[key_method.index('{') + 1:key_method.index('    if (taskSwitcherOpen)')]

HOST = r'''
package com.nokia.ultra;
import java.util.*;
import android.view.MotionEvent;
final class MainActivity {
  static final class SystemClock { static long now=100; static long uptimeMillis(){return now;} }
  static final class KeyEvent {
    static final int KEYCODE_UNKNOWN=0,KEYCODE_SOFT_LEFT=1,KEYCODE_DPAD_UP=19,
        KEYCODE_DPAD_DOWN=20,KEYCODE_DPAD_LEFT=21,KEYCODE_DPAD_RIGHT=22,KEYCODE_DPAD_CENTER=23;
  }
  static class ViewGroup {
    public boolean onTouchEvent(MotionEvent e){return false;}
    public boolean performClick(){return true;}
    void invalidate(){}
  }
  static final class BrickGameView {
    final List<String> events=new ArrayList<>(); final Set<Integer> down=new HashSet<>();
    boolean keyDown(int code){if(!down.add(code))throw new AssertionError("duplicate native down "+code);events.add("D"+code);return true;}
    boolean keyUp(int code){if(!down.remove(code))throw new AssertionError("unowned native up "+code);events.add("U"+code);return true;}
  }
  static final String[] KEYS={"LEFT","5","4","UP","2","RIGHT","6","MENU","POWER","1","3","9","SOFT_RIGHT","DOWN","8","SOFT_LEFT","0","CALL","OK","*","","END"};
  static final class HandsetSkinRenderer {}
  static final class Handset {
    boolean endAsPower;boolean usesEndAsPower(){return endAsPower;}
    float[] keyBounds(String key,float x,float y){int i=(int)Math.floor(x);return new float[]{i,0,i+1,1};}
    String keyAt(float x,float y){int i=(int)Math.floor(x);return y>=0&&y<1&&i>=0&&i<KEYS.length?KEYS[i]:"";}
  }
  static final class Handler {
    static final class Pending { final Runnable action; final long due;Pending(Runnable a,long d){action=a;due=d;} }
    final List<Pending> pending=new ArrayList<>();
    void postDelayed(Runnable r,long delay){pending.add(new Pending(r,SystemClock.now+delay));}
    void removeCallbacks(Runnable r){pending.removeIf(p->p.action==r);}
    void advance(long ms){long target=SystemClock.now+ms;while(true){Pending next=null;for(Pending p:pending)if(p.due<=target&&(next==null||p.due<next.due))next=p;if(next==null)break;pending.remove(next);SystemClock.now=next.due;next.action.run();}SystemClock.now=target;}
  }
  static final class Media {boolean handleKey(String k,boolean d){return false;}}
  boolean powered=true,booting=false,resumed=true,taskSwitcherOpen;
  Object overlay; final Handler handler=new Handler(); final Handset handset=new Handset();
  Media mediaPanel; String runtimeHeld="",browserHeld="",mediaHeld="";
  final List<String> commands=new ArrayList<>();int taskSwitches,powerMenus,standbyCommands;
  Shell shell;
  /*ROOT_FIELDS*/
  MainActivity(){SystemClock.now=100;brickGame=new BrickGameView();shell=new Shell();}
  boolean runtimeKey(String key,boolean down){return false;}
  boolean mrpKey(String key,boolean down,String owner){return false;}
  boolean browserKey(String key,boolean down){return false;}
  void playKeySound(){} void keyHaptic(boolean strong){}
  void startBoot(){powered=true;booting=true;}
  void showTaskSwitcher(){taskSwitches++;taskSwitcherOpen=true;releaseBrickInput();}
  void powerMenu(){powerMenus++;overlay=new Object();releaseBrickInput();}
  void endToStandby(){standbyCommands++;shell.cancelHold();releaseBrickInput();}
  void key(String key){
    /*KEY_PREAMBLE*/
    commands.add(key);
    if(Arrays.asList("1","9","SOFT_RIGHT").contains(key)){overlay=new Object();releaseBrickInput();}
    else if(key.equals("MENU"))releaseBrickInput();
  }
  /*ROOT_METHODS*/
  final class Shell extends ViewGroup {
    /*SHELL_FIELDS*/
    /*CALLBACKS*/
    Shell(){scale=2;ox=10;oy=20;}
    void pulse(String key){released=key;releaseAt=SystemClock.now;releaseStrength=1;}
    // Other runtime routes are explicit non-participants in the brick contract host.
    void releaseRuntimeTouches(){runtimeDirectionPointers.clear();runtimeTouchKeys.clear();runtimeTouchPressTimes.clear();runtimeTouchPositions.clear();runtimeTouchGesture=false;runtimeEscapePointer=-1;}
    boolean canBeginRuntimeTouch(String key){return false;}
    void beginRuntimeTouch(MotionEvent e,int index){throw new AssertionError("unexpected runtime dispatch");}
    boolean handleRuntimeTouch(MotionEvent e){throw new AssertionError("unexpected runtime dispatch");}
    void releaseMrpTouches(){mrpDirectionPointers.clear();mrpTouchKeys.clear();mrpTouchPressTimes.clear();mrpTouchPositions.clear();mrpTouchGesture=false;mrpEscapePointer=-1;}
    boolean canBeginMrpTouch(String key){return false;}
    void beginMrpTouch(MotionEvent e,int index){throw new AssertionError("unexpected MRP dispatch");}
    boolean handleMrpTouch(MotionEvent e){throw new AssertionError("unexpected MRP dispatch");}
    void releaseBrowserTouches(){browserDirectionPointers.clear();browserTouchKeys.clear();browserTouchPressTimes.clear();browserTouchPositions.clear();browserTouchGesture=false;browserEscapePointer=-1;}
    boolean canBeginBrowserTouch(String key){return false;}
    void beginBrowserTouch(MotionEvent e,int index){throw new AssertionError("unexpected browser dispatch");}
    boolean handleBrowserTouch(MotionEvent e){throw new AssertionError("unexpected browser dispatch");}
    /*SHELL_METHODS*/
  }
  static int checks,contracts;
  static void check(boolean good,String why){checks++;if(!good)throw new AssertionError(why);}
  static void events(MainActivity h,String... wanted){check(h.brickGame.events.equals(Arrays.asList(wanted)),"events "+h.brickGame.events+" != "+Arrays.toString(wanted));}
  static int slot(String key){for(int i=0;i<KEYS.length;i++)if(KEYS[i].equals(key))return i;throw new AssertionError(key);}
  void event(int action,int actionIndex,int[] ids,String... keys){
    check(ids.length==keys.length,"event pointer count");float[] xs=new float[ids.length],ys=new float[ids.length];
    for(int i=0;i<ids.length;i++){xs[i]=shell.ox+(slot(keys[i])+.5f)*shell.scale;ys[i]=shell.oy+.5f*shell.scale;}
    shell.onTouchEvent(new MotionEvent(action,actionIndex,ids,xs,ys));
  }
  void down(int id,String key){event(0,0,new int[]{id},key);}
  void up(int id,String key){event(1,0,new int[]{id},key);}
  void cancel(int id,String key){event(3,0,new int[]{id},key);}
  void chord(){down(11,"LEFT");event(5,1,new int[]{11,47},"LEFT","5");}
  void clean(){check(brickPressedKeys.isEmpty(),"native owners remain");check(brickGame.down.isEmpty(),"native key remains");check(shell.brickTouchKeys.isEmpty(),"touch pointer remains");check(shell.brickTouchPressTimes.isEmpty(),"touch feedback remains");check(shell.brickTouchPositions.isEmpty(),"touch position remains");check(shell.brickDirectionPointers.isEmpty(),"direction qualification remains");check(!shell.directionHoldGesture&&shell.holdPointer==-1,"fallback capture remains");check(!shell.brickTouchGesture,"gesture remains");check(shell.brickEscapePointer==-1,"escape remains");}
  static void run(String name,Runnable test){test.run();contracts++;System.out.println("PASS "+name);}
  public static void main(String[] args){
    run("direction plus action and separate release",()->{
      MainActivity h=new MainActivity();h.chord();events(h,"D21","D23");
      h.event(6,0,new int[]{11,47},"LEFT","5");events(h,"D21","D23","U21");
      h.up(47,"5");events(h,"D21","D23","U21","U23");h.clean();
    });
    run("same-key pointers own one core button",()->{
      MainActivity h=new MainActivity();h.down(7,"LEFT");h.event(5,1,new int[]{7,8},"LEFT","LEFT");
      events(h,"D21");h.event(6,0,new int[]{7,8},"LEFT","LEFT");events(h,"D21");
      h.up(8,"LEFT");events(h,"D21","U21");h.clean();
    });
    run("aliases hardware touch and tap release only final owner",()->{
      MainActivity h=new MainActivity();h.down(1,"LEFT");h.event(5,1,new int[]{1,2},"LEFT","4");
      h.brickKey("LEFT",true);h.brickKey("LEFT",true);h.tapBrickKey("4");events(h,"D21");
      h.event(6,0,new int[]{1,2},"LEFT","4");h.brickKey("LEFT",false);h.handler.advance(90);events(h,"D21");
      h.up(2,"4");events(h,"D21","U21");h.clean();
    });
    run("pointer index reordering uses IDs",()->{
      MainActivity h=new MainActivity();h.chord();h.event(2,0,new int[]{47,11},"5","LEFT");events(h,"D21","D23");
      h.event(6,1,new int[]{47,11},"5","LEFT");events(h,"D21","D23","U21");h.up(47,"5");h.clean();
    });
    run("direction slides left right left while action stays held",()->{
      MainActivity h=new MainActivity();h.chord();h.event(2,0,new int[]{47,11},"5","RIGHT");events(h,"D21","D23","U21","D22");
      h.event(2,0,new int[]{11,47},"LEFT","5");events(h,"D21","D23","U21","D22","U22","D21");
      h.event(6,0,new int[]{11,47},"LEFT","5");h.up(47,"5");events(h,"D21","D23","U21","D22","U22","D21","U21","U23");h.clean();
    });
    run("direction neutral and OK keep reentry but no action press",()->{
      for(String neutral:Arrays.asList("","OK","5")){
        MainActivity h=new MainActivity();h.down(11,"LEFT");h.event(2,0,new int[]{11},neutral);events(h,"D21","U21");
        check(h.shell.brickDirectionPointers.contains(11)&&h.shell.brickTouchKeys.isEmpty(),"neutral direction qualification");
        h.event(2,0,new int[]{11},neutral);h.event(2,0,new int[]{11},"RIGHT");events(h,"D21","U21","D22");h.up(11,"RIGHT");events(h,"D21","U21","D22","U22");h.clean();
      }
    });
    run("neutral qualification cleared on cancel pointer up or missing ID",()->{
      for(int finish:new int[]{3,6,2}){MainActivity h=new MainActivity();h.down(11,"LEFT");h.event(2,0,new int[]{11},"OK");
        h.event(finish,0,new int[]{finish==2?47:11},"OK");check(h.shell.brickDirectionPointers.isEmpty(),"neutral capture cleared");
        h.event(2,0,new int[]{11},"RIGHT");h.up(11,"RIGHT");events(h,"D21","U21");h.clean();}
    });
    run("missing direction pointer leaves numeric origin unable to retarget",()->{
      MainActivity h=new MainActivity();h.chord();h.event(2,0,new int[]{47},"5");events(h,"D21","D23","U21");
      h.event(2,0,new int[]{47},"RIGHT");events(h,"D21","D23","U21","U23");h.event(2,0,new int[]{47},"5");h.event(2,0,new int[]{47},"LEFT");events(h,"D21","D23","U21","U23");h.up(47,"LEFT");h.clean();
    });
    run("ACTION_CANCEL releases whole chord once",()->{
      MainActivity h=new MainActivity();h.chord();h.cancel(11,"LEFT");events(h,"D21","D23","U21","U23");h.clean();
      h.cancel(11,"LEFT");events(h,"D21","D23","U21","U23");h.clean();
    });
    run("overlay release clears touch and hardware owners",()->{
      MainActivity h=new MainActivity();h.chord();h.brickKey("4",true);h.brickKey("RIGHT",true);
      h.overlay=new Object();h.releaseBrickInput();h.clean();
      check(new HashSet<>(h.brickGame.events).equals(new HashSet<>(Arrays.asList("D21","D23","D22","U21","U23","U22"))),"overlay events "+h.brickGame.events);
      check(h.brickGame.events.size()==6,"overlay duplicate releases");h.up(47,"5");h.clean();
    });
    run("second-finger help interrupts and releases",()->{
      MainActivity h=new MainActivity();h.chord();h.event(5,2,new int[]{11,47,80},"LEFT","5","1");
      check(h.commands.equals(Arrays.asList("1")),"help command");check(h.overlay!=null,"help overlay");h.clean();events(h,"D21","D23","U21","U23");
    });
    run("short MENU escapes chord with changed index",()->{
      MainActivity h=new MainActivity();h.chord();h.event(5,2,new int[]{11,47,99},"LEFT","5","MENU");
      events(h,"D21","D23","U21","U23");check(h.shell.brickEscapePointer==99&&h.shell.holding,"menu escape capture");
      h.event(6,0,new int[]{11,47,99},"LEFT","5","MENU");check(h.commands.isEmpty(),"unrelated pointer must not activate menu");
      h.handler.advance(100);h.up(99,"MENU");check(h.commands.equals(Arrays.asList("MENU")),"short menu once");
      h.handler.advance(1000);check(h.taskSwitches==0,"short menu canceled hold timer");h.clean();
    });
    run("long MENU escapes once and does not fire short action",()->{
      MainActivity h=new MainActivity();h.chord();h.event(5,2,new int[]{11,47,70},"LEFT","5","MENU");
      h.handler.advance(TaskPolicy.MENU_HOLD_MILLIS);check(h.taskSwitches==1,"long menu action");
      h.up(70,"MENU");h.handler.advance(1000);check(h.commands.isEmpty(),"no extra short menu");check(h.taskSwitches==1,"menu once");h.clean();
    });
    run("long POWER escape retains original power action",()->{
      MainActivity h=new MainActivity();h.chord();h.event(5,2,new int[]{11,47,90},"LEFT","5","POWER");
      events(h,"D21","D23","U21","U23");h.handler.advance(PowerButton.HOLD_MILLIS-1);check(h.powerMenus==0,"power not early");
      h.handler.advance(1);check(h.powerMenus==1,"power menu opened");h.up(90,"POWER");
      h.handler.advance(1000);check(h.powerMenus==1&&h.commands.isEmpty(),"power no second action");h.clean();
    });
    run("escape moving away or CANCEL cancels delayed actions",()->{
      for(String escape:Arrays.asList("MENU","POWER")){
        MainActivity h=new MainActivity();h.chord();h.event(5,2,new int[]{11,47,70},"LEFT","5",escape);
        h.event(2,0,new int[]{70},"RIGHT");h.handler.advance(2000);check(h.taskSwitches==0&&h.powerMenus==0,"move-off canceled escape");h.clean();
        MainActivity c=new MainActivity();c.chord();c.event(5,2,new int[]{11,47,70},"LEFT","5",escape);
        c.cancel(70,escape);c.handler.advance(2000);check(c.taskSwitches==0&&c.powerMenus==0,"cancel stopped escape");c.clean();
      }
    });
    run("overlapping short taps have separate owner tokens",()->{
      MainActivity h=new MainActivity();h.tapBrickKey("5");h.handler.advance(45);h.tapBrickKey("5");
      h.handler.advance(45);events(h,"D23");h.handler.advance(45);events(h,"D23","U23");h.clean();
    });
    run("stale tap release cannot release replacement view",()->{
      MainActivity h=new MainActivity();h.tapBrickKey("5");h.handler.advance(45);BrickGameView old=h.brickGame;h.releaseBrickInput();
      h.brickGame=new BrickGameView();h.tapBrickKey("5");h.handler.advance(45);events(h,"D23");
      check(old.events.equals(Arrays.asList("D23","U23")),"old view released");h.handler.advance(45);events(h,"D23","U23");h.clean();
    });
    run("END and end-as-power stay host-owned with one standby operation",()->{
      for(boolean power:new boolean[]{false,true})for(boolean chord:new boolean[]{false,true}){
        MainActivity h=new MainActivity();h.handset.endAsPower=power;String end=power?"POWER":"END";
        if(chord){h.down(1,"LEFT");h.event(5,1,new int[]{1,9},"LEFT",end);}else h.down(9,end);
        h.up(9,end);h.handler.advance(2000);check(h.standbyCommands==1,"END host operation once");
        check(h.commands.isEmpty(),"END bypasses command/guest sink");
        if(chord)events(h,"D21","U21");else events(h);h.clean();
      }
    });
    run("host gates reject input without owner residue",()->{
      MainActivity h=new MainActivity();check(h.shell.canBeginBrickTouch("LEFT"),"normal touch allowed");
      check(!h.shell.canBeginBrickTouch("POWER")&&!h.shell.canBeginBrickTouch("MENU"),"escape is not game control");
      h.overlay=new Object();check(!h.shell.canBeginBrickTouch("LEFT")&&!h.brickKey("LEFT",true),"overlay gate");h.overlay=null;
      h.taskSwitcherOpen=true;check(!h.shell.canBeginBrickTouch("LEFT"),"task switcher gate");h.taskSwitcherOpen=false;
      h.powered=false;check(!h.shell.canBeginBrickTouch("LEFT"),"power gate");h.powered=true;
      h.booting=true;check(!h.shell.canBeginBrickTouch("LEFT"),"boot gate");h.booting=false;
      h.resumed=false;check(!h.brickKey("LEFT",true),"suspended host gate");h.clean();events(h);
    });
    System.out.println("OK: "+contracts+" production-method contracts; "+checks+" assertions");
  }
}
'''
HOST_TEMPLATE = HOST
for marker, text in {
    'KEY_PREAMBLE': key_preamble,
    'ROOT_FIELDS': root_fields,
    'ROOT_METHODS': root_methods,
    'SHELL_FIELDS': shell_fields,
    'CALLBACKS': callbacks,
    'SHELL_METHODS': shell_methods,
}.items():
    HOST = HOST.replace('/*' + marker + '*/', text)
from frameless_host_test_support import support as frameless_support
HOST = frameless_support(HOST)


def executable(name):
    for key in ('NOKIA_TEST_JAVA_HOME', 'JAVA_HOME'):
        home = os.environ.get(key)
        if home and (Path(home) / 'bin' / name).is_file():
            return str(Path(home) / 'bin' / name)
    found = shutil.which(name)
    if not found:
        raise SystemExit(f'{name} unavailable: put a JDK on PATH or set NOKIA_TEST_JAVA_HOME')
    return found


def main():
    with tempfile.TemporaryDirectory(prefix='nokia-brick-input-') as temp:
        folder = Path(temp)
        motion = folder / 'android/view/MotionEvent.java'
        motion.parent.mkdir(parents=True)
        motion.write_text(MOTION)
        host = folder / 'com/nokia/ultra/MainActivity.java'
        host.parent.mkdir(parents=True)
        host.write_text(HOST)
        task = host.parent / 'TaskPolicy.java'
        task.write_text('package com.nokia.ultra; final class TaskPolicy {\n' + menu_constant[0] + '\n' + policy_methods + '\n}\n')
        inputs = [str(motion), str(host), str(task), str(JAVA / 'PowerButton.java'), str(JAVA / 'HandsetPressMotion.java')]
        print('Production input source SHA256:', hashlib.sha256(SOURCE.encode()).hexdigest(), flush=True)
        print(f'Extracted {len(ROOT_METHODS)+len(SHELL_METHODS)} methods, 2 real hold callbacks and real input fields; 2 host-release structural checks', flush=True)
        subprocess.run([executable('javac'), '-encoding', 'UTF-8', '-d', str(folder / 'classes'), *inputs], check=True)
        subprocess.run([executable('java'), '-ea', '-cp', str(folder / 'classes'), 'com.nokia.ultra.MainActivity'], check=True)


if __name__ == '__main__':
    main()
