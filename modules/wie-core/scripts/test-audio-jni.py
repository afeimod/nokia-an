#!/usr/bin/env python3
"""Exercise real WIE/MIDI JNI audio through production Java, without an Android device."""
from pathlib import Path
import argparse
import hashlib
import io
import math
import os
import shutil
import struct
import subprocess
import tempfile
import wave
import zipfile

MODULE = Path(__file__).resolve().parents[1]
ROOT = MODULE.parents[1]

STUBS = {
    'android/graphics/Color.java': 'package android.graphics; public class Color { public static int rgb(int r,int g,int b){return 0xff000000|(r<<16)|(g<<8)|b;} }',
    'android/os/Build.java': 'package android.os; public class Build {public static final String MODEL="real-jni-audio-test";}',
    'javax/microedition/midlet/MIDlet.java': 'package javax.microedition.midlet; public abstract class MIDlet {protected abstract void startApp();protected abstract void pauseApp();protected abstract void destroyApp(boolean forced);}',
    'javax/microedition/media/Player.java': 'package javax.microedition.media; public interface Player {void start();void setLoopCount(int loops);}',
    'javax/microedition/media/Manager.java': 'package javax.microedition.media; import java.io.InputStream;public class Manager {public static Player createPlayer(InputStream in,String type){return null;}}',
}
MIDLET = '''import javax.microedition.midlet.MIDlet;import javax.microedition.media.*;
public class AudioFixture extends MIDlet {Player player;
protected void startApp(){player=Manager.createPlayer(getClass().getResourceAsStream("/clip"),"%s");player.setLoopCount(-1);player.start();}
protected void pauseApp(){}protected void destroyApp(boolean forced){} }'''
PROBE = '''package com.nokia.ultra.wie;
import com.jjongjjongs.minimobile.*;
public class AudioJniProbe {
static void require(boolean test,String message){if(!test)throw new AssertionError(message);}
static int nonzero(byte[] b,int offset){int count=0;for(int j=offset;j+1<b.length;j+=2)if(((b[j]&255)|(b[j+1]<<8))!=0)count++;return count;}
public static void main(String[] args)throws Exception{
MidiSynthBridge.reset();require(MidiSynthBridge.nativeAvailable(),"actual MIDI synthesizer unavailable");
MidiSynthBridge.handle(new byte[]{2,0,60,100});ReferenceAudio packets=new ReferenceAudio();
int midiNonzero=0;for(int i=0;i<8;i++){byte[]packet=MidiSynthBridge.render(20);require(packet!=null&&packet.length==3538,"MIDI duration/header ABI mismatch");midiNonzero+=nonzero(packet,10);packets.accept(packet,null,null);}
short[] packetPcm=new short[14112];packets.read(packetPcm,7056);int decoded=0;for(short s:packetPcm)if(s!=0)decoded++;require(decoded>0&&midiNonzero==decoded,"real MIDI PCM lost in ReferenceAudio");MidiSynthBridge.reset();
System.out.println("PASS MIDI JNI: "+midiNonzero+" nonzero samples decoded through ReferenceAudio");
for(int n=1;n<args.length;n++){
require(WieNative.load(args[n],args[0]+"/game-"+n,240,320),"load failed: "+WieNative.lastError());
int direct=0,adapted=0;long end=System.nanoTime()+5000000000L;short[] samples=new short[2048];
try{while(System.nanoTime()<end&&(direct==0||adapted==0)){WieNative.tick();require(WieNative.lastError().isEmpty(),"guest error: "+WieNative.lastError());
byte[] raw=NativeBridge.nativeRenderAudio(1024);if(raw!=null)direct+=nonzero(raw,0);
int frames=WieNative.readAudio(samples);for(int i=0;i<frames*2;i++)if(samples[i]!=0)adapted++;
if(direct==0||adapted==0)Thread.sleep(2);}
require(direct>0&&adapted>0,"SILENT: direct="+direct+" Java="+adapted+" fixture="+args[n]);
System.out.println("PASS actual guest JNI "+args[n]+": native nonzero="+direct+", production WieNative nonzero="+adapted);
}finally{WieNative.close();}}
}}
'''

PACKAGE_PROBE = '''package com.nokia.ultra.wie;
public class PackageAudioProbe {
public static void main(String[]args)throws Exception{
if(!WieNative.load(args[0],args[1],240,320))throw new AssertionError(WieNative.lastError());
long begin=System.nanoTime(),nextAudio=begin;long samples=0,nonzero=0;int peak=0,event=0;
int[][] keys={{4000,4,1},{4160,4,0},{6000,4,1},{6160,4,0},{8000,1,1},{8160,1,0},{10000,4,1},{10160,4,0},{12000,3,1},{12160,3,0},{15000,7,1},{15160,7,0}};
short[]pcm=new short[512];
try{while((System.nanoTime()-begin)/1000000<22000&&WieNative.isRunning()){
long now=System.nanoTime(),ms=(now-begin)/1000000;
while(event<keys.length&&ms>=keys[event][0]){WieNative.key(keys[event][1],keys[event][2]!=0);event++;}
WieNative.tick();if(!WieNative.lastError().isEmpty())throw new AssertionError(WieNative.lastError());
while(System.nanoTime()>=nextAudio){WieNative.pumpMidi();int frames=WieNative.readAudio(pcm);samples+=frames*2;
for(int i=0;i<frames*2;i++){if(pcm[i]!=0)nonzero++;peak=Math.max(peak,Math.abs((int)pcm[i]));}nextAudio+=256L*1000000000L/44100;}
int hint=WieNative.sleepHintMs();if(hint>0)Thread.sleep(Math.min(10,hint));}
System.out.println("Actual Tales full package via production WieNative: samples="+samples+" nonzero="+nonzero+" peak="+peak+" running="+WieNative.isRunning());
if(nonzero==0)throw new AssertionError("actual package Java PCM remained silent");
}finally{WieNative.close();}
}}
'''


def run(args, **kwargs):
    subprocess.run([str(a) for a in args], check=True, **kwargs)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', type=Path, default=MODULE / 'build/wipi-source')
    parser.add_argument('--native-dir', type=Path)
    parser.add_argument('--game', type=Path, help='Optional ZIP to select a real MMMD clip from')
    parser.add_argument('--play-package', action='store_true', help='Navigate Tales own sound menu and pull production Java PCM')
    parser.add_argument('--without-midi', action='store_true', help='Verify current-core PCM also works without the optional MIDI JNI library')
    args = parser.parse_args()
    native = (args.native_dir or args.source / 'target/release').resolve()
    for library in ['libwie_android.so', 'libwie_midi.so']:
        assert (native / library).is_file(), f'Build host {library} first'
    with tempfile.TemporaryDirectory(prefix='wie-real-audio-') as tmp:
        work = Path(tmp); source = work / 'src'; classes = work / 'classes'; source.mkdir()
        for relative, content in STUBS.items():
            path=source/relative;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(content)
        clips=[]
        output=io.BytesIO()
        with wave.open(output,'wb') as wav:
            wav.setnchannels(1);wav.setsampwidth(2);wav.setframerate(22050)
            wav.writeframes(b''.join(struct.pack('<h',round(math.sin(i*2*math.pi*440/22050)*12000)) for i in range(44100)))
        clips.append(('generated-wave','audio/x-wav',output.getvalue()))
        if args.game:
            def read_mmf(archive):
                for info in archive.infolist():
                    if info.is_dir():continue
                    data=archive.read(info)
                    if data.startswith(b'MMMD'):return info.filename,data
                    if zipfile.is_zipfile(io.BytesIO(data)):
                        nested=read_mmf(zipfile.ZipFile(io.BytesIO(data)))
                        if nested:return nested
            name,data=read_mmf(zipfile.ZipFile(args.game))
            print(f'Real game clip {name}: {len(data)} bytes SHA256 {hashlib.sha256(data).hexdigest()}')
            clips.append(('real-game-smaf','application/vnd.smaf',data))
        fixtures=[]
        for name,kind,data in clips:
            midlet=source/'AudioFixture.java';midlet.write_text(MIDLET % kind)
            run(['javac','--release','8','-d',classes,*[source/p for p in STUBS if p.startswith('javax/')],midlet])
            fixture=work/(name+'.jar')
            with zipfile.ZipFile(fixture,'w') as jar:
                jar.writestr('META-INF/MANIFEST.MF','Manifest-Version: 1.0\nMIDlet-Name: AudioFixture\nMIDlet-1: AudioFixture,,AudioFixture\n\n')
                jar.write(classes/'AudioFixture.class','AudioFixture.class');jar.writestr('clip',data)
            fixtures.append(fixture)
        probe=source/'com/nokia/ultra/wie/AudioJniProbe.java';probe.parent.mkdir(parents=True,exist_ok=True);probe.write_text(PROBE)
        production=MODULE/'src/main/java'
        run(['javac','-d',classes,source/'android/graphics/Color.java',source/'android/os/Build.java',
             *[production/'com/jjongjjongs/minimobile'/name for name in ['NativeBridge.java','MidiSynthBridge.java']],
             *[production/'com/nokia/ultra/wie'/name for name in ['WieNative.java','WieSpeedPolicy.java','ReferenceAudio.java']],probe])
        env=dict(os.environ,RUST_LOG='error')
        run(['java','-Djava.library.path='+str(native),'-cp',classes,'com.nokia.ultra.wie.AudioJniProbe',work/'data',*fixtures],env=env)


if __name__=='__main__':main()
