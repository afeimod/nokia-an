#!/usr/bin/env python3
"""Run extracted browser/Flash MainActivity wiring against observable host boundaries."""
from pathlib import Path
import hashlib
from host_input_test_support import block, run_java

ROOT = Path(__file__).resolve().parents[1]
source = (ROOT / 'app/src/main/java/com/nokia/ultra/MainActivity.java').read_text()
methods = '\n'.join(block(source, signature) for signature in (
    'private void webPage(String url)',
    'private void webPage(String url, boolean flashHome)',
    'private void flashPage()',
    'private void openFlashFile(String name, String key)',
    'private void chooseLcdFile(String extension, LcdFilePicker.Selection selection)',
    'private boolean isBrowserInput(KeyEvent event)',
    'private boolean dispatchBrowserInput(KeyEvent event)',
    'private boolean browserKey(String key, boolean down)',
    'private void rememberMediaDisplay()',
    'private void setMediaFullscreen(boolean fullscreen)',
    'private void setBrowserLcdFullscreen(boolean fullscreen)',
    'private void setBrowserLcdOrientation(boolean landscape)',
    'private void setMediaOrientation(boolean landscape)',
    'private void resetMediaDisplay()',
    'private void back()',
    'private boolean canBeginBrowserTouch(String key)',
    'private boolean browserComponentHeld(String component, int exceptPointer)',
    'private boolean dispatchBrowserContact(String key, boolean down, int pointer)',
    'private void beginBrowserTouch(MotionEvent event, int index)',
    'private void releaseBrowserTouch(int pointerId)',
    'private void releaseBrowserTouches()',
))
methods = methods.replace('private ', '')
browser_source = (ROOT / 'app/src/main/java/com/nokia/ultra/BrowserPanel.java').read_text()
browser_methods = '\n'.join(block(browser_source, signature) for signature in (
    'public boolean exitFullscreenForBack()',
    'public void setFullscreenMode(boolean fullscreen)',
    'public boolean isFullscreenMode()',
    'private void notifyFullscreenChanged()',
    'private void hideCustomView()',
)).replace('private ', '')
tap = block(source, 'if (browserKey(key, true))')
java = r'''
import java.util.*;
import java.io.*;
class View {
 static final int VISIBLE=0,GONE=8,FOCUS_FORWARD=2,FOCUS_UP=33,FOCUS_DOWN=130,FOCUS_LEFT=17,FOCUS_RIGHT=66;
 View focused,next;ViewGroup parent;Object tag;boolean clickable;int clicks,focuses,visibility=VISIBLE;
 Object getParent(){return parent;}void setVisibility(int value){visibility=value;}
 View findFocus(){return focused;}View findViewWithTag(String value){return value.equals(tag)?this:null;}
 ArrayList<View> getFocusables(int direction){return new ArrayList<>();}
 boolean dispatchKeyEvent(KeyEvent e){return false;}boolean isClickable(){return clickable;}
 void performClick(){clicks++;}void requestFocus(){focuses++;}void requestFocusFromTouch(){focuses++;}View focusSearch(int d){return next;}
}
class ViewGroup extends View {
 final ArrayList<View> children=new ArrayList<>();
 void addView(View v,Object p){children.add(v);v.parent=this;}
 void removeView(View v){children.remove(v);v.parent=null;}
 @Override ArrayList<View> getFocusables(int d){return new ArrayList<>(children);}
 @Override View findViewWithTag(String value){if(value.equals(tag))return this;for(View child:children){View found=child.findViewWithTag(value);if(found!=null)return found;}return null;}
}
class FrameLayout extends ViewGroup {static class LayoutParams{LayoutParams(int a,int b){}}}
class TextView extends View {String text;void setText(String v){text=v;}}
class KeyEvent {
 static final int ACTION_DOWN=0,ACTION_UP=1,KEYCODE_0=7,KEYCODE_STAR=17,KEYCODE_POUND=18,
 KEYCODE_DPAD_UP=19,KEYCODE_DPAD_DOWN=20,KEYCODE_DPAD_LEFT=21,KEYCODE_DPAD_RIGHT=22,
 KEYCODE_DPAD_CENTER=23,KEYCODE_SPACE=62,KEYCODE_ENTER=66,KEYCODE_DEL=67,KEYCODE_ESCAPE=111;
 final int action,code;int unicode;KeyEvent(int a,int c){action=a;code=c;}
 int getKeyCode(){return code;}int getAction(){return action;}int getUnicodeChar(){return unicode;}
}
class Uri {
 final String value;Uri(String value){this.value=value;}static Uri parse(String s){return new Uri(s);}
 String getScheme(){int colon=value.indexOf(':');return colon<0?null:value.substring(0,colon);}
 String getPath(){return java.net.URI.create(value).getPath();}
}
class NokiaSoundEffects {enum Effect {CONFIRM,BACK}}
class ActivityInfo {static final int SCREEN_ORIENTATION_SENSOR_LANDSCAPE=6,SCREEN_ORIENTATION_SENSOR_PORTRAIT=7;}
class MediaPlayerPanel {boolean video,fullscreen;int fullscreenChanges;boolean isVideoMode(){return video;}boolean isFullscreen(){return fullscreen;}void setVideoLandscape(boolean b){}void setFullscreen(boolean value){fullscreen=value;fullscreenChanges++;}boolean dismissSettings(){return false;}}
class TtpodOnlinePage {boolean dismissSettings(){return false;}}
class MrpGameView {}
class MaopaoCommunityView {boolean back(){return false;}}
class CameraPanel {boolean handleKey(String value){return false;}}
class Shell {void requestLayout(){}void invalidate(){}int cancels;void cancelHold(){cancels++;}}
class BrowserPanel extends ViewGroup {
 interface Host {
  default void onUserOperation(){} default void showMessage(String h,String m){} default void onTitleChanged(String value){}
  default void onManualImeChanged(boolean value){} default void onFullscreenChanged(boolean value){}
  default void onOrientationRequested(boolean value){} default void onExitRequested(){}
 }
 static int created;final Host host;int opens,menus,keys;String url;boolean mapped,handled,handset;
 BrowserPanel(Object a,Host h){created++;host=h;}
 void open(String value){opens++;url=value;}void showMenu(){menus++;}
 boolean hasHandsetMapping(String key){return handset;}View getInputFocus(){return focused;}boolean isMappedHardwareKey(KeyEvent e){return mapped;}
 boolean dispatchGameKey(KeyEvent e){return handled;}
 boolean dispatchHandsetKey(String s,boolean down){if(handset)keys++;return handset;}
 boolean destroyed,fullscreenMode,fullscreenNotified;View customVideoView;ViewGroup fullScreenLayer;
 ViewGroup toolbar=new ViewGroup(),content=new ViewGroup();View webView=new View();
 interface VideoCallback {void onCustomViewHidden();}VideoCallback customVideoCallback;
 int imeCloses,keyReleases,keyboardHides,backCalls;
 void closeManualIme(){imeCloses++;}void releaseHeldBrowserKeys(){keyReleases++;}void hideSystemKeyboard(){keyboardHides++;}
  boolean onBackPressed(){backCalls++;return exitFullscreenForBack();}
 %BROWSER_METHODS%
}
class FlashPanel extends ViewGroup {
 interface Host {
  default void onOpenLocalRequested(){} default void onExitRequested(){} default void onOrientationRequested(boolean value){}
  default void onTitleChanged(String value){} default void onUserOperation(){} default void showMessage(String h,String m){}
 }
 final Host host;static int created;boolean running=true,mapped,handled,handset;int pauses,resumes,menus,downs,ups;String opened,kind;
 FlashPanel(Object a,Host h){created++;host=h;}
 boolean isRunning(){return running;}boolean onBackPressed(){return false;}boolean hasHandsetMapping(String key){return handset;}void onResume(){resumes++;}void onPause(){pauses++;}void showMenu(){menus++;}
 void openLocalDocument(Uri value){opened=value.value;kind="content";}
 void openLocal(File value){opened=value.getPath();kind="file";}void open(String value){opened=value;kind="remote";}
 boolean isMappedHardwareKey(KeyEvent e){return mapped;}boolean dispatchGameKey(KeyEvent e){return handled;}
 boolean dispatchHandsetKey(String s,boolean down){if(handset){if(down)downs++;else ups++;}return handset;}
}
class DeviceServices {
 static class Row {String title="已授权",key="content://documents/tree/root";}
 File defaultFilesDirectory(){return new File("/app/files");}List<Row> documentRoots(){return Arrays.asList(new Row());}
}
class PhoneStorage {static File primaryRoot()throws IOException{return new File("/shared");}}
class EkaRuntime {
 static class Drive {String letter="C",label="模拟器";File root=new File("/eka/C");}
 List<Drive> driveRoots(){return Arrays.asList(new Drive());}
}
class MediaImportPicker {
 static class Root {final String title,key;final boolean shared;Root(String t,String k,boolean s){title=t;key=k;shared=s;}}
 interface Host {boolean isCurrent();void show(String h,String p,String[] labels,Runnable[] actions,Runnable back,Runnable dismissed);void close();}
}
class LcdFilePicker {
 interface Selection {void onSelected(String name,String key);}
 static LcdFilePicker last;final MediaImportPicker.Host host;final List<MediaImportPicker.Root> roots;final String ext;final Selection selection;int opens;
 LcdFilePicker(Object a,Object d,Object w,Object h,MediaImportPicker.Host host,List<MediaImportPicker.Root> roots,String ext,Selection s){last=this;this.host=host;this.roots=roots;this.ext=ext;selection=s;}
 void open(){opens++;}
}
class SystemClock {static long uptimeMillis(){return 1000;}}
class MotionEvent {final int[] ids;final float[] xs;MotionEvent(int[] ids,float[] xs){this.ids=ids;this.xs=xs;}int getPointerId(int index){return ids[index];}float getX(int index){return xs[index];}float getY(int index){return 0;}}
class Queue {ArrayDeque<Runnable> items=new ArrayDeque<>();void postDelayed(Runnable r,long delay){items.add(r);}void drain(){while(!items.isEmpty())items.remove().run();}}
class MainActivity {
 static class PortableGames {void back(){}} PortableGames portableGames;
 BrowserPanel browser;FlashPanel flashPlayer;View browserLastFocus;String browserHeld="",activeTaskId="",pageName="";
 FrameLayout body=new FrameLayout();TextView title=new TextView(),left=new TextView();ViewGroup footer=new ViewGroup();Runnable optionAction,overlayCancel,overlayMenuBack;
 boolean resumed=true,powered=true,ime,retained,booting,taskSwitcherOpen,mediaWindowFullscreen;int pageEpoch,bases,backs,effects,notices,dismisses,sheets;
 int browserPreviousLcdRotation=-1,lcdRotation=90,mediaPreviousLcdRotation=-1,mediaPreviousOrientation=-1,requestedOrientation=1,geometryRestores;
 Object overlay;MediaPlayerPanel mediaPanel;TtpodOnlinePage onlineMusicPage;MrpGameView mrpGame;MaopaoCommunityView maopaoCommunity;CameraPanel camera;
 ArrayDeque<Runnable> history=new ArrayDeque<>();Shell shell=new Shell();
 final Map<Integer,String> browserTouchKeys=new LinkedHashMap<>();final Set<Integer> browserDirectionPointers=new HashSet<>();
 final Map<Integer,float[]> browserTouchPositions=new HashMap<>();final Map<Integer,Long> browserTouchPressTimes=new HashMap<>();
 boolean browserTouchGesture;int browserEscapePointer=-1,pulses;float ox,oy,scale=1;
 MainActivity(){footer.addView(left,null);}
 int getRequestedOrientation(){return requestedOrientation;}void setRequestedOrientation(int value){requestedOrientation=value;}
 void restoreLcdGeometry(){geometryRestores++;}boolean isRuntimeForeground(){return false;}void tapRuntime(String key){}void mrpCommand(String key){}
 String touchKeyAt(float x,float y){return x==1?"LEFT":x==2?"5":x==3?"END":x==4?"UP+LEFT":"UNKNOWN";}
 boolean isDirectionKey(String key){return key.equals("LEFT")||key.equals("UP+LEFT")||key.equals("UP")||key.equals("RIGHT");}void playKeySound(){}void keyHaptic(boolean value){}void invalidate(){}
 void pulseAt(String key,float[] point,Long started){pulses++;}
 Map<String,TaskSession> taskSessions=new HashMap<>();Map<String,Boolean> retainedBrowserFullscreen=new HashMap<>();
 Queue handler=new Queue(),worker=new Queue();DeviceServices device=new DeviceServices();EkaRuntime eka=new EkaRuntime();
 void base(String name,Runnable redraw){bases++;pageEpoch++;pageName=name;browser=null;flashPlayer=null;activeTaskId="";body=new FrameLayout();}
 boolean resumeRetainedShellResource(String type){return retained;}
 void switchToTask(String id){activeTaskId=id;taskSessions.get(id).foreground();}
 void setBrowserImeEnabled(boolean value){ime=value;}void playEffect(NokiaSoundEffects.Effect e){effects++;}
 void notice(String h,String m){notices++;}
 void finishTask(String id){TaskSession s=taskSessions.remove(id);if(s!=null)s.finish();if(id.equals(activeTaskId))activeTaskId="";}
 void home(){backs++;}Object iconBitmap(String name){return null;}void updateBackdropPlayback(){}
 void registerTask(String id,TaskSession.Kind kind,String name,Object icon){taskSessions.put(id,new TaskSession(id,kind,name));activeTaskId=id;}
 void foot(String a,Runnable b,String c,Runnable d){}void dismissOverlay(){dismisses++;if(overlayCancel!=null){Runnable old=overlayCancel;overlayCancel=null;old.run();}}
 void sheetContent(String h,String p,String[] labels,Runnable[] actions){sheets++;dismissOverlay();}
 %METHODS%
 void tapBrowser(String key){%TAP%}
}
class Test {
 static int checks;static void ok(boolean v,String why){checks++;if(!v)throw new AssertionError(why);}
 public static void main(String[] args){
  MainActivity h=new MainActivity();int browsers=BrowserPanel.created;h.webPage(null,true);
  FlashPanel f=h.flashPlayer;ok(f!=null&&h.browser==null&&BrowserPanel.created==browsers,"Flash entry never constructs a browser");
  ok(h.taskSessions.get("flash").kind==TaskSession.Kind.SHELL,"Flash owns a shell task");
  ok(f.resumes==1&&h.activeTaskId.equals("flash"),"new Flash foreground ownership");
  h.flashPage();ok(h.flashPlayer==f&&h.bases==1,"reopen foreground Flash preserves exact player");
  f.host.onTitleChanged("Flash · 游戏");ok(h.title.text.equals("Flash · 游戏")&&h.taskSessions.get("flash").title().equals("Flash · 游戏"),"Flash title updates its task");
  f.host.onOrientationRequested(true);ok(h.requestedOrientation==6&&h.mediaWindowFullscreen,"Flash landscape callback");
  f.host.onOpenLocalRequested();LcdFilePicker picker=LcdFilePicker.last;
  ok(picker.ext.equals("swf")&&picker.opens==1&&picker.roots.size()==4,"SWF picker reuses every storage root");
  ok(picker.roots.get(1).shared&&picker.roots.get(3).key.startsWith("content:"),"shared permission and SAF roots retained");
  picker.selection.onSelected("游戏.swf","/app/files/游戏.swf");ok(f.opened.equals("/app/files/游戏.swf")&&f.kind.equals("file"),"SWF selection opens same player");
  h.openFlashFile("游戏.swf","content://documents/tree/root/document/game");ok(f.kind.equals("content"),"SAF selection routed as document URI");
  h.openFlashFile("游戏.swf","file:///app/files/game.swf");ok(f.opened.equals("/app/files/game.swf"),"file URI decoded to local file");
  h.openFlashFile("游戏.swf","https://example.org/game.swf");ok(f.kind.equals("remote"),"remote SWF routes only through player");
  f.handset=true;h.tapBrowser("5");ok(f.downs==1&&f.ups==0,"Flash tap holds mapped key until scheduled release");
  h.handler.drain();ok(f.ups==1,"Flash delayed UP returns to exact foreground owner");
  h.tapBrowser("5");h.taskSessions.get("flash").releaseInput();h.handler.drain();ok(f.ups==1,"released input generation rejects stale UP");
  h.tapBrowser("5");FlashPanel replacement=new FlashPanel(h,f.host);replacement.handset=true;h.flashPlayer=replacement;h.handler.drain();
  ok(replacement.ups==0&&f.ups==1,"player identity rejects stale UP even with same task");h.flashPlayer=f;
  f.mapped=true;ok(h.isBrowserInput(new KeyEvent(0,999)),"Flash hardware mapping recognized by shared predicate");
  f.handset=false;f.handled=true;ok(h.browserKey("LEFT",true),"Flash fallback dispatch reaches game key route");
  f.handled=false;View button=new View();button.clickable=true;f.children.add(button);f.focused=button;
  ok(h.dispatchBrowserInput(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_CENTER))&&button.clicks==0,"Flash menu confirm waits for UP");
  h.dispatchBrowserInput(new KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_CENTER));ok(button.clicks==1,"Flash menu confirm clicks exactly once");
  final int[] dismissed={0};h.overlayCancel=()->dismissed[0]++;
  picker.host.show("SWF","/",new String[]{"游戏"},new Runnable[]{()->{}},()->{},()->{});
  ok(dismissed[0]==0&&h.sheets==1&&h.overlayMenuBack!=null,"picker navigation replaces its sheet without cancellation");
  h.pageEpoch++;int oldSheets=h.sheets;picker.host.show("stale","/",new String[]{},new Runnable[]{},()->{},()->{});
  ok(h.sheets==oldSheets&&!picker.host.isCurrent(),"stale picker cannot modify another page");
  h.flashPlayer=null;String oldTitle=h.title.text;f.host.onTitleChanged("late");ok(h.title.text.equals(oldTitle),"late Flash callback cannot rename foreground page");
  h.flashPlayer=f;f.host.onExitRequested();ok(h.flashPlayer==null&&!h.taskSessions.containsKey("flash")&&h.backs==1&&h.mediaPreviousLcdRotation==-1&&h.lcdRotation==90&&h.requestedOrientation==1,"Flash exit ends task and resets display");
  MainActivity b=new MainActivity();b.webPage("https://example.org");BrowserPanel browser=b.browser;
  ok(browser!=null&&b.flashPlayer==null&&browser.opens==1,"browser entry remains native browser");
  b.webPage("https://example.org/two");ok(b.browser==browser&&browser.opens==2&&b.bases==1,"browser foreground navigation preserves panel");
  browser.host.onFullscreenChanged(true);ok(!b.mediaWindowFullscreen&&b.retainedBrowserFullscreen.get("browser"),"browser fullscreen remains in LCD while recording state");
  browser.host.onOrientationRequested(true);ok(b.requestedOrientation==1&&b.lcdRotation==90&&b.browserPreviousLcdRotation==90,"browser rotates LCD only without changing handset orientation");
  browser.host.onExitRequested();ok(b.browser==null&&b.taskSessions.isEmpty()&&b.backs==1&&!b.mediaWindowFullscreen&&b.requestedOrientation==1&&b.lcdRotation==90&&b.mediaPreviousLcdRotation==-1,"browser exit releases session and display state");
  MainActivity l=new MainActivity();l.chooseLcdFile("lrc",(name,key)->{});ok(LcdFilePicker.last.ext.equals("lrc"),"music shares typed LCD selection callback");
  MainActivity paused=new MainActivity();paused.resumed=false;paused.flashPage();ok(paused.flashPlayer.pauses==1&&paused.flashPlayer.resumes==0,"new Flash follows paused Activity state");
  MainActivity restored=new MainActivity();restored.retained=true;int count=FlashPanel.created;restored.flashPage();
  ok(FlashPanel.created==count&&restored.bases==0,"retained Flash is restored before constructing a new player");
  MainActivity touch=new MainActivity();touch.flashPage();FlashPanel tf=touch.flashPlayer;tf.handset=true;
  MotionEvent contacts=new MotionEvent(new int[]{10,11,12},new float[]{1,1,2});
  touch.beginBrowserTouch(contacts,0);touch.handler.drain();
  ok(tf.downs==1&&tf.ups==0&&touch.browserTouchKeys.get(10).equals("LEFT"),"Flash touch remains held beyond synthetic tap timer");
  touch.beginBrowserTouch(contacts,0);touch.beginBrowserTouch(contacts,1);
  ok(tf.downs==1&&touch.browserTouchKeys.size()==2,"two pointers on one Flash key share one DOWN");
  touch.beginBrowserTouch(contacts,2);ok(tf.downs==2&&touch.browserDirectionPointers.contains(10)&&touch.browserTouchPressTimes.size()==3,"Flash direction and action form a sustained chord");
  touch.releaseBrowserTouch(10);ok(tf.ups==0&&touch.browserTouchKeys.size()==2,"first duplicate pointer cannot release shared Flash key");
  touch.releaseBrowserTouch(11);ok(tf.ups==1&&touch.browserTouchKeys.size()==1,"last duplicate pointer releases its key exactly once");
  MotionEvent diagonal=new MotionEvent(new int[]{13},new float[]{4,4});touch.beginBrowserTouch(diagonal,0);
  ok(tf.downs==4&&tf.ups==1&&touch.browserTouchKeys.get(13).equals("UP+LEFT"),"N88 diagonal Flash contact dispatches both axes");
  touch.releaseBrowserTouch(13);ok(tf.ups==3,"diagonal releases both axes once");
  touch.browserTouchGesture=true;touch.browserEscapePointer=99;touch.releaseBrowserTouches();
  ok(tf.ups==4&&touch.browserTouchKeys.isEmpty()&&touch.browserTouchPressTimes.isEmpty()&&touch.browserTouchPositions.isEmpty()&&touch.browserDirectionPointers.isEmpty()&&!touch.browserTouchGesture&&touch.browserEscapePointer==-1,"cancel releases sustained Flash chord and clears contact state");
  touch.releaseBrowserTouches();ok(tf.ups==4,"repeated touch cancellation is idempotent");
  touch.overlay=new Object();ok(!touch.canBeginBrowserTouch("LEFT"),"host overlay blocks sustained Flash input");touch.overlay=null;
  ok(!touch.canBeginBrowserTouch("END")&&!touch.canBeginBrowserTouch("MENU")&&!touch.canBeginBrowserTouch("POWER"),"handset escape keys never enter Flash touch mapping");
  MainActivity display=new MainActivity();display.lcdRotation=270;display.requestedOrientation=9;
  display.setMediaOrientation(true);ok(display.mediaWindowFullscreen&&display.lcdRotation==0&&display.requestedOrientation==6&&display.mediaPreviousLcdRotation==270&&display.mediaPreviousOrientation==9,"landscape saves original LCD and requested orientation");
  display.setMediaOrientation(false);ok(display.requestedOrientation==7&&display.mediaPreviousLcdRotation==270&&display.mediaPreviousOrientation==9,"portrait switch preserves original display snapshot");
  display.setMediaFullscreen(false);ok(!display.mediaWindowFullscreen&&display.lcdRotation==270&&display.requestedOrientation==9&&display.mediaPreviousLcdRotation==-1,"leaving fullscreen restores orientation and clears saved rotation");
  display.lcdRotation=180;display.requestedOrientation=3;display.setMediaOrientation(true);display.setMediaFullscreen(false);
  ok(display.lcdRotation==180&&display.requestedOrientation==3&&display.mediaPreviousLcdRotation==-1,"later fullscreen cycle captures fresh display state");
  display.setMediaOrientation(false);display.resetMediaDisplay();ok(!display.mediaWindowFullscreen&&display.lcdRotation==180&&display.requestedOrientation==3&&display.mediaPreviousLcdRotation==-1,"task exit resets portrait and LCD state");
  int geometry=display.geometryRestores;display.resetMediaDisplay();ok(display.geometryRestores==geometry,"repeated display reset is inert");
  MainActivity sync=new MainActivity();sync.webPage(null);BrowserPanel bp=sync.browser;
  bp.setFullscreenMode(true);ok(!sync.mediaWindowFullscreen&&bp.fullscreenMode&&bp.toolbar.visibility==View.GONE&&sync.title.visibility==View.GONE&&sync.footer.visibility==View.GONE,"browser fullscreen hides all LCD chrome while keeping handset fixed");
  bp.host.onOrientationRequested(true);bp.setFullscreenMode(false);
  ok(!bp.fullscreenMode&&!bp.fullscreenNotified&&!sync.mediaWindowFullscreen&&!sync.retainedBrowserFullscreen.get("browser")&&sync.requestedOrientation==1&&sync.lcdRotation==90&&sync.mediaPreviousLcdRotation==-1,"Back exits browser fullscreen before restoring original orientation");
  ok(bp.toolbar.visibility==View.VISIBLE&&sync.title.visibility==View.VISIBLE&&sync.footer.visibility==View.VISIBLE&&bp.backCalls==0&&sync.backs==0,"fullscreen Back restores chrome without navigating away");
  bp.setFullscreenMode(true);ok(bp.fullscreenMode&&!sync.mediaWindowFullscreen,"browser can reenter LCD fullscreen while shell remains visible");sync.back();
  final int[] videoHidden={0};ViewGroup videoLayer=new ViewGroup();View video=new View();videoLayer.addView(video,null);bp.content.addView(videoLayer,null);
  bp.fullScreenLayer=videoLayer;bp.customVideoView=video;bp.customVideoCallback=()->videoHidden[0]++;bp.notifyFullscreenChanged();bp.host.onOrientationRequested(false);bp.hideCustomView();
  ok(bp.customVideoView==null&&bp.fullScreenLayer==null&&bp.customVideoCallback==null&&video.parent==null&&videoLayer.parent==null&&videoHidden[0]==1,"Back detaches custom video and invokes hidden callback once");
  ok(!sync.mediaWindowFullscreen&&!bp.fullscreenNotified&&sync.requestedOrientation==1&&sync.lcdRotation==90&&sync.mediaPreviousLcdRotation==-1,"custom video Back synchronizes browser and host display state");
  ok(!bp.exitFullscreenForBack()&&videoHidden[0]==1,"already-windowed browser Back does not repeat video cleanup");
  bp.host.onOrientationRequested(true);sync.back();ok(!sync.mediaWindowFullscreen&&sync.requestedOrientation==1&&sync.lcdRotation==90,"orientation-only fullscreen uses host fallback when browser has no internal fullscreen");
  sync.lcdRotation=0;bp.host.onOrientationRequested(true);
  ok(sync.lcdRotation==90&&sync.requestedOrientation==1&&!sync.mediaWindowFullscreen,"portrait LCD becomes landscape without rotating handset");
  bp.host.onOrientationRequested(false);ok(sync.lcdRotation==0&&sync.requestedOrientation==1,"portrait request rotates LCD back only");
  sync.resetMediaDisplay();ok(sync.lcdRotation==0&&sync.browserPreviousLcdRotation==-1,"LCD override restores original portrait");
  MainActivity nested=new MainActivity();nested.webPage(null);BrowserPanel nb=nested.browser;nb.setFullscreenMode(true);
  nb.customVideoView=new View();nb.notifyFullscreenChanged();nb.setFullscreenMode(false);
  ok(nested.title.visibility==View.GONE&&nested.footer.visibility==View.GONE,"custom video keeps LCD chrome hidden when browser fullscreen toggles off");
  nb.hideCustomView();ok(nested.title.visibility==View.VISIBLE&&nested.footer.visibility==View.VISIBLE,"last fullscreen owner restores all LCD chrome");
  bp.destroyed=true;ok(!bp.exitFullscreenForBack(),"destroyed panel refuses fullscreen operations");
  MainActivity flashBack=new MainActivity();flashBack.flashPage();flashBack.setMediaOrientation(true);flashBack.back();
  ok(flashBack.flashPlayer!=null&&!flashBack.mediaWindowFullscreen&&flashBack.requestedOrientation==1&&flashBack.lcdRotation==90&&flashBack.backs==0,"Flash fullscreen Back restores display while preserving player");
  System.out.println("browser/Flash production wiring: "+checks+" assertions");
 }
}
'''
java = java.replace('%METHODS%', methods).replace('%TAP%', tap).replace('%BROWSER_METHODS%', browser_methods)
extra = {name: (ROOT / 'app/src/main/java/com/nokia/ultra' / name).read_text().replace('package com.nokia.ultra;', '')
         for name in ('TaskSession.java', 'TaskPolicy.java', 'EightWayDirectionPolicy.java')}
run_java(java, extra, prefix='nokia-browser-flash-')
restoration = block(source, 'private void switchToTask(String id)')
assert 'setBrowserLcdFullscreen(fullscreen);' in restoration
assert 'setMediaFullscreen(fullscreen);' not in restoration
assert 'retainedBrowserRotation.get(id)' in restoration
assert 'retainedBrowserRotation.put(id, lcdRotation)' in block(source, 'private void parkActiveTask()')
assert 'setRequestedOrientation' not in block(source, 'private void setBrowserLcdOrientation(boolean landscape)')
assert 'FlashPanel target' not in block(source, 'private void webPage(String url, boolean flashHome)')
print('production SHA256', hashlib.sha256(source.encode()).hexdigest())
