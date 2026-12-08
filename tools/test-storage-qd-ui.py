#!/usr/bin/env python3
"""Run verbatim Main storage callbacks/QD probes with deterministic UI and worker queues.

Android lifecycle dispatch, Settings activities and JNI are boundary doubles. Production
PhoneStorage and InstalledCatalogLoadPolicy are compiled; no Android/device rendering claim.
"""
from pathlib import Path
import hashlib
import os
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / 'app/src/main/java/com/nokia/ultra'
SOURCE = (SRC / 'MainActivity.java').read_text()


def block(signature):
    masked = re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'',
                    lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), SOURCE)
    assert masked.count(signature) == 1, 'Unique production block required: ' + signature
    start = masked.index(signature)
    opening = masked.index('{', start)
    depth = 0
    for end in range(opening, len(masked)):
        depth += (masked[end] == '{') - (masked[end] == '}')
        if not depth:
            return SOURCE[start:end + 1]
    raise AssertionError('Unclosed ' + signature)


SIGNATURES = [
    'private void openPhoneStorage(String type)', 'private void finishPhoneStorageAccess()',
    'protected void onResume()',
    'public void onRequestPermissionsResult(int req, String[] p, int[] result)',
    'public void onActivityResult(int req, int result, Intent data)',
    'private void checkQdInstalledAppsOnDisk()', 'private void invalidateInstalledApps()',
    'private void requestInstalledAppsRefresh()', 'private void deferInstalledAppsLoad(long token)',
    'private final Runnable qdClockTick = new Runnable()',
]
METHODS = '\n\n'.join(block(s) + (';' if 'new Runnable()' in s else '') for s in SIGNATURES)
print('Main methods SHA256:', hashlib.sha256(METHODS.encode()).hexdigest(), flush=True)

STUBS = {
    'android/Manifest.java': 'package android;public class Manifest{public static class permission{public static final String READ_EXTERNAL_STORAGE="read",WRITE_EXTERNAL_STORAGE="write";}}',
    'android/content/Context.java': '''package android.content;public class Context{
      public boolean read,write;public int checkSelfPermission(String p){return (p.equals("read")?read:write)?0:-1;}
      public String getPackageName(){return "com.nokia.ultra";}}''',
    'android/content/Intent.java': '''package android.content;public class Intent{public final String action;public final android.net.Uri data;
      public Intent(String a){this(a,null);}public Intent(String a,android.net.Uri d){action=a;data=d;}public android.net.Uri getData(){return data;}}''',
    'android/content/ActivityNotFoundException.java': 'package android.content;public class ActivityNotFoundException extends RuntimeException{}',
    'android/content/pm/PackageManager.java': 'package android.content.pm;public class PackageManager{public static final int PERMISSION_GRANTED=0;}',
    'android/net/Uri.java': 'package android.net;public class Uri{final String v;private Uri(String s){v=s;}public static Uri parse(String s){return new Uri(s);}public String toString(){return v;}}',
    'android/os/Build.java': 'package android.os;public class Build{public static class VERSION{public static int SDK_INT=35;}}',
    'android/os/Environment.java': '''package android.os;public class Environment{public static boolean granted;public static java.io.File root;
      public static boolean isExternalStorageManager(){return granted;}public static java.io.File getExternalStorageDirectory(){return root;}}''',
    'android/os/SystemClock.java': 'package android.os;public class SystemClock{public static long now=10000;public static long elapsedRealtime(){return now;}}',
    'android/provider/Settings.java': '''package android.provider;public class Settings{public static final String ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION="app-files",ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION="all-files";}''',
    'android/util/Log.java': 'package android.util;public class Log{public static int w(String a,String b,Throwable c){return 0;}}',
    'android/graphics/Bitmap.java': 'package android.graphics;public class Bitmap{}',
}

HARNESS = r'''package com.nokia.ultra;
import java.io.*;import java.util.*;import java.util.concurrent.*;
import android.content.*;import android.content.pm.*;import android.os.*;import android.provider.*;import android.graphics.*;
class Activity extends Context{
 protected void onResume(){}public void onRequestPermissionsResult(int n,String[] p,int[] r){}public void onActivityResult(int n,int r,Intent d){}
}
public class MainActivity extends Activity{
 static int checks,contracts;static final int PHONE_STORAGE_ACCESS=96,MEDIA_PERMISSION=97,MRP_RESOURCE_DIRECTORY=98,CALL_BACKGROUND_IMAGE=99,THEME_FONT_FILE=100,WALLPAPER_IMAGE=101,WALLPAPER_VIDEO=102,MEDIA_FILES=103,SOUND_FILE=104,RESULT_OK=-1;
 interface Contract{void run()throws Exception;}static void check(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
 static void contract(String name,Contract c)throws Exception{c.run();contracts++;System.out.println("PASS "+name);}
 static final class Queue{final ArrayDeque<Runnable> tasks=new ArrayDeque<>(),delayed=new ArrayDeque<>();boolean shutdown;
  void execute(Runnable r){if(shutdown)throw new RejectedExecutionException();tasks.add(r);}void post(Runnable r){tasks.add(r);}void postDelayed(Runnable r,long delay){delayed.add(r);}
  void removeCallbacks(Runnable r){tasks.removeIf(t->t==r);delayed.removeIf(t->t==r);}boolean isShutdown(){return shutdown;}
  void one(){check(!tasks.isEmpty(),"queued task exists");tasks.remove().run();}void all(){int n=0;while(!tasks.isEmpty()){check(++n<50,"queue converges");one();}}
 }
 static final class Handset{boolean qd=true;boolean isQd(){return qd;}}
 static class Gadget{boolean isVideoMode(){return false;}int resumes;void onResume(){resumes++;}void onHostResume(){}void start(){}void stop(){}void enable(){}boolean canDetectOrientation(){return false;}void resume(){}boolean onActivityResult(int n,int r,Intent d){return false;}}
 static final class Device extends Gadget{void onPermissionsResult(int n,String[] p,int[] r){}}
 static final class DeviceServices{static final class Row{final String title,detail,key;Row(String a,String b,String c){title=a;detail=b;key=c;}}}
 static final class JavaEntry{String path,title;}
 static final class EkaRuntime{
  static final class App{int uid=123;String title="copied game";}
  interface Progress{void report(String s,int done,int total);}
  int probes,prepares,resets,lists;boolean changed,failProbe,failApps;Runnable duringPrepare;
  boolean installedAppsChangedOnDisk()throws IOException{probes++;if(failProbe)throw new IOException("probe failure");return changed;}
  void prepare(Progress p){prepares++;if(duringPrepare!=null)duringPrepare.run();}
  boolean refreshInstalledAppsWhenIdle(boolean idle){if(changed&&idle){changed=false;resets++;return true;}return false;}
  List<App> apps()throws IOException{lists++;if(failApps)throw new IOException("list failure");return Collections.singletonList(new App());}
  Bitmap appIcon(App a){return null;}static File javaMidletIconFile(File f){return null;}
 }
 static class ShellTaskSnapshot{Gadget media;}
 final Map<String,ShellTaskSnapshot> retainedShellTasks=new HashMap<>();
 final Queue worker=new Queue(),handler=new Queue();final Handset handset=new Handset();EkaRuntime eka=new EkaRuntime();
 final InstalledCatalogLoadPolicy installedCatalog=new InstalledCatalogLoadPolicy();
 boolean resumed=true,powered=true,booting,nativeRunning,javaRunning,nativeClosePending,javaClosePending,runtimePackageBusy,installedCatalogDestroyed,qdDiskCheckPending,destroyed,finishing;
 long qdLastDiskCheck;String pendingPhoneStorageType,installedCatalogError,pendingPermission="",pendingMrpResourceId="",pageName="文件管理",lcdRotationMode="";
 Gadget flashPlayer,qdShell,lcdOrientationListener,mrpGame,brickGame,browser,mediaPanel,camera,bootPlayer;
 final Gadget cellular=new Gadget(),soundEffects=new Gadget();final Device device=new Device();
 Object overlay;boolean bootReady,pendingMediaVideo,nativePermissionGranted;CountDownLatch nativePermission;
 Runnable currentPage;List<DeviceServices.Row> cachedGames;Map<String,Bitmap> cachedGameIcons;
 int pushes,fileCalls,rootCalls,notices,immersive,settingsLaunches,permissionRequests,redraws,statuses;
 String openedType,openedRoot,lastNotice;int failSettings;boolean settingsSecurity,rootFailure;
 void startActivityForResult(Intent intent,int request){settingsLaunches++;check(request==PHONE_STORAGE_ACCESS,"settings result request");
  if(failSettings-->0){if(settingsSecurity)throw new SecurityException();throw new ActivityNotFoundException();}}
 void requestPermissions(String[] p,int request){permissionRequests++;check(request==PHONE_STORAGE_ACCESS&&Arrays.equals(p,PhoneStorage.legacyPermissions()),"legacy permission request");}
 void push(Runnable r){pushes++;r.run();}void files(String name,String key,String type){fileCalls++;openedRoot=key;openedType=type;}
 void fileRoots(String type){rootCalls++;openedType=type;}void notice(String title,String text){notices++;lastNotice=text;}
 static String errorText(Throwable e){return e.toString();}void enterImmersiveMode(){immersive++;}
 boolean isDestroyed(){return destroyed;}boolean isFinishing(){return finishing;}
 void redrawInstalledCatalogPage(){redraws++;}Bitmap launcherIcon(Bitmap b){return b;}Bitmap javaLauncherIcon(File f){return null;}List<JavaEntry> javaEntries(){return Collections.emptyList();}
 void updateQdStatus(){statuses++;}void resetLcdAutoRotation(){}void restoreLcdGeometry(){}void updateBackdropPlayback(){}void attachNativeSurface(){}void runtimeManager(){requestInstalledAppsRefresh();}
 void scanMedia(boolean b){}void refreshCellularHeader(){}void importMrpResourceDirectory(String s,android.net.Uri u){}void importAppearanceFile(android.net.Uri u,boolean b){}void importWallpaper(android.net.Uri u,boolean b){}void importMediaFiles(Intent i){}void importSoundFile(android.net.Uri u){}
 __METHODS__
 static MainActivity fresh(){Environment.granted=false;Build.VERSION.SDK_INT=35;SystemClock.now=10000;return new MainActivity();}
 static void current(MainActivity h){long token=h.installedCatalog.request();check(token!=InstalledCatalogLoadPolicy.NO_LOAD,"initial catalog token");check(h.installedCatalog.finish(token,true)==InstalledCatalogLoadPolicy.Completion.PUBLISHED,"seed current catalog");}
 static void drain(MainActivity h){h.worker.all();h.handler.all();h.worker.all();h.handler.all();}
 public static void main(String[] args)throws Exception{
  File base=new File(args[0]);base.mkdirs();Environment.root=base;
  contract("existing all-files access opens F once without settings",()->{
   MainActivity h=fresh();Environment.granted=true;h.openPhoneStorage("packages");
   check(h.fileCalls==1&&h.pushes==1&&h.permissionRequests==0&&h.settingsLaunches==0,"granted direct navigation");check(h.openedType.equals("packages")&&h.openedRoot.equals(base.getCanonicalPath()),"root and filter retained");
  });
  contract("grant callback ignores result code and duplicate resume cannot reopen",()->{
   MainActivity h=fresh();h.openPhoneStorage("mrp");check(h.settingsLaunches==1&&h.fileCalls==0,"permission before enumeration");Environment.granted=true;
   h.onActivityResult(PHONE_STORAGE_ACCESS,0,null);h.onResume();h.onActivityResult(PHONE_STORAGE_ACCESS,RESULT_OK,null);
   check(h.fileCalls==1&&h.pendingPhoneStorageType==null&&h.openedType.equals("mrp"),"one open from actual granted state");
  });
  contract("resume before callback consumes successful grant exactly once",()->{
   MainActivity h=fresh();h.openPhoneStorage("");Environment.granted=true;h.onResume();h.onActivityResult(PHONE_STORAGE_ACCESS,0,null);
   check(h.fileCalls==1&&h.openedType.isEmpty(),"empty filter preserved and callback idempotent");
  });
  contract("denial clears pending and returns to roots without enumeration",()->{
   MainActivity h=fresh();h.openPhoneStorage("image");h.onResume();check(h.pendingPhoneStorageType!=null,"resume does not consume unconfirmed denial");
   h.onActivityResult(PHONE_STORAGE_ACCESS,RESULT_OK,null);check(h.fileCalls==0&&h.rootCalls==1&&h.notices==1&&h.pendingPhoneStorageType==null,"denial path");
   h.onActivityResult(PHONE_STORAGE_ACCESS,0,null);check(h.notices==1,"duplicate denial idempotent");
  });
  contract("app settings fallback and complete settings unavailability",()->{
   MainActivity h=fresh();h.failSettings=1;h.openPhoneStorage("audio");check(h.settingsLaunches==2&&h.pendingPhoneStorageType.equals("audio")&&h.notices==0,"global settings fallback");
   MainActivity absent=fresh();absent.failSettings=2;absent.settingsSecurity=true;absent.openPhoneStorage("packages");
   check(absent.settingsLaunches==2&&absent.pendingPhoneStorageType==null&&absent.notices==1&&absent.fileCalls==0,"unavailable clears request");
  });
  contract("legacy full grant partial grant denial and empty result use live permissions",()->{
   for(boolean grant:new boolean[]{false,true}){
    MainActivity h=fresh();Build.VERSION.SDK_INT=23;h.read=true;h.openPhoneStorage("packages");check(h.permissionRequests==1&&h.settingsLaunches==0&&h.fileCalls==0,"legacy request");
    h.write=grant;h.onRequestPermissionsResult(PHONE_STORAGE_ACCESS,new String[0],new int[0]);
    check(h.fileCalls==(grant?1:0)&&h.rootCalls==(grant?0:1)&&h.pendingPhoneStorageType==null,"live legacy check survives empty callback");
   }
   MainActivity ready=fresh();Build.VERSION.SDK_INT=29;ready.read=true;ready.write=true;ready.openPhoneStorage("");check(ready.fileCalls==1&&ready.permissionRequests==0,"legacy already granted");
  });
  contract("missing primary root is reported after permission without navigation",()->{
   MainActivity h=fresh();Environment.granted=true;Environment.root=null;h.openPhoneStorage("");check(h.notices==1&&h.fileCalls==0,"root unavailable");Environment.root=base;
  });
  contract("QD busy states and stale catalog suppress disk work",()->{
   for(int kind=0;kind<11;kind++){
    MainActivity h=fresh();current(h);
    if(kind==0)h.resumed=false;if(kind==1)h.powered=false;if(kind==2)h.booting=true;if(kind==3)h.runtimePackageBusy=true;if(kind==4)h.nativeRunning=true;
    if(kind==5)h.javaRunning=true;if(kind==6)h.nativeClosePending=true;if(kind==7)h.javaClosePending=true;if(kind==8)h.installedCatalogDestroyed=true;if(kind==9)h.handset.qd=false;if(kind==10)h.worker.shutdown=true;
    h.checkQdInstalledAppsOnDisk();check(h.worker.tasks.isEmpty()&&!h.qdDiskCheckPending,"busy guard "+kind);
   }
   MainActivity stale=fresh();stale.checkQdInstalledAppsOnDisk();check(stale.worker.tasks.isEmpty(),"no probe before initial catalog");
  });
  contract("QD idle change invalidates and publishes catalog after native refresh",()->{
   MainActivity h=fresh();current(h);h.eka.changed=true;h.checkQdInstalledAppsOnDisk();h.checkQdInstalledAppsOnDisk();
   check(h.worker.tasks.size()==1&&h.qdDiskCheckPending,"single in-flight probe");drain(h);
   check(h.eka.probes==1&&h.eka.resets==1&&h.eka.lists==1&&h.redraws==1,"probe reset list publish");
   check(h.cachedGames.stream().anyMatch(r->r.key.equals("sis:123"))&&h.installedCatalog.isCurrent(),"new game visible");
   h.checkQdInstalledAppsOnDisk();check(h.worker.tasks.isEmpty(),"two-second throttle");SystemClock.now+=2000;h.checkQdInstalledAppsOnDisk();drain(h);
   check(h.eka.probes==2&&h.eka.resets==1&&h.redraws==1,"unchanged tick never reloads");
  });
  contract("QD queued probe respects busy worker and retries after idle",()->{
   MainActivity h=fresh();current(h);h.eka.changed=true;h.checkQdInstalledAppsOnDisk();h.nativeRunning=true;drain(h);
   check(h.eka.probes==0&&h.eka.resets==0&&!h.qdDiskCheckPending,"became busy before worker");h.nativeRunning=false;SystemClock.now+=2000;h.checkQdInstalledAppsOnDisk();drain(h);
   check(h.eka.resets==1,"idle retry catches unconsumed disk change");
  });
  contract("QD probe result cannot publish after pause profile switch destroy or guest launch",()->{
   for(int kind=0;kind<5;kind++){
    MainActivity h=fresh();current(h);EkaRuntime old=h.eka;old.changed=true;h.checkQdInstalledAppsOnDisk();h.worker.one();
    if(kind==0)h.resumed=false;if(kind==1)h.eka=new EkaRuntime();if(kind==2)h.installedCatalogDestroyed=true;if(kind==3)h.nativeRunning=true;if(kind==4)h.handset.qd=false;
    h.handler.all();check(h.worker.tasks.isEmpty()&&h.redraws==0&&!h.qdDiskCheckPending,"stale probe result "+kind);
   }
  });
  contract("QD probe IOException clears pending and later retries",()->{
   MainActivity h=fresh();current(h);h.eka.failProbe=true;h.checkQdInstalledAppsOnDisk();drain(h);check(!h.qdDiskCheckPending&&h.installedCatalog.isCurrent(),"failure does not poison pending");
   h.eka.failProbe=false;h.eka.changed=true;SystemClock.now+=2000;h.checkQdInstalledAppsOnDisk();drain(h);check(h.eka.resets==1,"probe recovers");
  });
  contract("clock only schedules while visible resumed QD shell",()->{
   MainActivity h=fresh();current(h);h.qdShell=new Gadget();h.qdClockTick.run();check(h.statuses==1&&h.handler.delayed.size()==1,"clock status and next tick");drain(h);
   h.resumed=false;h.qdClockTick.run();check(h.statuses==1&&h.handler.delayed.size()==1,"paused clock stops scheduling");
  });
  contract("load queued before guest launch defers and idle retry publishes",()->{
   MainActivity h=fresh();h.requestInstalledAppsRefresh();h.nativeRunning=true;h.worker.one();h.handler.all();check(h.eka.prepares==0&&!h.installedCatalog.isLoading(),"guest launch prevents native prepare");
   h.nativeRunning=false;h.requestInstalledAppsRefresh();drain(h);check(h.cachedGames!=null&&h.installedCatalog.isCurrent(),"idle load retries");
  });
  contract("load becoming busy during prepare defers until all guest flags clear",()->{
    for(int kind=0;kind<4;kind++){
     MainActivity h=fresh();final int flag=kind;h.eka.duringPrepare=()->{
      if(flag==0)h.nativeRunning=true;if(flag==1)h.javaRunning=true;if(flag==2)h.nativeClosePending=true;if(flag==3)h.javaClosePending=true;
     };
     h.requestInstalledAppsRefresh();h.worker.one();h.handler.all();
     check(h.eka.prepares==1&&h.eka.resets==0&&h.eka.lists==0&&!h.installedCatalog.isLoading(),"post-prepare guest guard "+kind);
     h.nativeRunning=h.javaRunning=h.nativeClosePending=h.javaClosePending=false;h.eka.duringPrepare=null;h.requestInstalledAppsRefresh();drain(h);
     check(h.cachedGames!=null&&h.installedCatalog.isCurrent(),"idle recovery after prepare "+kind);
    }
   });
   contract("close completion before deferred callback cannot strand catalog slot",()->{
    MainActivity h=fresh();h.requestInstalledAppsRefresh();h.nativeClosePending=true;h.worker.one();
    h.nativeClosePending=false;h.requestInstalledAppsRefresh();check(h.worker.tasks.isEmpty()&&h.installedCatalog.isLoading(),"close callback still sees owned slot");
    h.handler.all();check(h.worker.tasks.size()==1,"defer callback schedules load after close");drain(h);check(h.installedCatalog.isCurrent()&&h.eka.lists==1,"close race recovers");
   });
   contract("resume replaces pending clock rather than duplicating tick loop",()->{
    MainActivity h=fresh();current(h);h.qdShell=new Gadget();h.handler.postDelayed(h.qdClockTick,1000);h.onResume();h.onResume();
    check(h.handler.tasks.size()==1&&h.handler.delayed.isEmpty(),"one immediate tick across duplicate resume");
    drain(h);check(h.statuses==1&&h.handler.delayed.size()==1,"one delayed successor");
   });
   contract("in-flight obsolete catalog completion schedules current revision",()->{
   MainActivity h=fresh();h.requestInstalledAppsRefresh();h.worker.one();h.invalidateInstalledApps();h.handler.all();check(h.cachedGames==null&&h.worker.tasks.size()==1,"old revision cannot publish");
   drain(h);check(h.cachedGames!=null&&h.eka.lists==2&&h.redraws==1,"one follow-up publishes");
  });
  contract("failed catalog exposes failure and manual invalidation recovers",()->{
   MainActivity h=fresh();h.eka.failApps=true;h.requestInstalledAppsRefresh();drain(h);check(h.installedCatalogError!=null&&!h.installedCatalog.isCurrent()&&h.cachedGames==null,"failed list not current");
   h.eka.failApps=false;h.invalidateInstalledApps();drain(h);check(h.installedCatalogError==null&&h.cachedGames!=null&&h.installedCatalog.isCurrent(),"manual refresh recovers");
  });
  contract("resume restarts retained media lifecycle independently of foreground",()->{
    MainActivity h=fresh();ShellTaskSnapshot saved=new ShellTaskSnapshot();saved.media=new Gadget();
    h.retainedShellTasks.put("music",saved);h.retainedShellTasks.put("plain",new ShellTaskSnapshot());h.onResume();
    check(saved.media.resumes==1,"retained music receives real Activity resume");
   });
   System.out.println("PASS: "+contracts+" storage/QD UI production-method contracts; "+checks+" assertions");
 }
}
'''.replace('__METHODS__', METHODS)


def executable(name):
    for key in ['NOKIA_TEST_JAVA_HOME', 'JAVA_HOME']:
        home = os.environ.get(key)
        if home and (Path(home) / 'bin' / name).is_file():
            return str(Path(home) / 'bin' / name)
    found = shutil.which(name)
    if found:
        return found
    fallback = Path('/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64/bin') / name
    assert fallback.is_file(), 'JDK required; set NOKIA_TEST_JAVA_HOME'
    return str(fallback)


with tempfile.TemporaryDirectory(prefix='storage-qd-ui-') as folder:
    work = Path(folder)
    sources = []
    for name, text in {**STUBS, 'com/nokia/ultra/MainActivity.java': HARNESS}.items():
        path = work / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)
        sources.append(str(path))
    sources += [str(SRC / name) for name in ['PhoneStorage.java', 'SafeStoragePaths.java', 'InstalledCatalogLoadPolicy.java']]
    subprocess.run([executable('javac'), '-encoding', 'UTF-8', '-d', str(work / 'classes'), *sources], check=True)
    subprocess.run([executable('java'), '-ea', '-cp', str(work / 'classes'), 'com.nokia.ultra.MainActivity', str(work / 'files')], check=True)
