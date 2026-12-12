#!/usr/bin/env python3
"""Run extracted production Shell D-pad touch paths on all six handset models.

No Gradle, emulator, Android SDK, or changes to the production source are needed.
All four touch routes, their shared movement helper, fallback, pointer state and
hold callbacks are production code. HandsetModel/KeyMap and hold policies are
real; Android events/views/clocks, key sinks and unrelated host UI are doubles.
The sink checks owner balance and records only first-down/last-up transitions.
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


def block(text, signature):
    """Extract a unique Java body without counting comment/string braces."""
    clean = re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'',
                   lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), text)
    starts = [m.start() for m in re.finditer(re.escape(signature), clean)]
    if len(starts) != 1:
        raise AssertionError(f'Expected unique production declaration {signature!r}; found {starts}')
    start = starts[0]
    depth = 0
    for end in range(clean.index('{', start), len(clean)):
        depth += (clean[end] == '{') - (clean[end] == '}')
        if depth == 0:
            return text[start:end + 1]
    raise AssertionError(f'Unclosed production declaration: {signature}')


MOTION = r'''
package android.view;
public final class MotionEvent {
 public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,
     ACTION_POINTER_DOWN=5,ACTION_POINTER_UP=6;
 final int action,index;final int[] ids;final float[] xs,ys;
 public MotionEvent(int action,int index,int[] ids,float[] xs,float[] ys){
 this.action=action;this.index=index;this.ids=ids;this.xs=xs;this.ys=ys;}
 public int getActionMasked(){return action;}public int getActionIndex(){return index;}
 public int getPointerCount(){return ids.length;}public int getPointerId(int i){return ids[i];}
 public int findPointerIndex(int id){for(int i=0;i<ids.length;i++)if(ids[i]==id)return i;return -1;}
 public float getX(){return xs[0];}public float getY(){return ys[0];}
 public float getX(int i){return xs[i];}public float getY(int i){return ys[i];}
}
'''

HOST = r'''
package com.nokia.ultra;
import java.util.*;
import android.view.MotionEvent;
final class HandsetSkinRenderer {}
public final class MainActivity {
 static final class SystemClock {static long now=100;static long uptimeMillis(){return now;}}
 static final class KeyEvent {static final int KEYCODE_UNKNOWN=0;}
 static class ViewGroup {
  public boolean onTouchEvent(MotionEvent e){return false;}
  public boolean performClick(){return true;}void invalidate(){}
 }
 static final class Handler {
  static final class Pending {final Runnable action;final long due;
   Pending(Runnable a,long t){action=a;due=t;}}
  final List<Pending> pending=new ArrayList<>();
  void postDelayed(Runnable r,long ms){pending.add(new Pending(r,SystemClock.now+ms));}
  void removeCallbacks(Runnable r){pending.removeIf(p->p.action==r);}
  void advance(long ms){long end=SystemClock.now+ms;while(true){Pending next=null;
   for(Pending p:pending)if(p.due<=end&&(next==null||p.due<next.due))next=p;
   if(next==null)break;pending.remove(next);SystemClock.now=next.due;next.action.run();}
   SystemClock.now=end;}
 }
 static final class Sink {
  final Map<String,String> owners=new LinkedHashMap<>();
  final List<String> events=new ArrayList<>();
  boolean change(String owner,String key,boolean down){
   if(down){check(!owners.containsKey(owner),"duplicate owner DOWN "+owner);
    boolean held=owners.containsValue(key);owners.put(owner,key);if(!held)events.add("D"+key);
   }else{String previous=owners.remove(owner);check(key.equals(previous),"unowned/mismatched UP "+owner+":"+key+" was "+previous);
    if(!owners.containsValue(key))events.add("U"+key);}
   return true;
  }
 }
 final class Browser {
  boolean hasHandsetMapping(String key){return accepted(key)||key.equals("END");}
  boolean dispatchHandsetKey(String key,boolean down){return sink.change("browser:"+key,key,down);}
 }
 static final class Media {boolean handleKey(String key,boolean down){return false;}}
 static final class PortableGamesPage {
  boolean handleKey(String key,boolean down,String owner){throw new AssertionError("inactive portable route");}
  void releaseKeys(){}
 }
 PortableGamesPage portableGames;int portableTapSerial;
 final Handler handler=new Handler();final Sink sink=new Sink();
 final HandsetModel handset;final String route;final Shell shell;
 boolean powered=true,booting,taskSwitcherOpen,resumed=true;
 Object overlay,brickGame,mrpGame;Browser browser,flashPlayer;Media mediaPanel;
 String runtimeHeld="",browserHeld="",brickHeld="",mediaHeld="";
 final List<String> commands=new ArrayList<>();int taskSwitches,powerMenus,standbyCommands;
 MainActivity(HandsetModel model,String route){this.handset=model;this.route=route;SystemClock.now=100;
  if(route.equals("browser"))browser=new Browser();
  if(route.equals("brick"))brickGame=new Object();if(route.equals("mrp"))mrpGame=new Object();shell=new Shell();}
 boolean accepted(String key){return Arrays.asList("UP","DOWN","LEFT","RIGHT","OK","5").contains(key);}
 boolean isRuntimeForeground(){return route.equals("runtime")&&resumed;}
 int nativeKey(String key){return accepted(key)||key.equals("END")?1:-1;}
 int brickKeyCode(String key){return accepted(key)?1:0;}int mrpKeyCode(String key){return accepted(key)||key.equals("END")?1:0;}
 boolean runtimeKey(String key,boolean down){
  if(!route.equals("runtime")||(!accepted(key)&&!key.equals("END")))return false;
  return sink.change("runtime:"+key,key,down);}
 boolean brickKey(String key,boolean down){return brickKey(key,down,"fallback:"+key);}
 boolean brickKey(String key,boolean down,String owner){
  if(brickGame==null||!accepted(key))return false;return sink.change("brick:"+owner,key,down);}
 boolean mrpKey(String key,boolean down,String owner){
  if(mrpGame==null||(!accepted(key)&&!key.equals("END")))return false;return sink.change("mrp:"+owner,key,down);}
 boolean browserKey(String key,boolean down){return false;}
 void playKeySound(){}void keyHaptic(boolean strong){}void startBoot(){powered=true;booting=true;}
 void endToStandby(){standbyCommands++;shell.cancelHold();}
 // Menu timer policy has its own executable host suite; these routes check guest contacts.
 boolean beginMenuNavigation(String source,String direction){return false;}
 void cancelMenuNavigation(){}
 void key(String key){/*KEY_PREAMBLE*/commands.add(key);}
 void showTaskSwitcher(){taskSwitches++;taskSwitcherOpen=true;shell.cancelHold();}
 void powerMenu(){powerMenus++;overlay=new Object();shell.cancelHold();}
 /*INTERFACE*/
 final class Shell extends ViewGroup {
  /*FIELDS*/
  /*CALLBACKS*/
  Shell(){scale=.73f;ox=17.25f;oy=31.5f;}
  // Rendering is outside this input contract; source contact maps remain real.
  void pulseAt(String key,float[] point,Long started){}
  boolean canBeginPortableTouch(String key){return false;}
  boolean handlePortableTouch(MotionEvent event){throw new AssertionError("inactive portable route");}
  void beginPortableTouch(MotionEvent event,int index){throw new AssertionError("inactive portable route");}
  void releasePortableTouches(){}
  /*METHODS*/
 }
 static int checks,cases,failures;static String context="";
 static void check(boolean okay,String message){checks++;if(!okay)throw new AssertionError(context+": "+message);}
 static void run(String name,Runnable test){context=name;cases++;try{test.run();}
  catch(AssertionError failure){failures++;System.err.println("FAIL "+name+" -- "+failure.getMessage());}}
 static boolean direction(String key){return Arrays.asList("UP","DOWN","LEFT","RIGHT").contains(key);}
 float[] point(String key){
  if(key.isEmpty())return new float[]{handset.lcdLeft+handset.lcdWidth/2f,handset.lcdTop+handset.lcdHeight/2f};
  if(key.equals("OUTSIDE"))return new float[]{-20,-20};
  float[] b=handset.isQd()&&key.equals("OK")?handset.keyBounds(key,451,523)
      :handset.keyBounds(key,handset.width/2f,handset.height/2f);
  float[] p={(b[0]+b[2])/2,(b[1]+b[3])/2};
  check(handset.keyAt(p[0],p[1]).equals(key),"real geometry fixture "+key+" at "+Arrays.toString(p));return p;
 }
 void at(int action,int index,int[] ids,float[]... points){
  check(ids.length==points.length,"pointer count");float[] xs=new float[ids.length],ys=new float[ids.length];
  for(int i=0;i<ids.length;i++){xs[i]=shell.ox+points[i][0]*shell.scale;ys[i]=shell.oy+points[i][1]*shell.scale;}
  shell.onTouchEvent(new MotionEvent(action,index,ids,xs,ys));
 }
 void event(int action,int index,int[] ids,String... keys){float[][] points=new float[keys.length][];
  for(int i=0;i<keys.length;i++)points[i]=point(keys[i]);at(action,index,ids,points);}
 void down(int id,String key){event(0,0,new int[]{id},key);}void move(int id,String key){event(2,0,new int[]{id},key);}
 void up(int id,String key){event(1,0,new int[]{id},key);}void cancel(int id,String key){event(3,0,new int[]{id},key);}
 Map<Integer,String> contacts(){return switch(route){case "runtime"->shell.runtimeTouchKeys;
  case "browser"->shell.browserTouchKeys;case "brick"->shell.brickTouchKeys;case "mrp"->shell.mrpTouchKeys;
  default->throw new AssertionError("fallback has one hold owner");};}
 Set<Integer> pointers(){return switch(route){case "runtime"->shell.runtimeDirectionPointers;
  case "browser"->shell.browserDirectionPointers;case "brick"->shell.brickDirectionPointers;
  case "mrp"->shell.mrpDirectionPointers;default->throw new AssertionError("fallback has one hold owner");};}
 void held(String... keys){Set<String> wanted=new HashSet<>(Arrays.asList(keys));
  check(new HashSet<>(sink.owners.values()).equals(wanted),"held "+sink.owners+" expected "+wanted);}
 void events(String... wanted){check(sink.events.equals(Arrays.asList(wanted)),"events "+sink.events+" expected "+Arrays.toString(wanted));}
 void commands(String... wanted){check(commands.equals(Arrays.asList(wanted)),"commands "+commands+" expected "+Arrays.toString(wanted));}
 void clean(){held();
  check(shell.runtimeTouchKeys.isEmpty()&&shell.browserTouchKeys.isEmpty()&&shell.brickTouchKeys.isEmpty()&&shell.mrpTouchKeys.isEmpty(),"contact keys cleared");
  check(shell.runtimeDirectionPointers.isEmpty()&&shell.browserDirectionPointers.isEmpty()&&shell.brickDirectionPointers.isEmpty()&&shell.mrpDirectionPointers.isEmpty(),"direction eligibility cleared");
  check(shell.runtimeTouchPositions.isEmpty()&&shell.browserTouchPositions.isEmpty()&&shell.brickTouchPositions.isEmpty()&&shell.mrpTouchPositions.isEmpty(),"contact positions cleared");
  check(shell.runtimeTouchPressTimes.isEmpty()&&shell.browserTouchPressTimes.isEmpty()&&shell.brickTouchPressTimes.isEmpty()&&shell.mrpTouchPressTimes.isEmpty(),"contact press times cleared");
  check(!shell.runtimeTouchGesture&&!shell.browserTouchGesture&&!shell.brickTouchGesture&&!shell.mrpTouchGesture,"route flags cleared");
  check(shell.runtimeEscapePointer<0&&shell.browserEscapePointer<0&&shell.brickEscapePointer<0&&shell.mrpEscapePointer<0,"escape IDs cleared");
  check(!shell.holding&&shell.pressed.isEmpty()&&shell.holdPointer<0&&!shell.directionHoldGesture,"fallback capture cleared");
  check(handler.pending.isEmpty(),"long press callbacks cleared");
 }
 void late(int id){int before=sink.events.size(),commandsBefore=commands.size();move(id,"RIGHT");up(id,"RIGHT");
  check(sink.events.size()==before&&commands.size()==commandsBefore,"late MOVE/UP must not resurrect a pointer");clean();}
 void directionPath(){
  down(71,"LEFT");held("LEFT");move(71,"LEFT");events("DLEFT");
  for(String neutral:new String[]{"OK","","OUTSIDE","5","MENU","POWER"}){
   move(71,neutral);held();check(pointers().contains(71),"neutral retains capture "+neutral);
   move(71,"RIGHT");held("RIGHT");move(71,"LEFT");held("LEFT");}
  commands();up(71,"LEFT");clean();late(71);
 }
 void duplicateOwners(){
  down(7,"LEFT");event(5,1,new int[]{7,83},"LEFT","LEFT");events("DLEFT");
  check(contacts().size()==2&&pointers().size()==2,"both same-key owners recorded");
  event(2,0,new int[]{83,7},"LEFT","RIGHT");held("LEFT","RIGHT");
  event(6,0,new int[]{83,7},"LEFT","RIGHT");held("RIGHT");events("DLEFT","DRIGHT","ULEFT");
  up(7,"RIGHT");events("DLEFT","DRIGHT","ULEFT","URIGHT");clean();
  MainActivity c=new MainActivity(handset,route);c.down(7,"UP");c.event(5,1,new int[]{7,83},"UP","UP");
  c.event(6,0,new int[]{7,83},"UP","UP");c.events("DUP");c.held("UP");
  c.up(83,"UP");c.events("DUP","UUP");c.clean();
  MainActivity swap=new MainActivity(handset,route);swap.down(7,"LEFT");
  swap.event(5,1,new int[]{7,83},"LEFT","RIGHT");
  swap.event(2,0,new int[]{83,7},"LEFT","RIGHT");swap.held("LEFT","RIGHT");
  check("RIGHT".equals(swap.contacts().get(7))&&"LEFT".equals(swap.contacts().get(83)),"each pointer owns its switched direction");
  swap.event(6,1,new int[]{83,7},"LEFT","RIGHT");swap.held("LEFT");swap.up(83,"LEFT");swap.clean();
 }
 void actionChord(){
  down(41,"LEFT");event(5,1,new int[]{41,99},"LEFT","5");held("LEFT","5");
  event(2,0,new int[]{99,41},"5","OK");held("5");
  event(2,0,new int[]{99,41},"5","DOWN");held("5","DOWN");
  event(6,1,new int[]{99,41},"5","DOWN");held("5");up(99,"5");clean();commands();
 }
 void nonDirection(){
  down(41,"5");move(41,"RIGHT");held();check(pointers().isEmpty(),"action key never gains direction eligibility");
  move(41,"5");move(41,"LEFT");events("D5","U5");commands();up(41,"LEFT");clean();
  MainActivity c=new MainActivity(handset,route);c.down(41,"OK");c.move(41,"UP");c.move(41,"OK");c.up(41,"OK");
  c.events("DOK","UOK");c.commands();c.clean();
 }
 void cancelAndMissing(){
  MainActivity released=new MainActivity(handset,route);released.down(15,"UP");
  released.event(5,1,new int[]{15,90},"UP","5");released.event(2,0,new int[]{15,90},"OK","5");
  released.event(6,0,new int[]{15,90},"OK","5");
  check(!released.pointers().contains(15),"neutral POINTER_UP removes direction eligibility");
  released.event(2,0,new int[]{15,90},"LEFT","5");released.held("5");
  released.up(90,"5");released.clean();
  for(boolean neutral:new boolean[]{false,true}){
   MainActivity c=new MainActivity(handset,route);c.down(15,"UP");if(neutral)c.move(15,"OK");
   c.cancel(15,"OK");c.clean();c.cancel(15,"OK");c.clean();c.late(15);
   MainActivity m=new MainActivity(handset,route);m.down(15,"UP");if(neutral)m.move(15,"OK");
   m.event(2,0,new int[]{90},"RIGHT");m.held();check(!m.pointers().contains(15),"missing ID loses eligibility");
   m.move(15,"LEFT");m.held();m.up(15,"LEFT");m.events("DUP","UUP");m.clean();
   MainActivity reset=new MainActivity(handset,route);reset.down(15,"UP");if(neutral)reset.move(15,"OK");
   reset.shell.cancelHold();reset.clean();reset.late(15);
  }
 }
 void escape(){
  for(String key:new String[]{"MENU","POWER"}){
   MainActivity c=new MainActivity(handset,route);c.down(3,"LEFT");
   c.event(5,1,new int[]{3,99},"LEFT",key);c.held();check(c.pointers().isEmpty(),"escape ends direction capture");
   c.event(6,0,new int[]{3,99},"LEFT",key);c.commands();c.up(99,key);if(key.equals("POWER")&&handset.usesEndAsPower()){c.commands();check(c.standbyCommands==1,"short end-as-power host standby");}else c.commands(key);c.clean();c.late(3);
   MainActivity hold=new MainActivity(handset,route);hold.down(3,"LEFT");
   hold.event(5,1,new int[]{3,99},"LEFT",key);hold.handler.advance(key.equals("MENU")?TaskPolicy.MENU_HOLD_MILLIS:PowerButton.HOLD_MILLIS);
   check(key.equals("MENU")?hold.taskSwitches==1:hold.powerMenus==1,"long escape action");
   hold.up(99,key);hold.handler.advance(2000);hold.commands();hold.clean();
   MainActivity cancel=new MainActivity(handset,route);cancel.down(3,"LEFT");
   cancel.event(5,1,new int[]{3,99},"LEFT",key);cancel.move(99,"RIGHT");cancel.handler.advance(2000);
   check(cancel.taskSwitches==0&&cancel.powerMenus==0,"moving escape cancels timers");cancel.commands();cancel.clean();
  }
 }
 void endHost(){
   String end=handset.usesEndAsPower()?"POWER":"END";
   for(boolean chord:new boolean[]{false,true}){
    MainActivity c=new MainActivity(handset,route);
    if(chord){c.down(3,"LEFT");c.event(5,1,new int[]{3,99},"LEFT",end);}else c.down(99,end);
    c.up(99,end);c.handler.advance(2000);check(c.standbyCommands==1,"END triggers one host operation");
    c.commands();if(chord)c.events("DLEFT","ULEFT");else c.events();c.clean();c.late(3);
   }
   // Direct END command must also outrank popup and task-switcher consumers.
   for(int state=0;state<3;state++){
    MainActivity c=new MainActivity(handset,route);if(state==1)c.overlay=new Object();if(state==2)c.taskSwitcherOpen=true;
    c.key("END");check(c.standbyCommands==1,"END before UI consumer "+state);c.commands();c.clean();
   }
  }
 void boundarySweep(){
  // Traverse real outer rocker diagonals, edge, center and surrounding body.
  // The independent oracle is the real geometry's hit, restricted to four directions.
  float[] left=point("LEFT"),right=point("RIGHT"),up=point("UP"),down=point("DOWN"),center=point("OK");
  List<float[]> path=new ArrayList<>();path.add(left);
  for(int i=0;i<=160;i++){double a=2*Math.PI*i/160;
   path.add(new float[]{center[0]+(right[0]-left[0])*.56f*(float)Math.cos(a),
       center[1]+(down[1]-up[1])*.56f*(float)Math.sin(a)});}
  for(int i=0;i<=80;i++)path.add(new float[]{left[0]-30+(right[0]-left[0]+60)*i/80f,center[1]});
  List<String> expected=new ArrayList<>();String previous="";
  for(int i=0;i<path.size();i++){float[] p=path.get(i);String hit=handset.keyAt(p[0],p[1]);String next=direction(hit)?hit:"";
   if(!next.equals(previous)){
    if(route.equals("fallback")){if(!next.isEmpty())expected.add(next);}
    else{if(!previous.isEmpty())expected.add("U"+previous);if(!next.isEmpty())expected.add("D"+next);}
    previous=next;
   }
   at(i==0?0:2,0,new int[]{56},p);
   check((route.equals("fallback")?commands:sink.events).equals(expected),"boundary step "+i+" key "+hit+" got "+(route.equals("fallback")?commands:sink.events)+" expected "+expected);
   if(!route.equals("fallback")){if(next.isEmpty())held();else held(next);}
  }
  cancel(56,"");clean();late(56);
 }
 void fallbackPath(){
  down(17,"LEFT");commands("LEFT");move(17,"LEFT");commands("LEFT");
  move(17,"OK");check(shell.directionHoldGesture,"fallback center retains capture");commands("LEFT");
  move(17,"RIGHT");commands("LEFT","RIGHT");move(17,"");move(17,"RIGHT");commands("LEFT","RIGHT","RIGHT");
  move(17,"MENU");move(17,"POWER");handler.advance(2000);check(taskSwitches==0&&powerMenus==0,"direction slide never activates escape");
  move(17,"DOWN");up(17,"DOWN");commands("LEFT","RIGHT","RIGHT","DOWN");clean();late(17);
 }
 void fallbackPointer(){
  down(17,"LEFT");event(5,1,new int[]{17,81},"LEFT","UP");
  event(2,0,new int[]{81,17},"UP","RIGHT");commands("LEFT","RIGHT");
  event(6,0,new int[]{81,17},"UP","RIGHT");move(17,"DOWN");commands("LEFT","RIGHT","DOWN");
  up(17,"DOWN");commands("LEFT","RIGHT","DOWN");clean();
  MainActivity c=new MainActivity(handset,"fallback");c.down(17,"LEFT");c.event(5,1,new int[]{17,81},"LEFT","UP");
  c.event(6,0,new int[]{17,81},"LEFT","UP");c.clean();c.move(81,"RIGHT");c.up(81,"RIGHT");c.commands("LEFT");c.clean();
 }
 void fallbackCancel(){
  for(boolean neutral:new boolean[]{false,true}){
   MainActivity c=new MainActivity(handset,"fallback");c.down(17,"LEFT");if(neutral)c.move(17,"OK");
   c.cancel(17,"OK");c.cancel(17,"OK");c.commands("LEFT");c.clean();c.late(17);
   MainActivity m=new MainActivity(handset,"fallback");m.down(17,"LEFT");if(neutral)m.move(17,"OK");
   m.event(2,0,new int[]{81},"RIGHT");m.clean();m.move(17,"DOWN");m.up(17,"DOWN");m.commands("LEFT");m.clean();
   MainActivity reset=new MainActivity(handset,"fallback");reset.down(17,"LEFT");if(neutral)reset.move(17,"OK");
   reset.shell.cancelHold();reset.clean();reset.late(17);
  }
  MainActivity action=new MainActivity(handset,"fallback");action.down(17,"5");action.move(17,"RIGHT");action.move(17,"5");action.up(17,"5");
  action.commands();action.clean();
 }
 public static void main(String[] args){
  check(HandsetModel.all().length==7,"seven handset models");
  for(HandsetModel model:HandsetModel.all()){
   if(model.isFrameless())continue;
   for(String route:new String[]{"runtime","browser","brick","mrp"}){
    String prefix=model.id+"/"+route+"/";
    run(prefix+"direction neutral reentry",()->new MainActivity(model,route).directionPath());
    run(prefix+"same-key two-finger ownership and reorder",()->new MainActivity(model,route).duplicateOwners());
    run(prefix+"direction plus action",()->new MainActivity(model,route).actionChord());
    run(prefix+"non-direction no retarget",()->new MainActivity(model,route).nonDirection());
    run(prefix+"cancel missing and late events",()->new MainActivity(model,route).cancelAndMissing());
    run(prefix+"short long and canceled escape",()->new MainActivity(model,route).escape());
    run(prefix+"host END from single touch and chord",()->new MainActivity(model,route).endHost());
     run(prefix+"real rocker boundary sweep",()->new MainActivity(model,route).boundarySweep());
   }
   run(model.id+"/fallback/immediate direction and reentry",()->new MainActivity(model,"fallback").fallbackPath());
   run(model.id+"/fallback/pointer ownership",()->new MainActivity(model,"fallback").fallbackPointer());
   run(model.id+"/fallback/cancel missing and action",()->new MainActivity(model,"fallback").fallbackCancel());
   run(model.id+"/fallback/real rocker boundary sweep",()->new MainActivity(model,"fallback").boundarySweep());
   System.out.println("Checked four touch routes and fallback for "+model.label);
  }
  System.out.println((failures==0?"OK":"FAILED")+": "+cases+" production Shell contracts; "+checks+" assertions; "+failures+" failures");
  if(failures>0)throw new AssertionError(failures+" D-pad contracts failed");
 }
}
'''


def executable(name):
    for variable in ('NOKIA_TEST_JAVA_HOME', 'JAVA_HOME'):
        home = os.environ.get(variable)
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
    source = (JAVA / 'MainActivity.java').read_text()
    shell = block(source, 'private final class Shell extends ViewGroup')
    methods = [
        'String touchKeyAt(float x, float y)',
        'private boolean isDirectionKey(String key)',
        'private void moveTouchContacts(',
        'private void beginDirectionHold(String key, float x, float y, int pointer)',
        'public boolean onTouchEvent(android.view.MotionEvent e)',
        'void beginHold(String key, float x, float y)',
        'void cancelHold()',
    'void cancelHold(boolean releaseExternal)',
        'void endHold(boolean activate)',
    ]
    for route in ('Runtime', 'Browser', 'Brick', 'Mrp'):
        methods.extend([
            f'private boolean canBegin{route}Touch(String key)',
            f'private void begin{route}Touch(MotionEvent event, int index)',
            f'private void release{route}Touch(',
            f'private void release{route}Touches()',
            f'private boolean handle{route}Touch(MotionEvent event)',
        ])
    # Preserve the actual early command gate; unrelated UI command bodies are sinks.
    key_method = block(source, 'private void key(String key)')
    key_preamble = key_method[key_method.index('{') + 1:key_method.index('    if (taskSwitcherOpen)')]
    substitutions = {
        'KEY_PREAMBLE': key_preamble,
        'INTERFACE': block(source, 'private interface TouchContactAction'),
        'FIELDS': shell[shell.index('final PowerButton power ='):shell.index('final Runnable hold =')],
        'CALLBACKS': '\n'.join(block(shell, signature) + ';' for signature in
                               ('final Runnable hold =', 'final Runnable menuHold =')),
        'METHODS': '\n'.join(block(shell, signature) for signature in methods),
    }
    host = HOST
    for marker, body in substitutions.items():
        host = host.replace('/*' + marker + '*/', body)
    from frameless_host_test_support import support as frameless_support
    host = frameless_support(host)
    policy = (JAVA / 'TaskPolicy.java').read_text()
    menu_constant = re.search(r'static final long MENU_HOLD_MILLIS\s*=\s*\d+\s*;', policy)
    assert menu_constant, 'Missing production menu-hold constant'
    policy_methods = '\n'.join(block(policy, signature) for signature in (
        'static boolean isLongMenuPress(long elapsedMillis)',
        'static boolean shouldRunShortMenuAction(long elapsedMillis, boolean longPressFired)',
    ))
    with tempfile.TemporaryDirectory(prefix='nokia-dpad-slide-') as temp:
        folder = Path(temp)
        motion = folder / 'android/view/MotionEvent.java'
        motion.parent.mkdir(parents=True)
        motion.write_text(MOTION)
        main_java = folder / 'com/nokia/ultra/MainActivity.java'
        main_java.parent.mkdir(parents=True)
        main_java.write_text(host)
        task = main_java.parent / 'TaskPolicy.java'
        task.write_text('package com.nokia.ultra; final class TaskPolicy {\n' + menu_constant[0] +
                        '\n' + policy_methods + '\n}\n')
        inputs = [motion, main_java, task] + [JAVA / name for name in
                 ('HandsetModel.java', 'KeyMap.java', 'PowerButton.java', 'HandsetPressMotion.java')]
        print('Production MainActivity SHA256:', hashlib.sha256(source.encode()).hexdigest(), flush=True)
        print(f'Extracted {len(methods)} production Shell methods, real contact fields and 2 hold callbacks; '
              '6 real handset geometries, 4 touch routes and fallback', flush=True)
        subprocess.run([executable('javac'), '-encoding', 'UTF-8', '-d', str(folder / 'classes'),
                        *map(str, inputs)], check=True)
        subprocess.run([executable('java'), '-ea', '-cp', str(folder / 'classes'),
                        'com.nokia.ultra.MainActivity'], check=True)


if __name__ == '__main__':
    main()
