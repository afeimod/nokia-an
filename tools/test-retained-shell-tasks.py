#!/usr/bin/env python3
"""Execute retained-page production code against observable Android/resource boundaries."""
from pathlib import Path
import hashlib
import re
from host_input_test_support import block, run_java

ROOT = Path(__file__).resolve().parents[1]
source = (ROOT / 'app/src/main/java/com/nokia/ultra/MainActivity.java').read_text()
task = (ROOT / 'app/src/main/java/com/nokia/ultra/TaskSession.java').read_text().replace('package com.nokia.ultra;', '')
methods = '\n'.join(block(source, signature) for signature in [
    'private final class ShellTaskSnapshot',
    'private void retainShellPageForEnd()',
    'private void endToStandby()',
    'private boolean deliverPageResult(int epoch, Runnable action)',
    'private void redrawInstalledCatalogPage()',
    'protected void onResume()',
])
java = r'''
import java.util.*;
class View {ViewGroup parent; int focused,invalidated;Object getParent(){return parent;}
 void requestFocus(){focused++;}void requestFocusFromTouch(){focused++;}void invalidate(){invalidated++;}}
class ViewGroup extends View {ArrayList<View> children=new ArrayList<>();
 void addView(View v,Object p){if(v.parent!=null)throw new AssertionError("already attached");children.add(v);v.parent=this;}
 void removeView(View v){children.remove(v);v.parent=null;}}
class LinearLayout extends ViewGroup {}
class FrameLayout extends ViewGroup {static class LayoutParams{LayoutParams(int a,int b){}}}
class TextView extends View {String text;void setText(String s){text=s;}}
class EditText extends View {String text="draft";}
class OfflinePinyinEngine {}
class Surface {int released;void release(){released++;}}
class MediaRecorder {int stopped,released;void stop(){stopped++;}void release(){released++;}}
class MediaPlayerPanel extends View {static class Track{}int paused,resumed,destroyed,keys;boolean video;
 void onPause(){paused++;}void onResume(){resumed++;}void destroy(){destroyed++;}
 void handleKey(String k,boolean down){keys++;}boolean isVideoMode(){return video;}}
class FlashPanel {int paused,resumed,destroyed;void pauseForTaskSwitch(){paused++;}void resumeFromTaskSwitch(){resumed++;}void onPause(){paused++;}void onResume(){resumed++;}void destroy(){destroyed++;}}
class TtpodOnlinePage {void destroy(){}}
class CameraPanel {int closed,resumed;void close(){closed++;}void resume(){resumed++;}}
class BrickGameView {int paused,resumed,released;void onHostPause(){paused++;}void onHostResume(){resumed++;}void release(){released++;}}
class MrpGameView extends BrickGameView {}
class SnakeView extends View {}
class MaopaoCommunityView extends View {}
class DeviceServices {static class Row{}}
class UltraCallService {static Call active;static class Call{int disconnects;void disconnect(){disconnects++;}}}
class Queue {ArrayDeque<Runnable> items=new ArrayDeque<>();void post(Runnable r){items.add(r);}void removeCallbacks(Runnable r){items.remove(r);}void drain(){while(!items.isEmpty())items.remove().run();}}
class HandsetGuideView {int closed;void closeGuide(){closed++;}}
class Lifecycle {protected void onResume(){}}
class ResumeBoundary {void start(){}void onResume(){}void resume(){}boolean canDetectOrientation(){return true;}void enable(){}}
class PhoneStorage {static boolean isGranted(Object c){return false;}}
class Host extends Lifecycle {
 ResumeBoundary lcdOrientationListener,bootPlayer,browser;ResumeBoundary cellular=new ResumeBoundary(),soundEffects=new ResumeBoundary();
 String lcdRotationMode="manual",pendingPhoneStorageType;Runnable qdClockTick=()->{};boolean booting,nativeRunning,javaRunning,bootReady;
 void enterImmersiveMode(){}void resetLcdAutoRotation(){}void restoreLcdGeometry(){}void updateBackdropPlayback(){}void runtimeManager(){}void attachNativeSurface(){}void finishPhoneStorageAccess(){}
 interface DirectionAction{void accept(String key);}
 LinearLayout page=new LinearLayout(),keyboard;FrameLayout body=new FrameLayout(),lcd=new FrameLayout();
 TextView title=new TextView(),left=new TextView(),right=new TextView(),calendarLunarLabel;
 String pageName="记事本",inputMode="abc",dial="12",messageAddress="address",filter="filter",mrpAppId="",mediaHeld="",lastDigit="",activeTaskId="";
 int pageEpoch=10,index=0,columns=1,editingDraftIndex=3,mediaMenuRootIndex,installedCatalogPageEpoch;
 long choiceGeneration=8,lastTap,shellTaskSequence;
 Runnable currentPage,leftAction,rightAction,acceptAction,optionAction,keyboardComplete,mediaMenuRoot,installedCatalogPageRefresh;
 DirectionAction pageDirection;ArrayList<View> choices=new ArrayList<>();ArrayList<Runnable> actions=new ArrayList<>();
 ArrayDeque<Runnable> history=new ArrayDeque<>();ArrayList<EditText> formFields=new ArrayList<>();
 EditText editing;View formSelection;OfflinePinyinEngine pinyin;
 boolean calculatorKeyboard,uppercase,ttpodScreen,pendingMediaVideo,resumed=true,powered=true;
 Calendar calendarMonth;List<DeviceServices.Row> folderRows;
 MediaPlayerPanel mediaPanel;FlashPanel flashPlayer;TtpodOnlinePage onlineMusicPage;List<MediaPlayerPanel.Track> activeMediaTracks=Collections.emptyList();
 CameraPanel camera;MediaRecorder recorder;Surface videoSurface;BrickGameView brickGame;MrpGameView mrpGame;HandsetGuideView handsetGuide;
 SnakeView snakeView;MaopaoCommunityView maopaoCommunity;Object qdShell;
 class Shell {int cancels;void cancelHold(){cancels++;}}Shell shell=new Shell();Queue handler=new Queue();
 HashMap<String,ShellTaskSnapshot> retainedShellTasks=new HashMap<>();Map<String,TaskSession> taskSessions=new LinkedHashMap<>();
 int homeCalls,overlayDismisses,mrpReleases,brickReleases;boolean finishing,destroyed,installedCatalogDestroyed;Object overlay;
 boolean isFinishing(){return finishing;}boolean isDestroyed(){return destroyed;}
 void releaseMrpInput(){mrpReleases++;}void releaseBrickInput(){brickReleases++;}void resetMediaDisplay(){}
 Object taskIcon(String a,String b){return null;}
 void registerTask(String id,TaskSession.Kind kind,String name,Object icon){taskSessions.put(id,new TaskSession(id,kind,name));activeTaskId=id;}
 void parkActiveTask(){ShellTaskSnapshot s=new ShellTaskSnapshot();retainedShellTasks.put(activeTaskId,s);s.park();taskSessions.get(activeTaskId).background();activeTaskId="";}
 void dismissOverlay(){overlayDismisses++;}void home(){homeCalls++;pageEpoch++;history.clear();}
}
class Test {
 static int checks;static void ok(boolean v,String message){checks++;if(!v)throw new AssertionError(message);}
 public static void main(String[]args){
 Host h=new Host();h.lcd.addView(h.page,null);EditText draft=new EditText();h.editing=draft;h.formFields.add(draft);
 h.choices.add(draft);Runnable action=()->{};h.actions.add(action);h.history.push(action);h.acceptAction=action;
 h.pageDirection=key->{};h.pinyin=new OfflinePinyinEngine();
 MediaPlayerPanel media=new MediaPlayerPanel();h.mediaPanel=media;h.mediaHeld="LEFT";
  FlashPanel flash=new FlashPanel();h.flashPlayer=flash;
 BrickGameView brick=new BrickGameView();MrpGameView mrp=new MrpGameView();h.brickGame=brick;h.mrpGame=mrp;
 CameraPanel camera=new CameraPanel();h.camera=camera;MediaRecorder recorder=new MediaRecorder();h.recorder=recorder;
 LinearLayout page=h.page;int epoch=h.pageEpoch;h.endToStandby();
 ok(h.homeCalls==1&&h.overlayDismisses==1,"END closes overlay before standby");
 ok(h.retainedShellTasks.size()==1,"one retained built-in page");
 TaskSession session=h.taskSessions.values().iterator().next();ok(session.kind==TaskSession.Kind.SHELL&&session.state()==TaskSession.State.BACKGROUND,"live shell session");
 Host.ShellTaskSnapshot s=h.retainedShellTasks.values().iterator().next();
 ok(s.savedPage==page&&page.parent==null,"retain exact detached page");
 ok(media.paused==1&&media.destroyed==0&&media.keys==1,"shell music pauses its UI observer and releases held seek without destroying it");
  ok(flash.paused==1&&flash.destroyed==0&&h.flashPlayer==null,"parked Flash pauses exact player without destroying it");
 ok(brick.paused==1&&mrp.paused==1&&brick.released==0&&mrp.released==0,"games pause without releasing engines");
 ok(h.mediaPanel==null&&h.mrpGame==null&&h.recorder==null,"foreground resources clear");
 final int[] results={0};ok(h.deliverPageResult(epoch,()->results[0]++),"background result accepted");ok(results[0]==0,"background result cannot alter foreground");
 h.page=new LinearLayout();h.body=new FrameLayout();h.editing=null;h.choices.clear();h.actions.clear();h.history.clear();
 h.retainedShellTasks.clear();s.restore();
 ok(h.page==page&&h.pageEpoch==epoch&&h.editing==draft&&h.formFields.get(0)==draft,"restore identity, token, unsaved editor");
 ok(h.actions.get(0)==action&&h.acceptAction==action&&h.history.peek()==action,"restore callbacks and navigation trail");
 ok(h.mediaPanel==media&&h.mrpGame==mrp&&h.recorder==recorder,"restore exact resource instances");
  ok(h.flashPlayer==flash&&flash.resumed==1,"restored Flash resumes the retained player");
 ok(h.dial.equals("12")&&h.messageAddress.equals("address")&&h.filter.equals("filter")&&h.editingDraftIndex==3,"restore page values");
 ok(results[0]==1&&media.resumed==1&&mrp.resumed==1&&brick.resumed==1,"deliver results and resume retained engines");
 s.pauseForActivity();ok(media.paused==2&&recorder.stopped==1&&recorder.released==1,"real Activity pause handles retained resources");
 s.destroy();s.destroy();ok(media.destroyed==1&&mrp.released==1&&brick.released==1&&recorder.released==1,"close releases resources exactly once");
  ok(flash.paused==2&&flash.destroyed==1,"Activity pause and close preserve Flash lifecycle ownership");
 ok(!h.deliverPageResult(999,()->results[0]++),"closed epoch result rejected");
 Host call=new Host();UltraCallService.active=new UltraCallService.Call();call.endToStandby();
 ok(UltraCallService.active.disconnects==1&&call.homeCalls==0&&call.retainedShellTasks.isEmpty(),"END retains real-call disconnect");UltraCallService.active=null;
 Host home=new Host();home.pageName="待机";home.handsetGuide=new HandsetGuideView();home.endToStandby();ok(home.retainedShellTasks.isEmpty(),"END on home creates no task");ok(home.handsetGuide.closed==1,"END dismisses handset guide");
 Host catalog=new Host();final int[] refreshes={0};catalog.installedCatalogPageEpoch=catalog.pageEpoch;
 catalog.installedCatalogPageRefresh=()->refreshes[0]++;catalog.endToStandby();
 Host.ShellTaskSnapshot cs=catalog.retainedShellTasks.values().iterator().next();catalog.overlay=new Object();
 catalog.redrawInstalledCatalogPage();ok(cs.catalogRefreshPending&&refreshes[0]==0,"background catalog completion marks owner dirty without redrawing foreground overlay");
 catalog.overlay=null;catalog.retainedShellTasks.clear();cs.restore();ok(refreshes[0]==1,"restored catalog updates once after background load");
 Host clean=new Host();clean.installedCatalogPageEpoch=clean.pageEpoch;clean.installedCatalogPageRefresh=()->refreshes[0]++;
 clean.endToStandby();Host.ShellTaskSnapshot unchanged=clean.retainedShellTasks.values().iterator().next();clean.retainedShellTasks.clear();unchanged.restore();
 ok(refreshes[0]==1,"unchanged retained catalog preserves existing page without rebuilding");
 Host videoHost=new Host();videoHost.lcd.addView(videoHost.page,null);MediaPlayerPanel video=new MediaPlayerPanel();video.video=true;videoHost.mediaPanel=video;videoHost.endToStandby();
  Host.ShellTaskSnapshot videoTask=videoHost.retainedShellTasks.values().iterator().next();
  ok(video.paused==1&&video.resumed==0&&video.destroyed==0,"END parks video paused without destroying its player");
  videoHost.resumed=false;videoHost.onResume();
  ok(video.resumed==0&&videoHost.mediaPanel==null,"Activity resume leaves retained background video paused");
  videoHost.retainedShellTasks.clear();videoTask.restore();
  ok(videoHost.mediaPanel==video&&video.resumed==1,"foreground task restore resumes the retained video");
  Host musicHost=new Host();musicHost.lcd.addView(musicHost.page,null);MediaPlayerPanel music=new MediaPlayerPanel();musicHost.mediaPanel=music;musicHost.endToStandby();musicHost.resumed=false;musicHost.onResume();
  ok(music.paused==1&&music.resumed==1&&musicHost.mediaPanel==null,"Activity resume reconnects retained background music UI only");
  System.out.println("retained shell production contracts: "+checks+" assertions");
 }
}
'''
# Expose declarations to the separate assertion driver; production bodies stay unchanged.
java=java.replace('\n}\nclass Test {', '\n'+methods.replace('private ', '')+'\n}\nclass Test {',1)
run_java(java, {'TaskSession.java':task}, prefix='nokia-retained-tasks-')
assert 'pageEpoch = ++pageEpochSequence;' in block(source, 'private void releaseContent()')
assert 'pageEpoch++;' not in block(source, 'private void releaseContent()')
print('production SHA256',hashlib.sha256(source.encode()).hexdigest())
