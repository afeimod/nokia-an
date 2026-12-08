#!/usr/bin/env python3
"""Exercise unmodified Main music navigation and panel restoration against JVM boundaries."""
from pathlib import Path
import os
import re
import runpy
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
MAIN = (ROOT / 'app/src/main/java/com/nokia/ultra/MainActivity.java').read_text()
PANEL = (ROOT / 'app/src/main/java/com/nokia/ultra/MediaPlayerPanel.java').read_text()
# Reuse the existing real Service-method harness, including its independently executed checks.
background = runpy.run_path(str(ROOT / 'tools/test-music-background.py'))
block = background['block']
track = block(PANEL, 'public static final class Track')
track = track.replace('public final String title;', 'Track(String key, boolean video) { this(key, key, null, video ? "video/mp4" : "audio/mpeg"); }\n    public final String title;', 1)
panel_methods = '\n'.join(block(PANEL, signature) for signature in [
    'public void restoreMusicPlayback()',
    'public void restoreMusicPlaybackOrSetQueue(',
    'public void detachForHostDestroy()', 'public void destroy()', 'private void unbindMusicService()'])
main_methods = '\n'.join(block(MAIN, signature) for signature in [
    'private void playTracks(', 'private void showCurrentMusic()', 'private void showMediaPlayer(',
    'private void exitMusicPlayer()', 'private void releaseContent()', 'private void closeSelectedTask()', 'private void finishTask(String id)'])

panel = r'''class MediaPlayerPanel extends View {
 enum State {IDLE,LOADING,PAUSED,PLAYING,BUFFERING,COMPLETED,ERROR}
 __TRACK__
 interface Host {
  void onOptions(); void onBack(); void onOpenLibrary(); void onOpenList();
  void onToggleFullscreen(); void onToggleOrientation(); void onEditText(EditText f,Runnable r);
  void onUserOperation(); void onPlaybackState(Track t,State s,long p,long d); void onError(Track t,String m);
 }
 static MusicPlaybackService shared; MusicPlaybackService musicService;
 boolean video,destroyed,resumed,musicBound,preserveMusicOnDestroy,wantedPlaying;
 Handler main=new Handler();Runnable ticker=()->{};Worker metadataWorker=new Worker();App context=new App();Object musicListener=new Object();
 __CONNECTION__;
 __COMMAND__
 final ArrayList<MusicCommand> musicCommands=new ArrayList<>();
 PlaybackPolicy.Mode mode=PlaybackPolicy.Mode.LIST_LOOP;int syncs,queueSets;
 MediaPlayerPanel(Object c,Host h,boolean v){video=v;musicService=shared;}
 boolean isVideoMode(){return video;} void ensureAlive(){if(destroyed)throw new IllegalStateException();}
 void musicCommand(MusicCommand c){if(musicService==null)musicCommands.add(c);else c.accept(musicService);}
 void connect(MusicPlaybackService s){musicConnection.onServiceConnected(new ComponentName(),s.new LocalBinder());}
 void syncMusic(MusicPlaybackService s){syncs++;} void setQueue(List<Track> tracks,int index,boolean autoplay){queueSets++;musicCommand(s->s.setQueue(tracks,index,autoplay));}
 boolean isFullscreen(){return false;}boolean isVideoLandscape(){return false;}void hideVideoRestoreControl(){}void cancelHeldSeek(){}void destroyLyrics(){}void releasePlayer(){}void releaseSurface(){}void handleKey(String k,boolean d){}
 void onResume(){resumed=true;}void onPause(){resumed=false;}void setMuted(boolean b){}
 __PANEL_METHODS__
}
'''.replace('__TRACK__', track).replace('__COMMAND__', block(PANEL, 'private interface MusicCommand')).replace('__PANEL_METHODS__', panel_methods).replace('__CONNECTION__', block(PANEL, 'private final ServiceConnection musicConnection = new ServiceConnection()'))
service_source = background['source']
service_source = service_source.replace(block(service_source, 'class MediaPlayerPanel'), panel, 1)
service_source = service_source.replace('class Uri {static Uri fromFile(File f){return new Uri();}static Uri parse(String s){return new Uri();}}',
    'class Uri {final String value;Uri(String s){value=s;}static Uri fromFile(File f){return new Uri(f.toURI().toString());}static Uri parse(String s){return new Uri(s);}public String toString(){return value;}}')
service_source = service_source.replace('boolean playing,released,wake;', 'Uri dataSource;boolean playing,released,wake;')
service_source = service_source.replace('void setDataSource(Object c,Uri u){}', 'void setDataSource(Object c,Uri u){dataSource=u;}')
service_source = service_source.replace('class Handler{', 'class Handler{void post(Runnable r){}')
service_source = service_source.replace(block(service_source, 'void stopPlayback()'), block(background['SERVICE'], 'public void stopPlayback()'))
service_source = service_source.replace('public class MusicServiceBoundaryTest {', '''public class MusicServiceBoundaryTest {
 static final int NOTIFICATION=4107;int foregroundStops,selfStops;NotificationManager notifications=new NotificationManager();Session session=new Session();
 void stopForeground(boolean remove){foregroundStops++;}void stopSelf(){selfStops++;}NotificationManager getSystemService(Class<NotificationManager> c){return notifications;}
''')
# Existing fake song creation now uses the actual Track description plus a convenience constructor.

host_source = r'''package com.nokia.ultra;
import java.util.*;
class View {static final int GONE=8;Object parent;View(){parent=new View(false);}View(boolean stop){parent=null;}Object getParent(){return parent;}void setVisibility(int v){}void setBackgroundColor(int c){}void setBackground(Object d){}void addView(Object o,Object p){}void setText(String s){} }
class ViewGroup extends View {void removeView(View v){}}
class FrameLayout {static class LayoutParams {LayoutParams(int w,int h){}}}
class Color {static final int BLACK=0;}
class TtpodUi {static Object createBackground(){return null;}}
class EditText extends View {String text="";void setShowSoftInputOnFocus(boolean b){}String getText(){return text;}void setText(String s){text=s;}}
class Worker {void shutdownNow(){}}
class App {int unbinds;App getApplicationContext(){return this;}void unbindService(Object c){unbinds++;}}
class ComponentName {}
interface IBinder {}
interface ServiceConnection {void onServiceConnected(ComponentName n,IBinder b);void onServiceDisconnected(ComponentName n);}
class Config {int orientation;}
class Resources {Config getConfiguration(){return new Config();}}
class NokiaSoundEffects {enum Effect {CONFIRM}}
class Runtime extends View {void destroy(){}void release(){}void close(){}void setGuestEditorImeEnabled(boolean b){}void cancelHold(){}void onHostPause(){}void pauseForTaskSwitch(){}}
class BrowserPanel extends Runtime {void releaseInputForOverlay(){}}
class Library {void recordPlayed(String s){}}
class TaskSession {enum Kind {SHELL,BROWSER,SYMBIAN,JAVA}final String id;Kind kind=Kind.SHELL;int inputReleases;TaskSession(){this("");}TaskSession(String id){this.id=id;}void releaseInput(){inputReleases++;}void finish(){}}
class TaskPolicy {static TaskSession selectedTask(List<TaskSession> snapshot,int index,Map<String,TaskSession> sessions){return index>=0&&index<snapshot.size()?sessions.get(snapshot.get(index).id):null;}}
class NotificationManager {int canceled;void cancel(int id){canceled++;}}
class Session {boolean active=true;void setActive(boolean value){active=value;}}
class MusicPlaybackService extends MusicServiceBoundaryTest {
 final class LocalBinder implements IBinder {MusicPlaybackService service(){return MusicPlaybackService.this;}}
 void setMode(PlaybackPolicy.Mode m){mode=m;}void removeListener(Object l){}void addListener(Object l){}
}
public class MusicNavigationBoundaryTest {
 static int checks;static void check(boolean v,String s){checks++;if(!v)throw new AssertionError(s);}
 static MediaPlayerPanel.Track track(String key,String uri){return new MediaPlayerPanel.Track(key,key,uri==null?null:Uri.parse(uri),"audio/mpeg");}
 final Map<String,TaskSession> taskSessions=new HashMap<>();String activeTaskId="",mediaHeld="",mrpAppId="",browserHeld="";
 MediaPlayerPanel mediaPanel,retainedPanel;List<MediaPlayerPanel.Track> activeMediaTracks=Collections.emptyList();Runnable currentPage,qdClockTick=()->{},acceptAction,optionAction;
 Runtime shell,onlineMusicPage,flashPlayer,qdShell,snakeView,mrpGame,maopaoCommunity,brickGame,camera,videoSurface,recorder,keyboard,pinyin;BrowserPanel browser;
  final Map<String,View> retainedTaskViews=new HashMap<>();final Map<String,Object> retainedTaskIcons=new HashMap<>(),retainedBrowserFullscreen=new HashMap<>();final Map<String,ShellTaskSnapshot> retainedShellTasks=new HashMap<>();List<TaskSession> taskSwitcherSnapshot=Collections.emptyList();int taskSwitcherIndex,homeCount;String nativeTaskId="",javaTaskId="";boolean javaRunning,javaClosePending;View nativeTexture,javaViewport;
  void refreshTaskSwitcher(){}void dismissTaskSwitcher(){}void releaseRuntimeInput(){}void detachNativeSurface(){}void closeNativeSession(){}void closeInlineMidlet(){}void showTaskSwitcher(){}
  List<TaskSession> liveTaskSessions(){return new ArrayList<>(taskSessions.values());}
  void home(){homeCount++;releaseContent();}
 Object browserLastFocus,editing,keyboardComplete,formSelection,pageDirection;
 final List<Object> formFields=new ArrayList<>();Handler handler=new Handler();int pageEpoch,pageEpochSequence,backCount;
 boolean ttpodScreen,muted,resumed=true,mediaWindowFullscreen;View page=new View(),title=new View(),left=new View(),body=new View();Library mediaLibrary=new Library();
 boolean resumeRetainedShellResource(String k){if(retainedPanel==null)return false;mediaPanel=retainedPanel;retainedPanel=null;return true;}
 void base(String n,Runnable redraw){releaseContent();currentPage=redraw;}
 void back(){backCount++;releaseContent();}void push(Runnable r){r.run();}
 void mediaOptions(int e){}void mediaHome(boolean v){}void showCurrentMediaQueue(int e){}void toggleMedia(){}
 void setMediaFullscreen(boolean b){}void setMediaOrientation(boolean b){}Resources getResources(){return new Resources();}
 void inputOverlay(String t,String value,java.util.function.Function<String,Boolean> accept,Runnable cancel){}void playEffect(NokiaSoundEffects.Effect e){}
 void foot(String left,Runnable action,String right,Runnable back){}String shorten(String s,int n){return s;}void notice(String t,String m){}void updateBackdropPlayback(){}
 // Finishing a restored shell snapshot destroys its media panel, as the real snapshot does.

 void parkActiveTask(){}void resetMediaDisplay(){}boolean hasLiveRuntimeTask(){return false;}void stopRuntime(){}
 void releaseMrpInput(){}void releaseBrickInput(){}void stopRecording(){}void browserKey(String s,boolean b){}void setBrowserImeEnabled(boolean b){}
 class ShellTaskSnapshot {final MediaPlayerPanel media=mediaPanel;final View savedPage=page;Runtime mrp,brick,flash,savedCamera;void destroy(){if(media!=null)media.destroy();}__PARK__}
 __MAIN_METHODS__
 static MusicPlaybackService service(){MusicPlaybackService s=new MusicPlaybackService();MediaPlayerPanel.shared=s;return s;}
 static void restoration(){
  MusicPlaybackService s=service();MediaPlayerPanel.Track a=track("a",null),b=track("b",null);s.setQueue(Arrays.asList(a,b),1,true);s.player.ready();s.seekTo(4321);MediaPlayer original=s.player;int starts=original.starts;
  MusicNavigationBoundaryTest h=new MusicNavigationBoundaryTest();h.showCurrentMusic();check(h.mediaPanel!=null&&h.mediaPanel.syncs==1,"main current music reconnects");check(s.player==original&&s.position()==4321&&original.starts==starts&&s.index==1,"main restore preserves player position index and start count");
  h.currentPage.run();check(s.player==original&&s.position()==4321&&original.starts==starts,"main redraw preserves ongoing music");
  h.mediaPanel.restoreMusicPlaybackOrSetQueue(Arrays.asList(track("fallback",null)),0,true);check(s.player==original&&s.index==1,"fallback never overrides active service queue");
  h.mediaPanel.restoreMusicPlaybackOrSetQueue(Collections.emptyList(),0,false);check(s.player==original&&s.wantedPlaying,"empty fallback preserves live playback");
  MediaPlayerPanel delayed=new MediaPlayerPanel(h,null,false);delayed.musicService=null;ArrayList<MediaPlayerPanel.Track> fallback=new ArrayList<>(Arrays.asList(track("old",null)));delayed.restoreMusicPlaybackOrSetQueue(fallback,0,false);fallback.clear();delayed.connect(s);check(s.player==original,"late bind sees live queue rather than stale UI");
  MusicPlaybackService empty=service();MediaPlayerPanel copy=new MediaPlayerPanel(h,null,false);copy.musicService=null;ArrayList<MediaPlayerPanel.Track> fresh=new ArrayList<>(Arrays.asList(a,b));copy.restoreMusicPlaybackOrSetQueue(fresh,1,false);fresh.clear();copy.connect(empty);check(empty.index==1&&empty.queue.size()==2&&!empty.wantedPlaying,"empty service initializes copied fallback once");
 }
 static void explicitSelectionAndHttp(){
  MusicPlaybackService s=service();MediaPlayerPanel.Track a=track("old",null);s.setQueue(Arrays.asList(a),0,true);s.player.ready();MediaPlayer old=s.player;
  MusicNavigationBoundaryTest h=new MusicNavigationBoundaryTest();h.showCurrentMusic();MediaPlayerPanel.Track online=track("catalog:opaque-id","https://music.example.test/song.mp3?token=abc");h.playTracks(Arrays.asList(a,online),1);
  check(s.currentTrack()==online&&s.index==1&&s.player!=old&&old.released,"new selection replaces previous playing song");check(s.player.dataSource==online.uri,"Main preserves resolved HTTP URI with opaque catalog key");s.player.ready();check(s.player.playing,"selected online track starts");
  MediaPlayerPanel retained=new MediaPlayerPanel(h,null,false);h.retainedPanel=retained;MediaPlayer before=s.player;h.playTracks(Arrays.asList(online,a),1);check(h.mediaPanel==retained&&s.currentTrack()==a&&s.player!=before,"retained player still honors a different selected track");
  s.setQueue(Arrays.asList(track("http://music.example.test/direct.mp3",null)),0,true);check(s.player.dataSource.toString().equals("http://music.example.test/direct.mp3"),"Service accepts a direct HTTP key");
  MediaPlayerPanel.Track supplied=track("not-a-url","http://music.example.test/resolved.mp3");s.setQueue(Arrays.asList(supplied),0,true);check(s.player.dataSource==supplied.uri,"supplied HTTP URI takes priority over key");
  s.player.ready();s.setQueue(Arrays.asList(a),0,false);s.player.ready();check(!s.focusHeld&&!s.player.playing,"paused queue replacement releases old audio focus");
 }
 static void navigationLifecycle(){
  MusicPlaybackService s=service();s.setQueue(Arrays.asList(track("a",null)),0,true);s.player.ready();MediaPlayer original=s.player;
  MusicNavigationBoundaryTest h=new MusicNavigationBoundaryTest();h.showCurrentMusic();MusicNavigationBoundaryTest.ShellTaskSnapshot parked=h.new ShellTaskSnapshot();MediaPlayerPanel panel=h.mediaPanel;parked.park();check(h.mediaPanel==null&&parked.media==panel&&s.player==original&&original.playing,"END snapshot parks the panel without stopping service music");h.mediaPanel=parked.media;h.activeTaskId="restored-music";h.taskSessions.put(h.activeTaskId,new TaskSession(h.activeTaskId));h.retainedShellTasks.put(h.activeTaskId,parked);h.releaseContent();check(s.player==original&&original.playing,"restored snapshot ordinary navigation detaches before snapshot destruction");
  h.showCurrentMusic();h.exitMusicPlayer();check(s.player==null&&s.queue.isEmpty()&&!s.foreground&&h.backCount==1,"explicit exit stops real service and queue before navigating");
  s.setQueue(Arrays.asList(track("b",null)),0,true);s.player.ready();h.showCurrentMusic();original=s.player;h.mediaPanel.detachForHostDestroy();h.mediaPanel.destroy();check(s.player==original&&original.playing,"host destruction followed by routine destroy preserves music");
 }
 static void exitBeforeBinding(){
  MusicPlaybackService s=service();s.setQueue(Arrays.asList(track("live",null)),0,true);s.player.ready();MediaPlayer original=s.player;
  MusicNavigationBoundaryTest h=new MusicNavigationBoundaryTest();MediaPlayerPanel p=new MediaPlayerPanel(h,null,false);p.musicService=null;p.musicBound=true;
  p.restoreMusicPlaybackOrSetQueue(Arrays.asList(track("stale",null)),0,true);p.destroy();
  check(p.musicBound&&p.context.unbinds==0&&s.player==original,"explicit early exit retains pending binding until STOP can reach service");
  check(p.musicCommands.isEmpty(),"early exit discards pending queue restore commands");
  p.destroy();p.detachForHostDestroy();p.connect(s);
  check(s.player==null&&s.queue.isEmpty()&&!s.foreground,"late connected callback stops live playback after explicit exit");
  check(!p.musicBound&&p.context.unbinds==1&&p.syncs==0&&p.musicService==null,"late exit callback unbinds exactly once without restoring dead UI");
  s.setQueue(Arrays.asList(track("keep",null)),0,true);s.player.ready();original=s.player;
  p=new MediaPlayerPanel(h,null,false);p.musicService=null;p.musicBound=true;p.restoreMusicPlayback();p.detachForHostDestroy();
  check(!p.musicBound&&p.context.unbinds==1&&p.musicCommands.isEmpty(),"host teardown immediately unbinds pending connection");
  p.connect(s);check(s.player==original&&original.playing&&p.context.unbinds==1,"late callback after host detach preserves service and does not double unbind");
 }
 static void closeTask(){
   MusicPlaybackService s=service();s.setQueue(Arrays.asList(track("playing",null)),0,true);s.player.ready();MediaPlayer original=s.player;
   MusicNavigationBoundaryTest h=new MusicNavigationBoundaryTest();h.showCurrentMusic();MediaPlayerPanel p=h.mediaPanel;h.activeMediaTracks=s.tracks();TaskSession selected=new TaskSession("music");h.activeTaskId=selected.id;h.taskSessions.put(selected.id,selected);h.taskSwitcherSnapshot=Arrays.asList(selected);
   h.closeSelectedTask();
   check(s.player==null&&original.released&&s.queue.isEmpty()&&!s.foreground&&!s.focusHeld,"task switcher close stops real service player queue foreground lifetime and focus");
   check(s.foregroundStops==1&&s.selfStops==1&&s.notifications.canceled==1&&!s.session.active,"real Service STOP removes notification deactivates media session and stops started lifetime");
   check(h.mediaPanel==null&&h.activeMediaTracks.isEmpty()&&p.destroyed&&!p.preserveMusicOnDestroy,"task close clears foreground music before home can preserve-detach it");
   check(h.homeCount==1&&selected.inputReleases==1&&h.taskSessions.isEmpty()&&h.activeTaskId.isEmpty(),"task close releases input finishes identity and returns home");
   s.setQueue(Arrays.asList(track("pending",null)),0,true);s.player.ready();original=s.player;h.showCurrentMusic();p=h.mediaPanel;p.musicService=null;p.musicBound=true;p.restoreMusicPlaybackOrSetQueue(Arrays.asList(track("stale",null)),0,true);h.activeMediaTracks=s.tracks();selected=new TaskSession("pending-music");h.activeTaskId=selected.id;h.taskSessions.put(selected.id,selected);h.taskSwitcherSnapshot=Arrays.asList(selected);
   h.closeSelectedTask();
   check(p.destroyed&&!p.preserveMusicOnDestroy&&p.musicBound&&p.context.unbinds==0&&p.musicCommands.isEmpty()&&h.mediaPanel==null&&h.activeMediaTracks.isEmpty(),"task close before binding retains only pending STOP and clears UI commands");
   p.connect(s);
   check(s.player==null&&original.released&&s.queue.isEmpty()&&!s.foreground&&!s.focusHeld,"late binding after task close stops actual service without replaying stale queue");
   check(s.foregroundStops==2&&s.selfStops==2&&s.notifications.canceled==2&&!s.session.active,"late-bound STOP completes notification session and service cleanup exactly once");
   check(!p.musicBound&&p.context.unbinds==1&&p.syncs==1&&p.musicService==null,"late task-close callback unbinds once without refreshing destroyed panel");
  }
  public static void main(String[] args){restoration();explicitSelectionAndHttp();navigationLifecycle();exitBeforeBinding();closeTask();System.out.println("music navigation production boundaries: "+checks+" checks passed");}
}
'''.replace('__MAIN_METHODS__', main_methods).replace('__PARK__', block(MAIN, 'void park()'))

with tempfile.TemporaryDirectory(prefix='nokia-music-navigation-') as tmp:
    base = Path(tmp) / 'com/nokia/ultra'
    base.mkdir(parents=True)
    (base / 'MusicServiceBoundaryTest.java').write_text(service_source)
    (base / 'MusicNavigationBoundaryTest.java').write_text(host_source)
    (base / 'PlaybackPolicy.java').write_text((ROOT / 'app/src/main/java/com/nokia/ultra/PlaybackPolicy.java').read_text())
    config = Path(tmp) / 'android/content/res/Configuration.java'
    config.parent.mkdir(parents=True)
    config.write_text('package android.content.res;public class Configuration{public static final int ORIENTATION_LANDSCAPE=2;}')
    jdk = Path(os.environ.get('NOKIA_TEST_JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
    javac = str(jdk / 'bin/javac') if (jdk / 'bin/javac').exists() else 'javac'
    java = str(jdk / 'bin/java') if (jdk / 'bin/java').exists() else 'java'
    subprocess.run([javac, '-d', tmp, *map(str, Path(tmp).rglob('*.java'))], check=True)
    subprocess.run([java, '-cp', tmp, 'com.nokia.ultra.MusicNavigationBoundaryTest'], check=True)
