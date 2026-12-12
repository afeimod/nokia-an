#!/usr/bin/env python3
"""Execute production PortableGameView tick/stop/fail against queued host boundaries.

Android handlers, presentation/audio sinks and core cleanup are deterministic test
boundaries. The terminal dispatch and rescheduling logic is extracted verbatim;
this is not an Android thread, GPU or native-runtime test.
"""
from pathlib import Path
import os
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'app/src/main/java/com/nokia/ultra/PortableGameView.java'


def block(text, signature):
    masked = re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'',
                    lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), text)
    starts = [m.start() for m in re.finditer(re.escape(signature), masked)]
    if len(starts) != 1:
        raise AssertionError(f'Expected one production declaration: {signature}; found {len(starts)}')
    start = starts[0]
    opening = masked.index('{', start)
    depth = 0
    for end in range(opening, len(masked)):
        depth += (masked[end] == '{') - (masked[end] == '}')
        if depth == 0:
            return text[start:end + 1]
    raise AssertionError(f'Unclosed production declaration: {signature}')


text = SOURCE.read_text()
methods = '\n'.join(block(text, signature) for signature in (
    'private final Runnable tick = new Runnable()',
    'public void stop()',
    'private void fail(Throwable failure)',
))
# An anonymous-class field needs its declaration terminator, unlike methods.
methods = methods.replace('  private void marker()', '  private void marker()')
tick_end = methods.index('\npublic void stop()')
methods = methods[:tick_end] + ';' + methods[tick_end:]
java = r'''package com.nokia.ultra;
import java.util.*;
import java.util.concurrent.atomic.*;
public final class PortableExitHarness {
  static int checks, contracts;
  static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
  static void contract(String name,Runnable test){test.run();contracts++;System.out.println("PASS "+name);}
  static final class SystemClock {static long now;static long uptimeMillis(){return now++;}}
  static final class Handler {
    final Deque<Runnable> queue=new ArrayDeque<>();
    boolean post(Runnable r){queue.addLast(r);return true;}
    boolean postDelayed(Runnable r,long delay){return post(r);}
    boolean postAtTime(Runnable r,long at){return post(r);}
    void removeCallbacks(Runnable r){queue.removeIf(task->task==r);}
    int count(Runnable r){return (int)queue.stream().filter(task->task==r).count();}
    void drain(){int count=0;while(!queue.isEmpty()){if(++count>32)throw new AssertionError("Unexpected rescheduling loop");queue.removeFirst().run();}}
  }
  static final class ThreadBoundary {int quits;void quitSafely(){quits++;}}
  static final class Bitmap {
    enum Config {ARGB_8888}
    static Bitmap createBitmap(int w,int h,Config config){return new Bitmap();}
    int getWidth(){return 240;}int getHeight(){return 320;}void recycle(){}
  }
  static final class Canvas {Canvas(Bitmap bitmap){}void drawBitmap(Bitmap source,int x,int y,Object paint){}}
  static final class RenderSession {int disposes;void dispose(){disposes++;}}
  static final class Engine {
    int steps,inputs,frames,audios,exitQueries;boolean exit,error,reference;
    void input(int bits){inputs++;}
    void step(){steps++;if(error)throw new IllegalStateException("InvalidMemoryAccess(1234)");}
    boolean exitedByTitle(){exitQueries++;return exit;}
    int audio(short[] samples){audios++;return 0;}int sampleRate(){return 44100;}
    double refreshRate(){return 50;}Bitmap frame(){frames++;return null;}
    boolean referenceScheduler(){return reference;}int sleepHintMs(){return -1;}
  }
  final class Listener {
    int finishes,errors;String lastError="";
    void finished(){finishes++;stop();} // Pages stops the view again on its main callback.
    void error(String message){errors++;lastError=message;stop();}
  }
  final Engine engine=new Engine();final Listener listener=new Listener();
  final Handler main=new Handler(),emulation=new Handler(),renderer=new Handler();
  final Handler nativeAudioHandler;
  final ThreadBoundary thread=new ThreadBoundary(),rendererThread=new ThreadBoundary();
  final AtomicBoolean stopRequested=new AtomicBoolean(),inputChanged=new AtomicBoolean();
  final AtomicInteger buttons=new AtomicInteger(4);
  final Object mailbox=new Object();final short[] pcm=new short[32];
  final RenderSession initialSession=new RenderSession();RenderSession current=initialSession;
  Bitmap picture;Canvas pictureCanvas;long generation;double deadline,hz=50;
  boolean loaded=true,stopped,paused,sound=true,nativeAudioStopped;
  int speed=1,buttonReleases,cleanups,audioPumpStops,renders;
  Object audio;
  final Runnable nativeAudioPump=()->{audioPumpStops++;cleanup();};
  PortableExitHarness(boolean nativeAudio){nativeAudioHandler=nativeAudio?new Handler():null;}
  void releaseButtons(){buttonReleases++;buttons.set(0);}
  void cleanup(){cleanups++;loaded=false;}
  void updateAudio(int rate){}void writeAudio(int frames){}void requestRender(){renders++;}
  /*METHODS*/
  void drainTerminalQueues(){main.drain();renderer.drain();if(nativeAudioHandler!=null)nativeAudioHandler.drain();emulation.drain();main.drain();}
  public static void main(String[] args){
    contract("title exit finishes once and cancels queued ticks on both audio routes",()->{
      for(boolean dedicated:new boolean[]{false,true}){
        PortableExitHarness h=new PortableExitHarness(dedicated);h.engine.exit=true;h.speed=4;
        h.emulation.post(h.tick);h.emulation.postDelayed(h.tick,10);h.tick.run();
        check(h.stopped&&h.stopRequested.get(),"exit stops synchronously before UI callback");
        check(h.listener.finishes==0&&h.listener.errors==0,"callbacks remain on main queue");
        check(h.engine.steps==1&&h.engine.exitQueries==1,"exit cuts remaining speed iterations");
        check(h.engine.frames==0&&h.engine.audios==0&&h.renders==0,"no render or audio work after terminal step");
        check(h.emulation.count(h.tick)==0,"already queued ticks removed");
        check(h.buttonReleases==1&&h.buttons.get()==0,"held body keys released once");
        for(int n=0;n<3;n++)h.tick.run();
        check(h.engine.steps==1&&h.engine.inputs==1,"stale runnable cannot execute stopped guest");
        h.drainTerminalQueues();h.tick.run();h.stop();h.drainTerminalQueues();
        check(h.listener.finishes==1&&h.listener.errors==0,"normal completion only reports finished once");
        check(h.cleanups==1&&h.buttonReleases==1,"callback stop does not repeat cleanup or releases");
        check(h.initialSession.disposes==1&&h.rendererThread.quits==1,"renderer shutdown queued once");
        check(dedicated?h.nativeAudioStopped&&h.audioPumpStops==1:h.thread.quits==1,"owner shutdown matches audio route");
      }
    });
    contract("real guest failure remains error and never reaches finished",()->{
      PortableExitHarness h=new PortableExitHarness(true);h.engine.error=true;h.engine.exit=true;
      h.emulation.post(h.tick);h.tick.run();h.drainTerminalQueues();
      check(h.listener.errors==1&&h.listener.finishes==0,"step failure takes error path even if exit flag is stale");
      check(h.listener.lastError.equals("InvalidMemoryAccess(1234)"),"actual native error message retained");
      check(h.engine.exitQueries==0,"failed step is not relabelled as title exit");
      check(h.engine.steps==1&&h.cleanups==1&&h.emulation.count(h.tick)==0,"fault stops and cleans without tick reschedule");
      h.tick.run();h.drainTerminalQueues();
      check(h.engine.steps==1&&h.listener.errors==1&&h.listener.finishes==0,"stale fault tick cannot notify or run again");
    });
    contract("healthy reference tick reschedules and unloaded or paused guest does not step",()->{
      PortableExitHarness h=new PortableExitHarness(true);h.engine.reference=true;h.tick.run();
      check(!h.stopped&&h.engine.steps==1&&h.emulation.count(h.tick)==1,"healthy reference tick continues scheduling");
      check(h.listener.errors==0&&h.listener.finishes==0&&h.engine.frames==1,"healthy guest has no terminal callback");
      h.stop();h.drainTerminalQueues();h.tick.run();check(h.engine.steps==1,"explicit stop blocks queued or direct ticks");
      PortableExitHarness unloaded=new PortableExitHarness(false);unloaded.loaded=false;unloaded.tick.run();
      check(unloaded.engine.steps==0&&unloaded.main.queue.isEmpty()&&unloaded.emulation.queue.isEmpty(),"unloaded view is inert");
      PortableExitHarness paused=new PortableExitHarness(false);paused.paused=true;paused.tick.run();
      check(paused.engine.steps==0&&paused.emulation.count(paused.tick)==1,"paused view waits without stepping");
      paused.stop();paused.drainTerminalQueues();
    });
    System.out.println("Portable guest exit: "+checks+" checks across "+contracts+" production tick/stop/fail contracts passed");
  }
}'''.replace('/*METHODS*/', methods)
sources = {
    'com/nokia/ultra/PortableExitHarness.java': java,
    'com/nokia/ultra/wie/WieTickPolicy.java': (ROOT / 'modules/wie-core/src/main/java/com/nokia/ultra/wie/WieTickPolicy.java').read_text(),
    'com/nokia/ultra/wie/WieSpeedPolicy.java': (ROOT / 'modules/wie-core/src/main/java/com/nokia/ultra/wie/WieSpeedPolicy.java').read_text(),
}
java_home = os.environ.get('NOKIA_TEST_JAVA_HOME') or os.environ.get('JAVA_HOME')
if not java_home:
    installed = Path('/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64')
    if installed.exists():
        java_home = str(installed)
javac = str(Path(java_home) / 'bin/javac') if java_home else shutil.which('javac')
java_runtime = str(Path(java_home) / 'bin/java') if java_home else shutil.which('java')
if not javac or not java_runtime:
    raise SystemExit('A JDK is required')
with tempfile.TemporaryDirectory(prefix='portable-guest-exit-') as temporary:
    root = Path(temporary)
    for relative, content in sources.items():
        path = root / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)
    subprocess.run([javac, '-encoding', 'UTF-8', '-d', str(root / 'classes'),
                    *[str(root / relative) for relative in sources]], check=True)
    subprocess.run([java_runtime, '-cp', str(root / 'classes'), 'com.nokia.ultra.PortableExitHarness'], check=True, timeout=15)
