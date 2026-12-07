"""Boundary doubles and scenarios for production MainActivity native-editor key ownership."""
from host_input_test_support import production


def key_methods():
    methods = '\n'.join(production(signature) for signature in (
        'private boolean runtimeKey(String key, boolean down)',
        'private int nativeKey(String key)',
        'private int androidRuntimeKey(String key)',
        'private boolean isNativeEditorHardwareKey(KeyEvent event)',
        'public boolean dispatchKeyEvent(KeyEvent event)',
    )).replace('private boolean runtimeKey(', 'boolean runtimeKey(')
    return methods + r'''
 final Map<Integer,EditText> javaEditorHandsetKeys=new HashMap<>(),javaEditorHardwareKeys=new HashMap<>();
 final Set<String> runtimePressedKeys=new HashSet<>();final Map<String,TaskSession> taskSessions=new HashMap<>();
 final List<String> nativeEditorEvents=new ArrayList<>(),gameEvents=new ArrayList<>(),hostKeys=new ArrayList<>();
 boolean nativeLaunchReady=true,booting,nativeEditorConsumed=true;int runtimeMenus,sounds,haptics;
 final Shell shell=new Shell();Guide handsetGuide;Object browser;MediaPanel mediaPanel;
 boolean dispatchInlineTextInputKey(int code,boolean down){nativeEditorEvents.add(code+":"+down+":"+System.identityHashCode(inlineEditor));return nativeEditorConsumed;}
 void inlineKeyDown(int code){gameEvents.add(code+":down");}void inlineKeyUp(int code){gameEvents.add(code+":up");}
 void runtimeExitMenu(){runtimeMenus++;}boolean isBrowserInput(KeyEvent e){return false;}boolean dispatchBrowserInput(KeyEvent e){return false;}
 void playKeySound(){sounds++;}void keyHaptic(boolean v){haptics++;}void key(String value){hostKeys.add(value);}
 int mrpKeyCode(String value){return KeyEvent.KEYCODE_UNKNOWN;}int brickKeyCode(String value){return KeyEvent.KEYCODE_UNKNOWN;}
 void mrpKey(String value,boolean down,String source){}void brickKey(String value,boolean down){}
'''


KEY_BOUNDARIES = r'''
class KeyEvent {
 static final int ACTION_DOWN=0,ACTION_UP=1,FLAG_SOFT_KEYBOARD=2;
 static final int KEYCODE_UNKNOWN=0,KEYCODE_SOFT_LEFT=1,KEYCODE_SOFT_RIGHT=2,KEYCODE_CALL=5,KEYCODE_ENDCALL=6,
 KEYCODE_0=7,KEYCODE_9=16,KEYCODE_STAR=17,KEYCODE_POUND=18,KEYCODE_DPAD_UP=19,KEYCODE_DPAD_DOWN=20,
 KEYCODE_DPAD_LEFT=21,KEYCODE_DPAD_RIGHT=22,KEYCODE_DPAD_CENTER=23,KEYCODE_VOLUME_UP=24,KEYCODE_VOLUME_DOWN=25,
 KEYCODE_CAMERA=27,KEYCODE_CLEAR=28,KEYCODE_SHIFT_LEFT=59,KEYCODE_SHIFT_RIGHT=60,KEYCODE_TAB=61,KEYCODE_SPACE=62,
 KEYCODE_ENTER=66,KEYCODE_DEL=67,KEYCODE_MENU=82,KEYCODE_MEDIA_PLAY_PAUSE=85,KEYCODE_MEDIA_NEXT=87,
 KEYCODE_MEDIA_PREVIOUS=88,KEYCODE_FORWARD_DEL=112,KEYCODE_MEDIA_PLAY=126,KEYCODE_MEDIA_PAUSE=127,KEYCODE_NUMPAD_ENTER=160;
 final int action,code,unicode;KeyEvent(int action,int code){this(action,code,0);}KeyEvent(int action,int code,int unicode){this.action=action;this.code=code;this.unicode=unicode;}
 int getAction(){return action;}int getKeyCode(){return code;}int getUnicodeChar(){return unicode;}int getRepeatCount(){return 0;}int getFlags(){return 0;}
}
class PlatformActivity {
 boolean platformConsumed=true;final List<String> platformEvents=new ArrayList<>();
 public boolean dispatchKeyEvent(KeyEvent event){MainActivity h=(MainActivity)this;platformEvents.add(event.code+":"+event.action+":"+System.identityHashCode(h.inlineEditor));return platformConsumed;}
}
class TaskSession {boolean isRuntime(){return true;}}
class Guide {boolean handleKey(KeyEvent event){return false;}}
class MediaPanel {boolean handleKey(String value,boolean down){return false;}}
class Shell {String pressed="";int holds,pulses;void beginHold(String value,int x,int y){holds++;pressed=value;}void endHold(boolean menu){pressed="";}void pulse(String value){pulses++;}}
'''

KEY_TESTS = r'''
 static MainActivity keyHost(){MainActivity h=new MainActivity();h.javaRunning=true;h.activeTaskId="java";h.taskSessions.put("java",new TaskSession());h.inlineEditor=new EditText(h);return h;}
 static void keyOwnershipTests(){
  MainActivity h=keyHost();EditText editor=h.inlineEditor;
  check(h.runtimeKey("1",true)&&h.javaEditorHandsetKeys.get(8)==editor&&h.runtimePressedKeys.contains("1"),"consumed handset DOWN records native editor owner and held key");
  check(h.runtimeKey("1",false)&&h.javaEditorHandsetKeys.isEmpty()&&h.runtimePressedKeys.isEmpty()&&h.nativeEditorEvents.size()==2&&h.gameEvents.isEmpty(),"paired handset UP returns to same editor without game key spill");
  h.runtimeKey("LEFT",true);int nativeEvents=h.nativeEditorEvents.size();h.inlineEditor=new EditText(h);check(h.runtimeKey("LEFT",false)&&h.nativeEditorEvents.size()==nativeEvents&&h.gameEvents.isEmpty()&&h.runtimePressedKeys.isEmpty(),"handset UP cannot target new focused field after editor switch");
  h.runtimeKey("CLEAR",true);nativeEvents=h.nativeEditorEvents.size();h.inlineEditor=null;h.javaRunning=false;h.activeTaskId="";check(h.runtimeKey("CLEAR",false)&&h.nativeEditorEvents.size()==nativeEvents&&h.gameEvents.isEmpty()&&h.javaEditorHandsetKeys.isEmpty(),"consumed handset UP stays consumed after screen/runtime closes");
  h=keyHost();h.inlineEditor=null;check(h.runtimeKey("2",true)&&h.runtimeKey("2",false)&&h.gameEvents.equals(Arrays.asList("9:down","9:up")),"Canvas/game handset key dispatch is preserved");
  h=keyHost();h.overlay=new FrameLayout(h);check(!h.runtimeKey("1",true)&&h.nativeEditorEvents.isEmpty()&&h.gameEvents.isEmpty(),"overlay blocks new guest handset key DOWN");
  h=keyHost();check(h.runtimeKey("MENU",true)&&h.runtimeKey("MENU",false)&&h.runtimeMenus==1&&h.nativeEditorEvents.isEmpty(),"handset MENU remains host runtime menu");check(!h.runtimeKey("POWER",true),"handset power remains host control");
  h=keyHost();h.nativeEditorConsumed=false;check(h.runtimeKey("SOFT_LEFT",true)&&h.gameEvents.equals(Arrays.asList("1:down")),"unconsumed guest softkey still reaches game command handling");

  h=keyHost();editor=h.inlineEditor;check(h.dispatchKeyEvent(new KeyEvent(0,KeyEvent.KEYCODE_ENTER))&&h.javaEditorHardwareKeys.get(KeyEvent.KEYCODE_ENTER)==editor&&h.platformEvents.size()==1&&h.hostKeys.isEmpty(),"hardware native DOWN targets platform editor and records its owner");
  check(h.dispatchKeyEvent(new KeyEvent(1,KeyEvent.KEYCODE_ENTER))&&h.javaEditorHardwareKeys.isEmpty()&&h.platformEvents.size()==2&&h.hostKeys.isEmpty(),"paired hardware UP returns to same platform editor");
  h.dispatchKeyEvent(new KeyEvent(0,KeyEvent.KEYCODE_DPAD_CENTER));int platformEvents=h.platformEvents.size();h.inlineEditor=new EditText(h);check(h.dispatchKeyEvent(new KeyEvent(1,KeyEvent.KEYCODE_DPAD_CENTER))&&h.platformEvents.size()==platformEvents&&h.hostKeys.isEmpty(),"hardware UP cannot retarget another native editor or trigger host OK");
  h.dispatchKeyEvent(new KeyEvent(0,KeyEvent.KEYCODE_DEL));platformEvents=h.platformEvents.size();h.inlineEditor=null;h.javaRunning=false;h.activeTaskId="";check(h.dispatchKeyEvent(new KeyEvent(1,KeyEvent.KEYCODE_DEL))&&h.platformEvents.size()==platformEvents&&h.hostKeys.isEmpty(),"hardware UP is swallowed after its native screen exits");
  h=keyHost();h.dispatchKeyEvent(new KeyEvent(0,KeyEvent.KEYCODE_ENTER));h.overlay=new FrameLayout(h);platformEvents=h.platformEvents.size();check(h.dispatchKeyEvent(new KeyEvent(1,KeyEvent.KEYCODE_ENTER))&&h.platformEvents.size()==platformEvents&&h.hostKeys.isEmpty(),"overlay consumes old hardware UP without guest or host action");
  h=keyHost();h.dispatchKeyEvent(new KeyEvent(0,KeyEvent.KEYCODE_DPAD_LEFT));h.taskSwitcherOpen=true;platformEvents=h.platformEvents.size();check(h.dispatchKeyEvent(new KeyEvent(1,KeyEvent.KEYCODE_DPAD_LEFT))&&h.platformEvents.size()==platformEvents&&h.javaEditorHardwareKeys.isEmpty(),"task switcher consumes pending editor hardware UP");
  h=keyHost();h.platformConsumed=false;check(!h.dispatchKeyEvent(new KeyEvent(0,KeyEvent.KEYCODE_ENTER))&&h.javaEditorHardwareKeys.isEmpty()&&h.hostKeys.isEmpty(),"unhandled native hardware key cannot become host OK");
  h=keyHost();check(h.dispatchKeyEvent(new KeyEvent(0,KeyEvent.KEYCODE_SOFT_LEFT))&&h.hostKeys.equals(Arrays.asList("SOFT_LEFT"))&&h.platformEvents.isEmpty(),"physical left softkey retains guest/host command route instead of native editor");
  check(h.dispatchKeyEvent(new KeyEvent(0,KeyEvent.KEYCODE_SOFT_RIGHT))&&h.hostKeys.equals(Arrays.asList("SOFT_LEFT","SOFT_RIGHT"))&&h.platformEvents.isEmpty(),"physical right softkey retains command route");
  h=keyHost();check(h.dispatchKeyEvent(new KeyEvent(0,KeyEvent.KEYCODE_MENU))&&h.shell.holds==1&&h.platformEvents.isEmpty(),"physical MENU still starts handset hold handling");
  h=keyHost();for(int code:new int[]{KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_NUMPAD_ENTER,KeyEvent.KEYCODE_DEL,KeyEvent.KEYCODE_FORWARD_DEL,KeyEvent.KEYCODE_TAB,KeyEvent.KEYCODE_SPACE,KeyEvent.KEYCODE_SHIFT_LEFT,KeyEvent.KEYCODE_SHIFT_RIGHT}){
   int before=h.platformEvents.size();check(h.dispatchKeyEvent(new KeyEvent(0,code))&&h.platformEvents.size()==before+1&&h.hostKeys.isEmpty(),"native edit/navigation hardware code "+code+" uses Android editor");h.dispatchKeyEvent(new KeyEvent(1,code));
  }
  int before=h.platformEvents.size();check(h.dispatchKeyEvent(new KeyEvent(0,29,'a'))&&h.platformEvents.size()==before+1,"Unicode letter hardware input reaches native editor");
 }
'''
