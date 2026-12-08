#!/usr/bin/env python3
"""Compile unmodified production MRP/physical/touch and installer methods on a JVM.

Android events, views, clocks, file listings and UI are doubles. Lifecycle checks
are source-order assertions, not claims of Android/device/native execution.
Uses the brick harness's parsing/template utilities without running its tests.
"""
from pathlib import Path
import hashlib
import importlib.util
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / 'app/src/main/java/com/nokia/ultra'
spec = importlib.util.spec_from_file_location('brick_contract', ROOT / 'tools/test-brick-input.py')
base = importlib.util.module_from_spec(spec)
spec.loader.exec_module(base)
SOURCE, block = base.SOURCE, base.block

MRP_ROOT = [
    'private int mrpKeyCode(String key)',
    'private boolean mrpKey(String key, boolean down, String owner)',
    'private void releaseMrpInput()',
    'private boolean mrpCommand(String key)',
    'public boolean dispatchKeyEvent(KeyEvent event)',
]
MRP_SHELL = [
    'private boolean canBeginMrpTouch(String key)',
    'private void beginMrpTouch(MotionEvent event, int index)',
    'private void releaseMrpTouch(int pointer)',
    'private void releaseMrpTouches()',
    'private boolean handleMrpTouch(MotionEvent event)',
]
structural_checks = 0


def require(good, why):
    global structural_checks
    assert good, why
    structural_checks += 1


# Route ordering protects popup navigation and keeps MRP ahead of brick routing.
key = block(SOURCE, 'private void key(String key)')
require(key.index('if (overlay != null)') < key.index('if (mrpCommand(key))')
        < key.index('if (brickCommand(key))'), 'MRP command must follow popup handling and precede brick')
for signature in [
    'private void sheetContent(String name, String text, String[] labels, Runnable[] run)',
    'private void inputOverlay(String heading, String initial, TextResult save, Runnable cancel,\n      InputConfiguration configure)',
]:
    method = block(SOURCE, signature)
    require(method.index('dismissOverlay();') < method.index('releaseMrpInput();')
            < method.index('mrpGame.onHostPause();') < method.index('overlay = new FrameLayout'),
            'Overlay must release/pause MRP after dismiss has resumed the old view: ' + signature)
switcher = block(SOURCE, 'private void showTaskSwitcher()')
release_task = block(SOURCE, 'private void releaseTaskInputForOverlay()')
require(switcher.index('dismissOverlay();') < switcher.index('releaseTaskInputForOverlay();')
        < switcher.index('overlay = new FrameLayout'), 'Switcher must release after dismiss')
require(release_task.index('releaseMrpInput();') < release_task.index('mrpGame.onHostPause();'),
        'Switcher release must pause MRP')
for signature in ['public void onPause()']:
    require('releaseMrpInput();' in block(SOURCE, signature), signature + ' must release MRP')
dismiss = block(SOURCE, 'private void dismissOverlay()')
require('if (mrpGame != null && resumed) mrpGame.onHostResume();' in dismiss,
        'Dismiss must resume only when the host is resumed')
choose = block(SOURCE, 'private void chooseInstallPackage()')
require('fileRoots("packages")' in choose, 'Install chooser must use in-screen package roots')
require('PACKAGE_FILE' not in base.masked(SOURCE), 'Obsolete system picker request/result must be removed')
for signature in ['private void chooseInstallPackage()', 'private void fileRoots(String type)',
                  'private void files(String name, String key, String type)']:
    require('ACTION_OPEN_DOCUMENT' not in block(SOURCE, signature), 'Install navigation must stay internal')
view_file = block(SOURCE, 'private void viewFile(DeviceServices.Row row)')
require('if (isInstallPackageName(row.title))' in view_file and 'installPackage(row);' in view_file,
        'Internal file activation must route recognized installer files')
stage = block(SOURCE, 'private File stagePackage(DeviceServices.Row row) throws IOException')
require('MIDlet-Jar-URL' in stage and 'sibling.isFile()' in stage,
        'Internal JAD selection must retain adjacent JAR resolution')

KEY_EVENT = r'''
package android.view;
public final class KeyEvent {
  public static final int ACTION_DOWN=0,ACTION_UP=1,FLAG_SOFT_KEYBOARD=2;
  public static final int KEYCODE_UNKNOWN=0,KEYCODE_SOFT_LEFT=1,KEYCODE_SOFT_RIGHT=2,
      KEYCODE_BACK=4,KEYCODE_CALL=5,KEYCODE_ENDCALL=6,KEYCODE_0=7,KEYCODE_9=16,
      KEYCODE_STAR=17,KEYCODE_POUND=18,KEYCODE_DPAD_UP=19,KEYCODE_DPAD_DOWN=20,
      KEYCODE_DPAD_LEFT=21,KEYCODE_DPAD_RIGHT=22,KEYCODE_DPAD_CENTER=23,
      KEYCODE_VOLUME_UP=24,KEYCODE_VOLUME_DOWN=25,KEYCODE_CLEAR=28,KEYCODE_CAMERA=27,
      KEYCODE_ENTER=66,KEYCODE_DEL=67,KEYCODE_MENU=82,KEYCODE_BUTTON_A=96,
      KEYCODE_BUTTON_B=97,KEYCODE_FORWARD_DEL=112,KEYCODE_MEDIA_PLAY_PAUSE=85,
      KEYCODE_MEDIA_NEXT=87,KEYCODE_MEDIA_PREVIOUS=88,KEYCODE_MEDIA_PLAY=126,
      KEYCODE_MEDIA_PAUSE=127;
  private final int action,code,repeat,flags; private int device;
  public KeyEvent(int action,int code,int repeat){this(action,code,repeat,0);}
  public KeyEvent(int action,int code,int repeat,int flags){this.action=action;this.code=code;this.repeat=repeat;this.flags=flags;}
  public KeyEvent(long down,long when,int action,int code,int repeat,int meta,int device,int scan,int flags,int source){this(action,code,repeat,flags);this.device=device;}
  public long getDownTime(){return 0;} public long getEventTime(){return 0;}
  public int getMetaState(){return 0;} public int getDeviceId(){return device;} public int getScanCode(){return 0;} public int getSource(){return 0;}
  public int getAction(){return action;} public int getKeyCode(){return code;}
  public int getRepeatCount(){return repeat;} public int getFlags(){return flags;}
}
'''

EXTRA_HOST = r'''
  static class MrpGameView {
    final List<String> events=new ArrayList<>(); final Set<Integer> down=new LinkedHashSet<>();
    void keyDown(int code){check(MrpRuntimeKeys.map(code)>=0,"mapped native code");check(down.add(code),"duplicate native down");events.add("D"+code);}
    void keyUp(int code){check(down.remove(code),"unowned native up");events.add("U"+code);}
    void releaseAllKeys(){for(Integer code:new ArrayList<>(down))keyUp(code);}
  }
  static class MaopaoCommunityView extends MrpGameView {
    Runnable navigate;
    @Override void keyDown(int code){super.keyDown(code);if(navigate!=null)navigate.run();}
  }
  static final class EditText {}
  final Map<Integer,EditText> javaEditorHardwareKeys=new LinkedHashMap<>();
  boolean javaRunning,nativeRunning; String javaTaskId="",nativeTaskId="",activeTaskId="";
  EditText editor;boolean captureEditor;
  EditText getInlineTextInputEditor(){return editor;}
  boolean isNativeEditorHardwareKey(KeyEvent e){return captureEditor;}
  static final class Guide {boolean capture;int dispatches;boolean handleKey(KeyEvent e){dispatches++;return capture;}}
  Guide handsetGuide; Object browser,flashPlayer; int options,help,communityOptions;
  boolean captureBrowser;int browserDispatches;
  boolean isBrowserInput(KeyEvent e){return captureBrowser;}
  boolean dispatchBrowserInput(KeyEvent e){browserDispatches++;return captureBrowser;}
  void mrpOptions(){options++;overlay=new Object();releaseMrpInput();}
  void mrpCommunityOptions(){communityOptions++;overlay=new Object();releaseMrpInput();}
  void mrpHelp(){help++;}
  void physical(int action,int code,int repeat){dispatchKeyEvent(new KeyEvent(action,code,repeat));}
  static void mrpEvents(MainActivity h,String... wanted){check(h.mrpGame.events.equals(Arrays.asList(wanted)),"MRP events "+h.mrpGame.events+" != "+Arrays.toString(wanted));}
  void cleanMrp(){check(mrpPressedKeys.isEmpty(),"MRP owners remain");check(mrpGame.down.isEmpty(),"MRP native keys remain");check(shell.mrpTouchKeys.isEmpty(),"MRP touch pointers remain");check(shell.mrpTouchPressTimes.isEmpty(),"MRP touch times remain");check(shell.mrpTouchPositions.isEmpty()&&shell.mrpDirectionPointers.isEmpty(),"MRP direction/position residue");check(!shell.directionHoldGesture&&shell.holdPointer==-1,"fallback capture residue");check(!shell.mrpTouchGesture&&shell.mrpEscapePointer==-1,"MRP gesture remains");}
'''

TESTS = r'''
  public static void main(String[] args){
    run("every handset key maps through the real native enumeration",()->{
      MainActivity h=new MainActivity();
      for(int i=0;i<10;i++)check(MrpRuntimeKeys.map(h.mrpKeyCode(""+i))==i,"numeric key "+i);
      String[] names={"*","#","UP","DOWN","LEFT","RIGHT","END","SOFT_LEFT","SOFT_RIGHT","CALL","OK","CLEAR"};
      int[] wanted={10,11,12,13,14,15,16,17,18,19,20,23};
      for(int i=0;i<names.length;i++)check(MrpRuntimeKeys.map(h.mrpKeyCode(names[i]))==wanted[i],"MRP key "+names[i]);
      for(String s:Arrays.asList("CAMERA","PROFILE","MEDIA","MUSIC","PLAY","POWER"))check(MrpRuntimeKeys.map(h.mrpKeyCode(s))==20,"confirm alias "+s);
      for(String s:Arrays.asList("VOLUME_UP","PREVIOUS","MEDIA_PREVIOUS"))check(MrpRuntimeKeys.map(h.mrpKeyCode(s))==12,"up alias "+s);
      for(String s:Arrays.asList("VOLUME_DOWN","NEXT","MEDIA_NEXT"))check(MrpRuntimeKeys.map(h.mrpKeyCode(s))==13,"down alias "+s);
      h.handset.endAsPower=true;check(MrpRuntimeKeys.map(h.mrpKeyCode("POWER"))==16,"end-as-power handset");
      check(h.mrpKeyCode("MENU")==0&&h.mrpKeyCode("unknown")==0,"reserved keys");
      check(MrpRuntimeKeys.map(98765)==-1,"unknown native key");
    });
    run("numeric keys preserve numeric meaning",()->{
      MainActivity h=new MainActivity();h.down(11,"LEFT");h.event(5,1,new int[]{11,47},"LEFT","5");
      mrpEvents(h,"D21","D12");h.event(6,0,new int[]{11,47},"LEFT","5");mrpEvents(h,"D21","D12","U21");
      h.up(47,"5");mrpEvents(h,"D21","D12","U21","U12");h.cleanMrp();
    });
    run("alias touch pointers and physical aliases release only last owner",()->{
      MainActivity h=new MainActivity();h.down(1,"OK");h.event(5,1,new int[]{1,2},"OK","CAMERA");
      h.physical(0,KeyEvent.KEYCODE_ENTER,0);h.physical(0,KeyEvent.KEYCODE_DPAD_CENTER,0);
      mrpEvents(h,"D23");h.event(6,0,new int[]{1,2},"OK","CAMERA");h.physical(1,KeyEvent.KEYCODE_ENTER,0);
      h.up(2,"CAMERA");mrpEvents(h,"D23");h.physical(1,KeyEvent.KEYCODE_DPAD_CENTER,0);mrpEvents(h,"D23","U23");h.cleanMrp();
    });
    run("external devices retain MRP ownership and cancellation balances directions",()->{
      MainActivity h=new MainActivity();
      for(int device:new int[]{7,8})h.dispatchKeyEvent(new KeyEvent(0,0,0,21,0,0,device,0,0,0));
      h.down(1,"LEFT");mrpEvents(h,"D21");
      h.dispatchKeyEvent(new KeyEvent(0,0,1,21,0,0,7,0,0,0));h.up(1,"LEFT");mrpEvents(h,"D21");
      h.dispatchKeyEvent(new KeyEvent(0,0,1,21,0,0,8,0,0,0));mrpEvents(h,"D21","U21");h.cleanMrp();
      h=new MainActivity();for(int code:new int[]{19,20,21,22})h.dispatchKeyEvent(new KeyEvent(0,0,0,code,0,0,7,0,0,0));
      h.down(1,"LEFT");h.shell.cancelHold();h.cleanMrp();
      check(h.mrpGame.events.size()==8&&h.shell.externalMrpKeys.isEmpty(),"cancel balances directions and touch alias");
    });
    run("physical repeat is consumed without duplicate down or tap",()->{
      MainActivity h=new MainActivity();h.physical(0,KeyEvent.KEYCODE_DPAD_LEFT,0);
      h.physical(0,KeyEvent.KEYCODE_DPAD_LEFT,1);h.physical(0,KeyEvent.KEYCODE_DPAD_LEFT,7);
      mrpEvents(h,"D21");check(h.handler.pending.isEmpty(),"physical input is held not a short tap");
      h.physical(1,KeyEvent.KEYCODE_DPAD_LEFT,0);mrpEvents(h,"D21","U21");h.cleanMrp();
    });
    run("physical mapping preserves digits soft keys call clear star pound",()->{
      MainActivity h=new MainActivity();
      int[] codes={7,8,9,10,11,12,13,14,15,16,1,2,5,67,17,18};
      for(int c:codes){h.physical(0,c,0);check(h.mrpGame.down.contains(c),"physical down "+c);h.physical(1,c,0);}
      h.cleanMrp();check(h.mrpGame.events.size()==codes.length*2,"each key balanced");
    });
    run("physical END is host-owned before guide browser editor and game input",()->{
      for(int state=0;state<7;state++){MainActivity h=new MainActivity();MrpGameView game=h.mrpGame;
        switch(state){
          case 1:h.browser=new Object();h.captureBrowser=true;break;
          case 2:h.overlay=new Object();break;
          case 3:h.taskSwitcherOpen=true;break;
          case 4:h.handsetGuide=new Guide();h.handsetGuide.capture=true;break;
          case 5:h.brickGame=new BrickGameView();h.mrpGame=null;break;
          case 6:h.javaRunning=true;h.javaTaskId=h.activeTaskId="java";h.editor=new EditText();h.captureEditor=true;h.captureDefault=true;break;
        }
        check(h.dispatchKeyEvent(new KeyEvent(0,KeyEvent.KEYCODE_ENDCALL,0)),"END down consumed by host "+state);
        check(h.dispatchKeyEvent(new KeyEvent(0,KeyEvent.KEYCODE_ENDCALL,3)),"END repeat consumed");
        check(h.dispatchKeyEvent(new KeyEvent(1,KeyEvent.KEYCODE_ENDCALL,0)),"END up consumed");
        check(h.standbyCommands==1,"one standby operation per END press "+state);
        check(game.events.isEmpty()&&h.mrpPressedKeys.isEmpty(),"END never reaches MRP");
        check(h.brickGame==null||h.brickGame.events.isEmpty(),"END never reaches brick");
        check(h.browserDispatches==0&&h.defaultEvents.isEmpty(),"END bypasses browser and superclass/editor");
        check(h.handsetGuide==null||h.handsetGuide.dispatches==0,"END precedes guide consumption");
      }
    });
    run("touch END and end-as-power bypass guest with one standby operation",()->{
      for(boolean power:new boolean[]{false,true})for(boolean chord:new boolean[]{false,true}){
        MainActivity h=new MainActivity();h.handset.endAsPower=power;String end=power?"POWER":"END";
        if(chord){h.down(1,"LEFT");h.event(5,1,new int[]{1,9},"LEFT",end);}else h.down(9,end);
        h.up(9,end);h.handler.advance(2000);check(h.standbyCommands==1,"END host operation once");
        check(h.commands.isEmpty(),"END bypasses command and guest sink");
        if(chord)mrpEvents(h,"D21","U21");else mrpEvents(h);h.cleanMrp();
      }
    });
    run("foreground physical side keys pair and suppress repeats",()->{
      int[] codes={KeyEvent.KEYCODE_VOLUME_UP,KeyEvent.KEYCODE_VOLUME_DOWN,KeyEvent.KEYCODE_CAMERA,
          KeyEvent.KEYCODE_MEDIA_PLAY,KeyEvent.KEYCODE_MEDIA_PAUSE,KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
          KeyEvent.KEYCODE_MEDIA_PREVIOUS,KeyEvent.KEYCODE_MEDIA_NEXT};
      int[] mapped={19,20,23,23,23,23,19,20};
      for(int i=0;i<codes.length;i++){
        MainActivity h=new MainActivity();int code=codes[i];
        check(h.dispatchKeyEvent(new KeyEvent(0,code,0)),"side key down consumed "+code);
        check(h.dispatchKeyEvent(new KeyEvent(0,code,1)),"side key repeat consumed "+code);
        check(h.dispatchKeyEvent(new KeyEvent(0,code,8)),"later repeat consumed "+code);
        mrpEvents(h,"D"+mapped[i]);
        check(h.handler.pending.isEmpty(),"side key remains held without tap timer");
        check(h.dispatchKeyEvent(new KeyEvent(1,code,0)),"side key up consumed "+code);
        mrpEvents(h,"D"+mapped[i],"U"+mapped[i]);h.cleanMrp();
        check(h.defaultEvents.isEmpty(),"foreground MRP owns side key "+code);
      }
    });
    run("physical side aliases retain separate owners from touch and each other",()->{
      MainActivity h=new MainActivity();h.down(1,"UP");
      h.physical(0,KeyEvent.KEYCODE_VOLUME_UP,0);h.physical(0,KeyEvent.KEYCODE_MEDIA_PREVIOUS,0);
      h.physical(0,KeyEvent.KEYCODE_VOLUME_UP,3);mrpEvents(h,"D19");
      h.up(1,"UP");h.physical(1,KeyEvent.KEYCODE_VOLUME_UP,0);mrpEvents(h,"D19");
      h.physical(1,KeyEvent.KEYCODE_MEDIA_PREVIOUS,0);mrpEvents(h,"D19","U19");h.cleanMrp();
      MainActivity c=new MainActivity();c.down(1,"OK");
      int[] confirms={KeyEvent.KEYCODE_CAMERA,KeyEvent.KEYCODE_MEDIA_PLAY,KeyEvent.KEYCODE_MEDIA_PAUSE,KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE};
      for(int code:confirms)c.physical(0,code,0);mrpEvents(c,"D23");c.up(1,"OK");
      for(int i=0;i<confirms.length-1;i++){c.physical(1,confirms[i],0);mrpEvents(c,"D23");}
      c.physical(1,confirms[confirms.length-1],0);mrpEvents(c,"D23","U23");c.cleanMrp();
    });
    run("side keys fall through unchanged outside foreground MRP",()->{
      int[] codes={KeyEvent.KEYCODE_VOLUME_UP,KeyEvent.KEYCODE_VOLUME_DOWN,KeyEvent.KEYCODE_CAMERA,
          KeyEvent.KEYCODE_MEDIA_PLAY,KeyEvent.KEYCODE_MEDIA_PAUSE,KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
          KeyEvent.KEYCODE_MEDIA_PREVIOUS,KeyEvent.KEYCODE_MEDIA_NEXT};
      for(int state=0;state<7;state++)for(int code:codes){
        MainActivity h=new MainActivity();MrpGameView old=h.mrpGame;
        switch(state){
          case 0:h.mrpGame=null;break;
          case 1:h.mrpGame=null;h.maopaoCommunity=new MaopaoCommunityView();break;
          case 2:h.powered=false;break;
          case 3:h.resumed=false;break;
          case 4:h.booting=true;break;
          case 5:h.overlay=new Object();break;
          case 6:h.taskSwitcherOpen=true;break;
        }
        check(!h.dispatchKeyEvent(new KeyEvent(0,code,0)),"side down preserves default route "+state+":"+code);
        check(!h.dispatchKeyEvent(new KeyEvent(0,code,2)),"side repeat preserves default route");
        check(!h.dispatchKeyEvent(new KeyEvent(1,code,0)),"side up preserves default route");
        check(h.defaultEvents.equals(Arrays.asList("0:"+code,"0:"+code,"1:"+code)),"unchanged events reach superclass");
        check(h.commands.isEmpty()&&h.handler.pending.isEmpty(),"no synthetic command or tap outside MRP");
        check(old.events.isEmpty()&&h.mrpPressedKeys.isEmpty(),"no MRP input ownership outside foreground");
        if(h.maopaoCommunity!=null)check(h.maopaoCommunity.events.isEmpty(),"community does not capture physical side keys");
      }
    });
    run("direction slides left right left while numeric action stays held",()->{
      MainActivity h=new MainActivity();h.down(11,"LEFT");h.event(5,1,new int[]{11,47},"LEFT","5");
      h.event(2,0,new int[]{47,11},"5","RIGHT");mrpEvents(h,"D21","D12","U21","D22");
      h.event(2,0,new int[]{11,47},"LEFT","5");mrpEvents(h,"D21","D12","U21","D22","U22","D21");
      h.event(6,0,new int[]{11,47},"LEFT","5");h.up(47,"5");mrpEvents(h,"D21","D12","U21","D22","U22","D21","U21","U12");h.cleanMrp();
    });
    run("direction neutral and OK retain qualification without pressing action",()->{
      for(String neutral:Arrays.asList("","OK","5")){MainActivity h=new MainActivity();h.down(11,"LEFT");
        h.event(2,0,new int[]{11},neutral);mrpEvents(h,"D21","U21");
        check(h.shell.mrpDirectionPointers.contains(11)&&h.shell.mrpTouchKeys.isEmpty(),"MRP neutral qualification");
        h.event(2,0,new int[]{11},neutral);h.event(2,0,new int[]{11},"RIGHT");mrpEvents(h,"D21","U21","D22");
        h.up(11,"RIGHT");mrpEvents(h,"D21","U21","D22","U22");h.cleanMrp();}
    });
    run("neutral qualification ends on cancel pointer up and missing pointer",()->{
      for(int finish:new int[]{3,6,2}){MainActivity h=new MainActivity();h.down(11,"LEFT");h.event(2,0,new int[]{11},"OK");
        h.event(finish,0,new int[]{finish==2?47:11},"OK");check(h.shell.mrpDirectionPointers.isEmpty(),"MRP neutral capture cleared");
        h.event(2,0,new int[]{11},"RIGHT");h.up(11,"RIGHT");mrpEvents(h,"D21","U21");h.cleanMrp();}
    });
    run("pointer reorder missing pointer and non-direction move off use identity",()->{
      MainActivity h=new MainActivity();h.down(11,"LEFT");h.event(5,1,new int[]{11,47},"LEFT","5");
      h.event(2,0,new int[]{47,11},"5","LEFT");mrpEvents(h,"D21","D12");
      h.event(2,0,new int[]{47},"5");mrpEvents(h,"D21","D12","U21");
      h.event(2,0,new int[]{47},"RIGHT");mrpEvents(h,"D21","D12","U21","U12");h.event(2,0,new int[]{47},"5");h.event(2,0,new int[]{47},"LEFT");mrpEvents(h,"D21","D12","U21","U12");h.up(47,"LEFT");h.cleanMrp();
    });
    run("cancel releases a chord exactly once",()->{
      MainActivity h=new MainActivity();h.down(1,"LEFT");h.event(5,1,new int[]{1,2},"LEFT","5");
      h.cancel(1,"LEFT");h.cancel(1,"LEFT");mrpEvents(h,"D21","D12","U21","U12");h.cleanMrp();
    });
    run("overlay and suspended input reject new owners and release existing owners",()->{
      MainActivity h=new MainActivity();h.down(1,"LEFT");h.physical(0,KeyEvent.KEYCODE_DPAD_RIGHT,0);
      h.overlay=new Object();h.releaseMrpInput();h.cleanMrp();
      check(!h.mrpKey("OK",true,"blocked")&&!h.shell.canBeginMrpTouch("OK"),"popup input gate");
      h.overlay=null;h.resumed=false;check(!h.mrpKey("OK",true,"suspended"),"pause gate");h.cleanMrp();
      h.resumed=true;h.taskSwitcherOpen=true;check(!h.shell.canBeginMrpTouch("OK"),"switcher gate");
      h.taskSwitcherOpen=false;h.powered=false;check(!h.shell.canBeginMrpTouch("OK"),"power gate");
      h.powered=true;h.booting=true;check(!h.shell.canBeginMrpTouch("OK"),"boot gate");
    });
    run("short menu escapes chord and opens options once",()->{
      MainActivity h=new MainActivity();h.down(1,"LEFT");h.event(5,1,new int[]{1,70},"LEFT","MENU");
      mrpEvents(h,"D21","U21");check(h.shell.mrpEscapePointer==70,"escape pointer");
      h.event(6,0,new int[]{1,70},"LEFT","MENU");check(h.options==0,"unrelated pointer must not activate");
      h.handler.advance(100);h.up(70,"MENU");check(h.options==1,"options once");h.handler.advance(1000);check(h.taskSwitches==0,"short menu timer canceled");h.cleanMrp();
    });
    run("long menu and power keep handset actions",()->{
      MainActivity h=new MainActivity();h.down(1,"LEFT");h.event(5,1,new int[]{1,70},"LEFT","MENU");
      h.handler.advance(TaskPolicy.MENU_HOLD_MILLIS);check(h.taskSwitches==1,"task switcher");h.up(70,"MENU");check(h.options==0,"no short menu after long");h.cleanMrp();
      MainActivity p=new MainActivity();p.down(1,"LEFT");p.event(5,1,new int[]{1,70},"LEFT","POWER");
      p.handler.advance(PowerButton.HOLD_MILLIS);check(p.powerMenus==1,"power menu");p.up(70,"POWER");p.cleanMrp();
    });
    run("escape move off and cancel stop delayed actions",()->{
      for(String escape:Arrays.asList("MENU","POWER")){
        MainActivity h=new MainActivity();h.down(1,"LEFT");h.event(5,1,new int[]{1,70},"LEFT",escape);
        h.event(2,0,new int[]{70},"RIGHT");h.handler.advance(2000);check(h.options==0&&h.taskSwitches==0&&h.powerMenus==0,"move cancels escape");h.cleanMrp();
        MainActivity c=new MainActivity();c.down(1,"LEFT");c.event(5,1,new int[]{1,70},"LEFT",escape);
        c.cancel(70,escape);c.handler.advance(2000);check(c.options==0&&c.taskSwitches==0&&c.powerMenus==0,"cancel escape");c.cleanMrp();
      }
    });
    run("overlapping command taps own distinct tokens",()->{
      MainActivity h=new MainActivity();h.mrpCommand("5");h.handler.advance(45);h.mrpCommand("5");
      h.handler.advance(45);mrpEvents(h,"D12");h.handler.advance(45);mrpEvents(h,"D12","U12");h.cleanMrp();
    });
    run("stale short tap cannot release replacement view",()->{
      MainActivity h=new MainActivity();h.mrpCommand("5");h.handler.advance(45);MrpGameView old=h.mrpGame;h.releaseMrpInput();
      h.mrpGame=new MrpGameView();h.mrpCommand("5");h.handler.advance(45);mrpEvents(h,"D12");
      check(old.events.equals(Arrays.asList("D12","U12")),"old view released");h.handler.advance(45);mrpEvents(h,"D12","U12");h.cleanMrp();
    });
    run("community navigation during down still balances captured target",()->{
      MainActivity h=new MainActivity();h.mrpGame=null;MaopaoCommunityView community=new MaopaoCommunityView();h.maopaoCommunity=community;
      community.navigate=()->h.maopaoCommunity=null;check(h.mrpCommand("OK"),"community command consumed");
      check(community.events.equals(Arrays.asList("D23","U23")),"captured target receives paired up after navigation");
      h.maopaoCommunity=new MaopaoCommunityView();check(h.mrpCommand("MENU")&&h.communityOptions==1&&h.help==0,"community options includes graphics settings");
      h.maopaoCommunity=null;check(!h.mrpCommand("OK"),"unrelated route untouched");
    });
    InstallerHost.runContracts();
    System.out.println("OK: "+contracts+" MRP production-method contracts; "+checks+" input assertions; "+InstallerHost.checks+" installer assertions");
  }
'''

# Reuse only the clock/event/geometry scaffolding; every requested input method
# remains an exact production source slice, including physical dispatchKeyEvent.
HOST = base.HOST_TEMPLATE
HOST = HOST.replace('import android.view.MotionEvent;', 'import android.view.MotionEvent;\nimport android.view.KeyEvent;')
HOST = HOST.replace('final class MainActivity {', 'class ActivityDouble { boolean captureDefault;final List<String> defaultEvents=new ArrayList<>(); public boolean dispatchKeyEvent(KeyEvent e){defaultEvents.add(e.getAction()+\":\"+e.getKeyCode());return captureDefault;} }\nfinal class MainActivity extends ActivityDouble {')
HOST = HOST.replace(block(HOST, 'static final class KeyEvent'), '')
old_keys = re.search(r'static final String\[\] KEYS=\{[^;]+;', HOST)[0]
HOST = HOST.replace(old_keys, 'static final String[] KEYS={"LEFT","5","4","UP","2","RIGHT","6","MENU","POWER","1","3","9","SOFT_RIGHT","DOWN","8","SOFT_LEFT","0","CALL","OK","*","","CAMERA","7","#","END","CLEAR"};')
HOST = HOST.replace('brickGame=new BrickGameView();shell=new Shell();', 'brickGame=null;mrpGame=new MrpGameView();shell=new Shell();')
HOST = HOST.replace('taskSwitcherOpen=true;releaseBrickInput();', 'taskSwitcherOpen=true;releaseMrpInput();')
HOST = HOST.replace('overlay=new Object();releaseBrickInput();', 'overlay=new Object();releaseMrpInput();')
HOST = HOST.replace(block(HOST, 'void key(String key)'), '''void key(String key){
    /*KEY_PREAMBLE*/
    if(overlay!=null||taskSwitcherOpen)return;
    commands.add(key);mrpCommand(key);
  }''')
HOST = HOST.replace(block(HOST, 'void endToStandby()'),
                    'void endToStandby(){standbyCommands++;shell.cancelHold();releaseMrpInput();releaseBrickInput();}')
# MRP shell methods replace the four explicit non-participant MRP stubs.
for signature in ['void releaseMrpTouches()', 'boolean canBeginMrpTouch(String key)',
                  'void beginMrpTouch(MotionEvent e,int index)', 'boolean handleMrpTouch(MotionEvent e)',
                  'boolean mrpKey(String key,boolean down,String owner)']:
    HOST = HOST.replace(block(HOST, signature), '')
HOST = HOST.replace(block(HOST, 'public static void main(String[] args)'), TESTS)
root_fields = base.root_fields + '\n' + '\n'.join(re.search(pattern, SOURCE)[0] for pattern in [
    r'private MaopaoCommunityView maopaoCommunity;', r'private MrpGameView mrpGame;',
    r'private final Map<String, Integer> mrpPressedKeys = new LinkedHashMap<>\(\);',
])
for marker, value in {
    'KEY_PREAMBLE': base.key_preamble,
    'ROOT_FIELDS': root_fields + EXTRA_HOST,
    'ROOT_METHODS': base.root_methods + '\n' + '\n'.join(block(SOURCE, s) for s in MRP_ROOT),
    'SHELL_FIELDS': base.shell_fields,
    'CALLBACKS': base.callbacks,
    'SHELL_METHODS': base.shell_methods + '\n' + '\n'.join(block(SOURCE, s) for s in MRP_SHELL),
}.items():
    HOST = HOST.replace('/*' + marker + '*/', value)
from frameless_host_test_support import support as frameless_support
HOST = frameless_support(HOST)

INSTALLER_TEMPLATE = r'''
package com.nokia.ultra;
import java.io.File;
import java.util.*;
import java.util.function.*;
final class InstallerHost {
  static final class DeviceServices {
    static final class Row {final String title,detail,key;Row(String t,String d,String k){title=t;detail=d;key=k;}}
  }
  // Storage authorization is exercised by test-storage-qd-ui.py; this boundary records routing.
  static final class PhoneStorage {static boolean isGranted(InstallerHost host){return host.storageGranted;}}
  static final class EkaRuntime {
    static final class Profile {final String title="N-Gage QD";}
    Profile getProfile(){return new Profile();}
    static final class Drive {final String letter,label;final File root;Drive(String l){letter=l;label="drive";root=new File("/emulated/"+l);}}
    List<Drive> driveRoots(){return Arrays.asList(new Drive("C"),new Drive("D"),new Drive("E"),new Drive("Z"));}
  }
  static final class Device {
    List<DeviceServices.Row> source=new ArrayList<>();String lastPath;
    File defaultFilesDirectory(){return new File("/phone");}
    List<DeviceServices.Row> documentRoots(){return Arrays.asList(new DeviceServices.Row("Documents","granted","content://tree/root"));}
    void chooseDirectory(){throw new AssertionError("unexpected external picker");}
    List<DeviceServices.Row> documents(String k){lastPath=k;return source;}
    List<DeviceServices.Row> files(File f){lastPath=f.getAbsolutePath();return source;}
    String mime(String key){return "application/octet-stream";}
    boolean createFolder(String k,String v){return true;}boolean rename(String k,String v){return true;}boolean delete(String k){return true;}
  }
  final Device device=new Device();final EkaRuntime eka=new EkaRuntime();
  String filter,lastTitle,opened,phoneStorageType;boolean allowed=true,storageGranted;int index,phoneStorageCalls;
  Runnable[] sheetActions;
  void openPhoneStorage(String type){phoneStorageCalls++;phoneStorageType=type;}
  Runnable optionAction;List<DeviceServices.Row> rows;Consumer<DeviceServices.Row> select;
  void push(Runnable action){action.run();}
  boolean canModifyGamePackages(String action){return allowed;}
  void list(String n,List<DeviceServices.Row> r,Consumer<DeviceServices.Row> c,Runnable refresh,Object icons){lastTitle=n;rows=r;select=c;}
  Object fileRowIcons(List<DeviceServices.Row> r,boolean roots){return null;}
  void foot(String l,Runnable a,String r,Runnable b){}void accept(){}void back(){}void storageGrants(){}
  void prepareDrives(String type){throw new AssertionError("unexpected unprepared drive");}
  void sheet(String n,String[] labels,Runnable[] actions){sheetActions=actions;}
  void sheetContent(String n,String t,String[] labels,Runnable[] actions){}
  void textEntry(String n,String initial,Function<String,Boolean> save){}
  void viewFile(DeviceServices.Row row){opened=row.key;}
  void confirmMrpImport(DeviceServices.Row row){opened="mrp:"+row.key;}
  /*INSTALLER_METHODS*/
  static int checks;
  static void check(boolean good,String why){checks++;if(!good)throw new AssertionError(why);}
  static void runContracts(){
    InstallerHost h=new InstallerHost();h.chooseInstallPackage();
    check("packages".equals(h.filter)&&"选择安装包".equals(h.lastTitle),"in-screen chooser");
    for(String root:Arrays.asList("C","D","E","Z"))check(h.rows.stream().anyMatch(r->r.key.equals("/emulated/"+root)),"emulated drive "+root);
    check(h.rows.stream().anyMatch(r->r.key.equals("content://tree/root")),"granted document root retained");
    for(boolean granted:new boolean[]{false,true}){
      InstallerHost phone=new InstallerHost();phone.storageGranted=granted;phone.chooseInstallPackage();
      DeviceServices.Row storage=phone.rows.stream().filter(r->r.key.equals("phone-storage")).findFirst().get();
      check(storage.title.equals("F: 手机存储")&&storage.detail.equals(granted?"手机共享存储":"点击授予手机存储访问权限"),"F root advertises actual access state");
      phone.select.accept(storage);check(phone.phoneStorageCalls==1&&"packages".equals(phone.phoneStorageType)&&phone.device.lastPath==null,"F selection routes through authorization preserving filter");
      phone.optionAction.run();check(phone.sheetActions.length==5,"storage options retained");phone.sheetActions[1].run();
      check(phone.phoneStorageCalls==2&&"packages".equals(phone.phoneStorageType)&&phone.device.lastPath==null,"F option uses same authorization route");
      check(phone.rows.stream().filter(r->r.key.startsWith("/emulated/")).allMatch(r->r.detail.equals("N-Gage QD 模拟盘")),"drive rows identify current profile");
    }
    for(String name:Arrays.asList("A.SIS","a.sisx","a.JAR","a.jad","a.n-gage","a.ZIP"))check(isInstallPackageName(name),"package suffix "+name);
    for(String name:Arrays.asList("readme.txt","image.png","fake.jar.txt"))check(!isInstallPackageName(name),"non-package suffix");
    check(!isInstallPackageName(null),"null filename");
    h.device.source=Arrays.asList(new DeviceServices.Row("folder","文件夹","/emulated/C/folder"),new DeviceServices.Row("APP.JAR","file","/emulated/C/APP.JAR"),new DeviceServices.Row("app.jad","file","/emulated/C/app.jad"),new DeviceServices.Row("app.sis","file","/emulated/C/app.sis"),new DeviceServices.Row("notes.txt","file","/emulated/C/notes.txt"));
    DeviceServices.Row drive=h.rows.stream().filter(r->r.key.equals("/emulated/C")).findFirst().get();
    h.select.accept(drive);check("/emulated/C".equals(h.device.lastPath),"C drive uses internal filesystem");
    check(h.rows.size()==4&&h.rows.get(0).detail.equals("文件夹"),"folders/JAR/JAD/SIS retained, text filtered");
    DeviceServices.Row jar=h.rows.stream().filter(r->r.title.equals("APP.JAR")).findFirst().get();h.select.accept(jar);
    check("/emulated/C/APP.JAR".equals(h.opened),"selected JAR reaches internal activation");
    DeviceServices.Row folder=h.rows.get(0);h.select.accept(folder);check("/emulated/C/folder".equals(h.device.lastPath),"folder navigation retained");
    h.files("Documents","content://tree/root","packages");check("content://tree/root".equals(h.device.lastPath)&&h.rows.size()==4,"document-tree filtering");
    h.files("MRP","/phone","mrp");check(h.rows.size()==1&&h.rows.get(0).detail.equals("文件夹"),"MRP filter excludes other packages but retains folders");
    InstallerHost blocked=new InstallerHost();blocked.allowed=false;blocked.chooseInstallPackage();check(blocked.rows==null,"package modification gate retained");
    System.out.println("PASS internal installer roots, filters, folder and C-drive routes");
  }
}
'''
INSTALLER = INSTALLER_TEMPLATE.replace('/*INSTALLER_METHODS*/', '\n'.join(block(SOURCE, s) for s in [
    'private static boolean isInstallPackageName(String name)',
    'private void chooseInstallPackage()',
    'private void fileRoots(String type)',
    'private void files(String name, String key, String type)',
]))


def main():
    print('Production input source SHA256:', hashlib.sha256(SOURCE.encode()).hexdigest(), flush=True)
    print(f'Extract {len(MRP_ROOT)+len(MRP_SHELL)} MRP/physical methods plus shared production touch/hold methods; {structural_checks} source structure checks', flush=True)
    with tempfile.TemporaryDirectory(prefix='nokia-mrp-input-') as temp:
        folder = Path(temp)
        sources = {
            'android/view/MotionEvent.java': base.MOTION,
            'android/view/KeyEvent.java': KEY_EVENT,
            'android/view/InputDevice.java': 'package android.view;public final class InputDevice {public static final int SOURCE_JOYSTICK=0x01000010;}',
            'com/nokia/ultra/MainActivity.java': HOST,
            'com/nokia/ultra/InstallerHost.java': INSTALLER,
            'com/nokia/ultra/TaskPolicy.java': 'package com.nokia.ultra; final class TaskPolicy {\n' + base.menu_constant[0] + '\n' + base.policy_methods + '\n}\n',
        }
        paths = []
        for name, text in sources.items():
            path = folder / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text)
            paths.append(str(path))
        paths += [str(JAVA / name) for name in ['PowerButton.java', 'HandsetPressMotion.java', 'MrpRuntimeKeys.java', 'InstallPackagePolicy.java', 'NgageCardInstaller.java', 'SafeStoragePaths.java']]
        subprocess.run([base.executable('javac'), '-encoding', 'UTF-8', '-d', str(folder / 'classes'), *paths], check=True)
        subprocess.run([base.executable('java'), '-ea', '-cp', str(folder / 'classes'), 'com.nokia.ultra.MainActivity'], check=True)


if __name__ == '__main__':
    main()
