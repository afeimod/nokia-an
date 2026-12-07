#!/usr/bin/env python3
"""Exercise real MMAPI routing/player state with deterministic Android/native fakes.

This checks selection, bytes, resource ownership, volume and failure recovery. It
cannot establish codec support, audio focus/routing or audible output on Android.
An optional --source-override directory supplies pinned upstream Java files for
running the same regressions against the unmodified baseline.
"""
from pathlib import Path
import argparse
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument('--source-override', type=Path)
parser.add_argument('--android-api', type=Path, help='Compile production classes against android.jar instead of running host tests')
args = parser.parse_args()
stubs = {
    'androidx/annotation/Keep.java': 'package androidx.annotation; public @interface Keep {}',
    'android/os/Looper.java': 'package android.os;public class Looper {static final Looper MAIN=new Looper();static final Thread UI=Thread.currentThread();public static Looper getMainLooper(){return MAIN;}public static Looper myLooper(){return Thread.currentThread()==UI?MAIN:null;}}',
    'ru/playsoftware/j2meloader/R.java': 'package ru.playsoftware.j2meloader;public class R {public static class string {public static final int jlmod_msg_immediate_mode_disabled=1;}}',
    'android/Manifest.java': '''package android; public class Manifest {public static class permission {public static final String RECORD_AUDIO="record";}}''',
    'android/util/Log.java': '''package android.util; public class Log {public static int d(String t,String m){return 0;} public static int i(String t,String m){return 0;} public static int w(String t,String m){return 0;} public static int w(String t,String m,Throwable e){return 0;} public static int e(String t,String m){return 0;} public static int e(String t,String m,Throwable e){return 0;}}''',
    'android/webkit/MimeTypeMap.java': '''package android.webkit;
public class MimeTypeMap {private static final MimeTypeMap INSTANCE=new MimeTypeMap(); public static MimeTypeMap getSingleton(){return INSTANCE;}
public String getMimeTypeFromExtension(String e){return switch(e){case "mid","midi"->"audio/midi";case "wav"->"audio/x-wav";default->null;};}
public String getExtensionFromMimeType(String t){if(t==null)return null;return switch(t){case "audio/midi"->"mid";case "audio/wav","audio/x-wav"->"wav";default->null;};}}''',
    'android/media/MediaPlayer.java': '''package android.media;
import java.io.IOException;
public class MediaPlayer {
 public interface OnCompletionListener {void onCompletion(MediaPlayer p);}
 public static boolean failNextSource,failNextPrepare; public static MediaPlayer latest;
 public int nativeStarts,nativePrepares,nativeResets,nativeReleases,position; public float left=1,right=1; public boolean looping; public String nativePath;
 private int state; private OnCompletionListener completion;
 public MediaPlayer(){latest=this;}
 public void setOnCompletionListener(OnCompletionListener l){completion=l;}
 public void setDataSource(String p)throws IOException {if(state!=0)throw new IllegalStateException("not idle"); if(failNextSource){failNextSource=false;state=-1;throw new IOException("source failure");}nativePath=p;state=1;}
 public void prepare()throws IOException {if(state!=1)throw new IllegalStateException("not initialized");nativePrepares++;if(failNextPrepare){failNextPrepare=false;state=-1;throw new IOException("prepare failure");}state=2;}
 public void start(){if(state!=2&&state!=3&&state!=4&&state!=5)throw new IllegalStateException("not prepared");nativeStarts++;state=3;}
 public void pause(){if(state!=3)throw new IllegalStateException("not started");state=4;}
 public void reset(){if(state==6)throw new IllegalStateException("released");nativeResets++;state=0;position=0;}
 public void release(){nativeReleases++;state=6;}
 public void seekTo(int p){if(state<2||state>5)throw new IllegalStateException("not prepared");position=p;}
 public int getCurrentPosition(){if(state<2||state>5)throw new IllegalStateException("not prepared");return position;}
 public int getDuration(){return 1000;}
 public void setLooping(boolean b){looping=b;}
 public void setVolume(float l,float r){left=l;right=r;}
 public void complete(){state=5;position=1000;if(completion!=null)completion.onCompletion(this);}
}''',
    'javax/microedition/util/ContextHolder.java': '''package javax.microedition.util; import java.io.File; public class ContextHolder {public static class Host {public void toast(int n){}}public static Host getActivity(){return new Host();}public static File cache; public static File getCacheDir(){return cache;}public static boolean requestPermission(String p){return false;}}''',
    'javax/microedition/io/Connector.java': '''package javax.microedition.io; import java.io.*; public class Connector {public static InputStream next; public static InputStream openInputStream(String l)throws IOException {return next;}}''',
    'javax/microedition/media/InternalMetaData.java': '''package javax.microedition.media; import javax.microedition.media.control.MetaDataControl; import javax.microedition.media.protocol.DataSource; public class InternalMetaData implements MetaDataControl {public void updateMetaData(DataSource s){}public String[] getKeys(){return new String[0];}public String getKeyValue(String k){return null;}}''',
    'javax/microedition/media/InternalEqualizer.java': '''package javax.microedition.media; public class InternalEqualizer implements javax.microedition.amms.control.audioeffect.EqualizerControl {}''',
    'javax/microedition/amms/control/audioeffect/EqualizerControl.java': '''package javax.microedition.amms.control.audioeffect; public interface EqualizerControl extends javax.microedition.media.Control {}''',
    'javax/microedition/media/RecordPlayer.java': '''package javax.microedition.media; public class RecordPlayer extends BasePlayer {}''',
    'ru/woesss/j2me/mmapi/protocol/device/DeviceMetaData.java': '''package ru.woesss.j2me.mmapi.protocol.device; public class DeviceMetaData extends javax.microedition.media.InternalMetaData {}''',
    'ru/woesss/j2me/mmapi/control/MIDIControlImpl.java': '''package ru.woesss.j2me.mmapi.control; public class MIDIControlImpl implements javax.microedition.media.Control {public MIDIControlImpl(javax.microedition.media.Player p){}public MIDIControlImpl(javax.microedition.media.Player p,ru.woesss.j2me.mmapi.synth.Library l,long h){}}''',
    'ru/woesss/j2me/mmapi/synth/SynthPluginFactory.java': '''package ru.woesss.j2me.mmapi.synth;
import java.util.List; import ru.woesss.j2me.mmapi.Plugin; import javax.microedition.media.*; import javax.microedition.media.protocol.DataSource;
public class SynthPluginFactory {public static boolean acceptMidi;public static DataSource accepted;
public static class ProbePlayer extends BasePlayer {public void close(){accepted.disconnect();}}
public static void loadPlugins(List<Plugin> plugins){plugins.add(new Plugin(){public Player createPlayer(String l){return null;}public Player createPlayer(DataSource s){if(acceptMidi&&"audio/midi".equals(s.getContentType())){accepted=s;return new ProbePlayer();}return null;}});}}''',
    'kotlin/io/FilesKt.java': '''package kotlin.io; import java.io.File; import java.io.IOException; public class FilesKt {public static void writeBytes(File f,byte[] b)throws IOException {java.nio.file.Files.write(f.toPath(),b);}}''',
    'com/arthenica/mobileffmpeg/Config.java': '''package com.arthenica.mobileffmpeg; public class Config {public static final int RETURN_CODE_SUCCESS=0;}''',
    'com/arthenica/mobileffmpeg/FFmpeg.java': '''package com.arthenica.mobileffmpeg; public class FFmpeg {public static int execute(String s){throw new AssertionError("Host test must not claim a conversion");}}''',
    'com/arthenica/mobileffmpeg/FFprobe.java': '''package com.arthenica.mobileffmpeg; public class FFprobe {public static MediaInformation getMediaInformation(String p){return null;}}''',
    'com/arthenica/mobileffmpeg/MediaInformation.java': '''package com.arthenica.mobileffmpeg; public class MediaInformation {public java.util.List<StreamInformation> getStreams(){return java.util.List.of();}}''',
    'com/arthenica/mobileffmpeg/StreamInformation.java': '''package com.arthenica.mobileffmpeg; public class StreamInformation {public String getCodec(){return "";}}''',
}
production = [
    'javax/microedition/media/' + name + '.java' for name in (
        'Manager', 'Player', 'BasePlayer', 'MicroPlayer', 'AndroidPlayer', 'Control',
        'Controllable', 'TimeBase', 'MediaException', 'PlayerListener',
        'InternalDataSource', 'InternalSourceStream', 'RuntimeAudio')
]
production += ['javax/microedition/media/protocol/' + n + '.java' for n in ('DataSource', 'SourceStream', 'ContentDescriptor')]
production += ['javax/microedition/media/control/' + n + '.java' for n in ('MIDIControl', 'VolumeControl', 'ToneControl', 'MetaDataControl')]
production += ['javax/microedition/amms/control/PanControl.java', 'ru/woesss/j2me/mmapi/Plugin.java', 'ru/woesss/j2me/mmapi/FileCacheDataSource.java']
production += ['com/nokia/mid/sound/' + n + '.java' for n in ('Sound', 'SoundListener', 'ToneVerifier')]
production += [str(p.relative_to(root / 'src/java')) for p in sorted((root / 'src/java/javax/microedition/media/tone').glob('*.java'))]
production += ['javax/microedition/lcdui/event/' + n + '.java' for n in ('Event','EventQueue','RunnableEvent')]
production += ['javax/microedition/util/' + n + '.java' for n in ('LinkedList','LinkedEntry','ArrayStack')]
production += ['ru/woesss/j2me/mmapi/synth/Library.java', 'ru/woesss/j2me/mmapi/synth/SynthPlayer.java']
with tempfile.TemporaryDirectory(prefix='jlmod-audio-host-') as temp:
    output = Path(temp)
    sources = []
    for relative, text in stubs.items():
        if args.android_api and relative.startswith('android/'):
            continue
        source = output / relative
        source.parent.mkdir(parents=True, exist_ok=True)
        source.write_text(text)
        sources.append(str(source))
    for relative in production:
        source = root / 'src/java' / relative
        # Only the three changed classes are substituted for baseline comparisons.
        if args.source_override and Path(relative).name in ('Manager.java', 'MicroPlayer.java', 'AndroidPlayer.java'):
            source = args.source_override / relative
        sources.append(str(source))
    options = ['-encoding', 'UTF-8', '-d', str(output / 'classes')]
    if args.android_api:
        options += ['-classpath', str(args.android_api)]
    else:
        sources.append(str(root / 'tests/AudioCompatibilityHostTest.java'))
        sources.append(str(root / 'tests/RuntimeAudioExitHostTest.java'))
        sources.append(str(root / 'tests/SynthExitHostTest.java'))
    subprocess.run(['javac', *options, *sources], check=True)
    if args.android_api:
        print('Audio production classes: compile against Android API passed (non-Android helpers are host fakes)')
    else:
        subprocess.run(['java', '-cp', str(output / 'classes'), 'javax.microedition.media.AudioCompatibilityHostTest', str(output / 'cache')], check=True)

        subprocess.run(['java', '-cp', str(output / 'classes'), 'javax.microedition.media.RuntimeAudioExitHostTest', str(output / 'exit-cache')], check=True, timeout=30)
        subprocess.run(['java', '-cp', str(output / 'classes'), 'ru.woesss.j2me.mmapi.synth.SynthExitHostTest', str(output / 'synth-cache')], check=True, timeout=15)
