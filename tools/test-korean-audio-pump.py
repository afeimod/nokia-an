#!/usr/bin/env python3
"""Run the production dedicated-audio pump with real MIDI JNI PCM and a finite track."""
from pathlib import Path
import argparse
import re
import subprocess
import tempfile

ROOT=Path(__file__).resolve().parents[1]
MODULE=ROOT/'modules/wie-core'


def block(text,signature):
    clean=re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'',lambda m:' '*(len(m[0])),text)
    start=clean.index(signature);opening=clean.index('{',start);depth=0
    for end in range(opening,len(clean)):
        depth+=(clean[end]=='{')-(clean[end]=='}')
        if depth==0:return text[start:end+1]
    raise AssertionError(signature)


HOST=r'''package com.nokia.ultra;
import java.util.*;import java.util.concurrent.atomic.AtomicBoolean;
import com.jjongjjongs.minimobile.MidiSynthBridge;
public class PortableGameView {
interface Engine {int audio(short[] pcm);int sampleRate();void pumpMidi();}
static final class SystemClock {static long uptimeMillis(){return System.currentTimeMillis();}}
static final class Handler {List<Runnable> pending=new ArrayList<>();void post(Runnable r){pending.add(r);}void postDelayed(Runnable r,int ms){pending.add(r);}}
static final class ThreadOwner {void quitSafely(){}}
static final class AudioTrack {
static final int PLAYSTATE_STOPPED=1,PLAYSTATE_PAUSED=2,PLAYSTATE_PLAYING=3,WRITE_BLOCKING=0;
int state=PLAYSTATE_STOPPED,capacity=2646,queued,plays,nonzero;boolean released;
int getPlayState(){return state;}void pause(){state=PLAYSTATE_PAUSED;}void play(){plays++;state=PLAYSTATE_PLAYING;}
void setStereoVolume(float a,float b){}int write(short[]pcm,int offset,int size,int mode){
 if(state!=PLAYSTATE_PLAYING&&queued+size/2>capacity)throw new AssertionError("write blocked forever on a full paused AudioTrack before play");
 for(int n=offset;n<offset+size;n++)if(pcm[n]!=0)nonzero++;
 queued=state==PLAYSTATE_PLAYING?Math.min(capacity,queued+size/2)-Math.min(256,queued):queued+size/2;return size;}
}
static final class RealEngine implements Engine {
public void pumpMidi(){}public int sampleRate(){return 44100;}
public int audio(short[]pcm){byte[]b=MidiSynthBridge.render(20);if(b==null)return 0;int samples=Math.min(pcm.length,(b.length-10)/2);
 for(int i=0;i<samples;i++)pcm[i]=(short)((b[10+i*2]&255)|(b[11+i*2]<<8));return samples/2;}
}
Engine engine=new RealEngine();short[]nativePcm=new short[512];boolean nativeAudioStopped,stopped,nativeAudioPaused,sound=true,nativeAudioMuted;
AudioTrack nativeAudioTrack;int nativeAudioRate,nativeAudioFramesQueued;long lastMidiPumpMs;
Handler nativeAudioHandler=new Handler(),emulation=new Handler();ThreadOwner nativeAudioThread=new ThreadOwner(),thread=new ThreadOwner();AtomicBoolean nativeAudioShutdownNotified=new AtomicBoolean();
void releaseNativeAudioTrack(){if(nativeAudioTrack!=null)nativeAudioTrack.released=true;nativeAudioTrack=null;nativeAudioFramesQueued=nativeAudioRate=0;}
void openNativeAudioTrack(int rate){releaseNativeAudioTrack();nativeAudioTrack=new AudioTrack();nativeAudioRate=rate;}
void cleanup(){}
/*PUMP*/;
static void require(boolean b,String s){if(!b)throw new AssertionError(s);}
public static void main(String[]args){
MidiSynthBridge.reset();MidiSynthBridge.handle(new byte[]{2,0,60,100});
PortableGameView h=new PortableGameView();for(int i=0;i<7;i++)h.nativeAudioPump.run();
AudioTrack t=h.nativeAudioTrack;require(t.state==AudioTrack.PLAYSTATE_PLAYING&&t.nonzero>0,"initial track must start with real nonzero JNI PCM");
t.queued=t.capacity;h.nativeAudioPaused=true;h.nativeAudioPump.run();require(t.state==AudioTrack.PLAYSTATE_PAUSED,"pause not applied");
h.nativeAudioPaused=false;h.nativeAudioPump.run();require(t.state==AudioTrack.PLAYSTATE_PLAYING&&t.plays>=2,"resume must restart consumer before blocking write");
int count=t.nonzero;h.nativeAudioPump.run();require(t.nonzero>count,"resumed output must contain actual nonzero PCM");
h.nativeAudioStopped=true;h.nativeAudioPump.run();require(t.released,"stop must release the track");MidiSynthBridge.reset();
System.out.println("PASS production audio pump: startup, full-buffer pause/resume, continued nonzero JNI PCM, owner-thread release");
}
}
'''


def main():
 p=argparse.ArgumentParser(description=__doc__);p.add_argument('--native-dir',type=Path,default=MODULE/'build/wipi-source/target/release');a=p.parse_args()
 source=(ROOT/'app/src/main/java/com/nokia/ultra/PortableGameView.java').read_text()
 pump=block(source,'private final Runnable nativeAudioPump = new Runnable()')
 with tempfile.TemporaryDirectory(prefix='wie-pump-jni-') as d:
  d=Path(d);target=d/'com/nokia/ultra/PortableGameView.java';target.parent.mkdir(parents=True);target.write_text(HOST.replace('/*PUMP*/',pump))
  log=d/'android/util/Log.java';log.parent.mkdir(parents=True);log.write_text('package android.util;public class Log{public static void e(String tag,String text,Throwable cause){throw new AssertionError(text,cause);}}')
  subprocess.run(['javac','-d',str(d),str(target),str(log),str(ROOT/'app/src/main/java/com/nokia/ultra/PortableAudioPumpPolicy.java'),str(ROOT/'app/src/main/java/com/nokia/ultra/PortableAudioWritePolicy.java'),str(MODULE/'src/main/java/com/jjongjjongs/minimobile/MidiSynthBridge.java')],check=True)
  subprocess.run(['java','-Djava.library.path='+str(a.native_dir.resolve()),'-cp',str(d),'com.nokia.ultra.PortableGameView'],check=True)


if __name__=='__main__':main()
