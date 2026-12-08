#!/usr/bin/env python3
"""Execute production music queue/player/focus methods with deterministic JVM media boundaries."""
from pathlib import Path
import re
import subprocess
import tempfile
import os

ROOT = Path(__file__).resolve().parents[1]
SERVICE = (ROOT / 'app/src/main/java/com/nokia/ultra/MusicPlaybackService.java').read_text()
PANEL = (ROOT / 'app/src/main/java/com/nokia/ultra/MediaPlayerPanel.java').read_text()

def block(text, signature):
    masked = re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'', lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), text)
    start = masked.index(signature)
    opening = masked.index('{', start)
    depth = 0
    for end in range(opening, len(masked)):
        depth += (masked[end] == '{') - (masked[end] == '}')
        if not depth:
            return text[start:end + 1]
    raise AssertionError(signature)

methods = '\n'.join(block(SERVICE, signature) for signature in [
    'public List<MediaPlayerPanel.Track> tracks()', 'public int queueIndex()',
    'public MediaPlayerPanel.Track currentTrack()', 'public long position()',
    'public void setQueue(', 'public void play(int selected)', 'public void toggle()',
    'public void play()', 'public void pause()', 'public void seekTo(', 'public void seekBy(',
    'public void previous()', 'public void next()', 'private void startTrack(',
    'private boolean current(', 'private void startPreparedPlayer()', 'private void onFocus(',
    'private void applyVolume()', 'private void fail(', 'private void releasePlayer()'])
pause = block(PANEL, 'public void onPause()')
source = r'''package com.nokia.ultra;
import java.util.*;import java.io.*;import com.nokia.ultra.MediaPlayerPanel.State;
class MediaPlayerPanel { enum State{IDLE,LOADING,PAUSED,PLAYING,BUFFERING,COMPLETED,ERROR} static class Track{String key,title;Uri uri;boolean video;Track(String k,boolean v){key=title=k;video=v;}boolean isVideo(){return video;}} }
class Uri {static Uri fromFile(File f){return new Uri();}static Uri parse(String s){return new Uri();}}
class PowerManager{static final int PARTIAL_WAKE_LOCK=1;}
class AudioManager{static final int AUDIOFOCUS_GAIN=1,AUDIOFOCUS_LOSS=-1,AUDIOFOCUS_LOSS_TRANSIENT=-2,AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK=-3;}
class Handler{void removeCallbacks(Runnable r){}}
class MediaPlayer {
 interface Prepared{void call(MediaPlayer p);}interface Completion{void call(MediaPlayer p);}interface Error{boolean call(MediaPlayer p,int w,int e);}interface Info{boolean call(MediaPlayer p,int w,int e);}
 static final int MEDIA_INFO_BUFFERING_START=1,MEDIA_INFO_BUFFERING_END=2;boolean playing,released,wake;int position,starts;float gain=1;Prepared prepared;Completion completed;Error error;Info info;
 void setWakeMode(Object c,int m){wake=true;}void setAudioAttributes(Object a){}void setDataSource(Object c,Uri u){}void setOnPreparedListener(Prepared p){prepared=p;}void setOnCompletionListener(Completion p){completed=p;}void setOnErrorListener(Error p){error=p;}void setOnInfoListener(Info p){info=p;}void prepareAsync(){}void ready(){prepared.call(this);}void complete(){playing=false;completed.call(this);}int getDuration(){return 10000;}int getCurrentPosition(){return position;}void seekTo(int p){position=p;}void start(){starts++;playing=true;}void pause(){playing=false;}void setVolume(float a,float b){gain=a;}void release(){released=true;playing=false;}
}
public class MusicServiceBoundaryTest {
 final ArrayList<MediaPlayerPanel.Track> queue=new ArrayList<>();final Random random=new Random(7);final Handler main=new Handler();final Runnable expirePaused=()->{};
 MediaPlayer player;int index=-1,generation;long duration=-1;boolean prepared,wantedPlaying,pausedForFocus,ducked,muted,focusHeld,foreground,focusGranted=true;float volume=1;String error="";int publications,lifetimes;PlaybackPolicy.Mode mode=PlaybackPolicy.Mode.LIST_LOOP;MediaPlayerPanel.State state=MediaPlayerPanel.State.IDLE;
 Object getApplicationContext(){return this;}Object attributes(){return this;}boolean startLifetime(){foreground=true;lifetimes++;return true;}boolean requestFocus(){check(foreground,"foreground before target35 focus");return focusHeld=focusGranted;}void abandonFocus(){focusHeld=false;ducked=false;applyVolume();}void publish(){publications++;}void stopPlayback(){wantedPlaying=false;releasePlayer();queue.clear();index=-1;state=MediaPlayerPanel.State.IDLE;abandonFocus();foreground=false;}
 __METHODS__
 static int checks;static void check(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}static MediaPlayerPanel.Track song(String s){return new MediaPlayerPanel.Track(s,false);}
 static void testPlayback(){
  MusicServiceBoundaryTest s=new MusicServiceBoundaryTest();ArrayList<MediaPlayerPanel.Track> input=new ArrayList<>(Arrays.asList(song("a"),new MediaPlayerPanel.Track("video",true),song("b")));
  s.setQueue(input,0,true);input.clear();check(s.tracks().size()==2,"service owns copied music-only queue");check(s.player.wake&&s.foreground,"real player wake mode and foreground before prepare");MediaPlayer first=s.player;MediaPlayer.Prepared stale=first.prepared;first.ready();check(first.playing&&s.focusHeld,"prepared audio starts with focus");
  s.seekBy(6000);check(s.position()==6000,"service seek");s.seekBy(20000);check(s.position()==10000,"seek clamps");first.complete();check(first.released&&s.index==1,"completion advances without Activity");s.player.ready();check(s.player.playing,"next track plays");stale.call(first);check(s.player!=first&&s.index==1,"late prepared callback ignored");
  s.pause();check(!s.player.playing&&!s.focusHeld&&!s.wantedPlaying,"user/noisy pause releases focus");s.play();check(s.player.playing,"resume same player");s.onFocus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK);check(s.player.gain==0.25f,"duck volume");s.onFocus(AudioManager.AUDIOFOCUS_GAIN);check(s.player.gain==1,"gain restores volume");s.onFocus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);check(!s.player.playing&&s.wantedPlaying,"transient focus pauses retaining intent");s.onFocus(AudioManager.AUDIOFOCUS_GAIN);check(s.player.playing,"focus gain resumes");s.onFocus(AudioManager.AUDIOFOCUS_LOSS);check(!s.wantedPlaying&&!s.player.playing,"permanent loss never auto resumes");s.onFocus(AudioManager.AUDIOFOCUS_GAIN);check(!s.player.playing,"gain after permanent loss stays paused");
  s.setQueue(Arrays.asList(song("c")),0,true);s.onFocus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);s.player.ready();check(!s.player.playing,"prepare during focus interruption cannot start");s.onFocus(AudioManager.AUDIOFOCUS_GAIN);check(s.player.playing,"prepared player starts only after focus gain");
  s.mode=PlaybackPolicy.Mode.SEQUENTIAL;s.player.complete();check(s.state==MediaPlayerPanel.State.COMPLETED&&!s.wantedPlaying,"sequential completion stops");s.play();check(s.player.playing&&s.position()==0,"completed replay starts from zero");
  s.pause();s.focusGranted=false;s.play();check(!s.player.playing&&s.state==MediaPlayerPanel.State.PAUSED,"focus denial does not play");s.stopPlayback();check(s.queue.isEmpty()&&s.player==null&&!s.foreground,"explicit stop tears down real engine");
 }
 static class HostPanel {
  boolean destroyed,resumed=true,resumeAfterLifecycle,wantedPlaying=true,video;int cancels,abandoned;Handler main=new Handler();Runnable ticker=()->{};MediaPlayer player=new MediaPlayer();MusicObserver musicService=new MusicObserver();Object musicListener=new Object();MediaPlayerPanel.State state;
  void hideVideoRestoreControl(){}boolean isVideoMode(){return video;}void cancelHeldSeek(){cancels++;}boolean isPlaying(MediaPlayer p){return p.playing;}void setState(MediaPlayerPanel.State s){state=s;}void abandonAudioFocus(){abandoned++;}
  __PAUSE__
 }
 static class MusicObserver{int removals;void removeListener(Object o){removals++;}}
 public static void main(String[] args){testPlayback();HostPanel p=new HostPanel();p.player.playing=true;p.onPause();check(p.player.playing&&p.abandoned==0&&p.musicService.removals==1,"HOME detaches music UI without pausing");p=new HostPanel();p.video=true;p.player.playing=true;p.onPause();check(!p.player.playing&&p.abandoned==1&&p.resumeAfterLifecycle,"video pauses on HOME");System.out.println("music background production boundaries: "+checks+" checks passed");}
}
'''.replace('__METHODS__', methods).replace('__PAUSE__', pause)
with tempfile.TemporaryDirectory(prefix='nokia-music-service-') as tmp:
    base = Path(tmp) / 'com/nokia/ultra'
    base.mkdir(parents=True)
    (base / 'MusicServiceBoundaryTest.java').write_text(source)
    (base / 'PlaybackPolicy.java').write_text((ROOT / 'app/src/main/java/com/nokia/ultra/PlaybackPolicy.java').read_text())
    jdk = Path(os.environ.get('NOKIA_TEST_JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
    javac = str(jdk / 'bin/javac') if (jdk / 'bin/javac').exists() else 'javac'
    java = str(jdk / 'bin/java') if (jdk / 'bin/java').exists() else 'java'
    subprocess.run([javac, '-d', tmp, *map(str, base.glob('*.java'))], check=True)
    subprocess.run([java, '-cp', tmp, 'com.nokia.ultra.MusicServiceBoundaryTest'], check=True)
