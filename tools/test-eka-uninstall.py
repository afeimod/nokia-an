#!/usr/bin/env python3
"""Host uninstall regression: production runtime/filesystem, deterministic pinned JNI boundary."""
from pathlib import Path
import ast
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
fixture = ast.parse((ROOT / 'tools/test-eka-device-install.py').read_text())
stubs = next(ast.literal_eval(node.value) for node in fixture.body
             if isinstance(node, ast.Assign)
             and any(isinstance(target, ast.Name) and target.id == 'STUBS' for target in node.targets))
stubs.pop('com/nokia/ultra/EkaDeviceInstallHostTest.java')
stubs['com/github/eka2l1/emu/Emulator.java'] = r'''package com.github.eka2l1.emu;
public class Emulator {
 public static String firmware,root;public static java.io.File aif;
 public static boolean visible,failReset,staleAfterReset;public static int resets,nativeUninstalls,packageReads;
 public static boolean isInitialized(){return true;}
 public static void initialize(android.content.Context context,String path){root=path;}
 public static void selectFirmware(String code){firmware=code;}
 public static boolean isFirmwareSelected(String code){return code.equals(firmware);}
 public static boolean closeSessionNative(){resets++;if(failReset)return false;if(!staleAfterReset)visible=aif.isFile();return true;}
 public static boolean setRenderScale(int value){return true;}
 public static int[] getRenderBufferSize(){return null;}
 public static void updateAppSetting(int uid){}
 public static void launchApp(int uid){}
 public static int installApp(String path){return 0;}
 public static android.graphics.Bitmap getAppIcon(long uid){return null;}
 public static String[] getApps(){return visible?new String[]{"3735928559","Caption is not a directory"}:new String[0];}
 public static String[] getPackages(){packageReads++;return new String[0];}
 public static void uninstallPackage(int uid,int index){nativeUninstalls++;throw new AssertionError("card has no SIS package key");}
}'''
stubs['com/nokia/ultra/EkaUninstallHostTest.java'] = r'''package com.nokia.ultra;
import java.io.*;import java.nio.file.*;import java.lang.reflect.*;import java.util.*;
import com.github.eka2l1.emu.Emulator;
public class EkaUninstallHostTest {
 static int checks;
 static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
 static File file(File root,String path){return new File(root,path);}
 static void put(File target,byte[] bytes)throws Exception{target.getParentFile().mkdirs();Files.write(target.toPath(),bytes);}
 static byte[] aif(){byte[] bytes={0x37,0,0,0x10,0x38,0x3a,0,0x10,(byte)0xef,(byte)0xbe,(byte)0xad,(byte)0xde};return bytes;}
 static EkaRuntime runtime(File base)throws Exception {
  File root=file(base,"eka");
  Emulator.root=root.getPath();Emulator.firmware="rh-29";Emulator.visible=true;
  Emulator.failReset=false;Emulator.staleAfterReset=false;Emulator.resets=0;Emulator.nativeUninstalls=0;Emulator.packageReads=0;
  Emulator.aif=file(root,"data/drives/e/sYsTeM/aPpS/6R48/6R48.AIF");
  put(Emulator.aif,aif());put(file(Emulator.aif.getParentFile(),"save/score"),new byte[]{1});
  EkaRuntime runtime=new EkaRuntime(new android.content.Context(base,base),EkaRuntime.Profile.NGAGE_QD);
  Field prepared=EkaRuntime.class.getDeclaredField("prepared");prepared.setAccessible(true);prepared.set(runtime,true);
  Field snapshot=EkaRuntime.class.getDeclaredField("qdAppsSnapshot");snapshot.setAccessible(true);
  snapshot.set(runtime,EkaRuntime.qdRegistrationSnapshot(runtime.driveRoot('c'),runtime.driveRoot('d'),runtime.driveRoot('e')));
  return runtime;
 }
 public static void main(String[] args)throws Exception {
  File temporary=new File(args[0]);
  EkaRuntime runtime=runtime(file(temporary,"success"));
  check(runtime.apps().size()==1,"fake JNI starts with cached native icon");
  Set<Long> removed=runtime.uninstallApp(0xdeadbeef);
  check(removed.equals(Collections.singleton(0xdeadbeefL)),"returns unsigned UID to forget all icons/shortcuts");
  check(!Emulator.aif.getParentFile().exists(),"application directory and save tree removed");
  check(Emulator.resets==1&&!Emulator.visible,"resets once after file mutation; no stale native icon remains");
  check(Emulator.nativeUninstalls==0&&Emulator.packageReads==2,"cards bypass native SIS uninstall but validate fresh package snapshots");
  check(runtime.apps().isEmpty()&&!runtime.installedAppsChangedOnDisk(),"refreshed catalog stays empty without extra reset");
  check(!runtime.refreshInstalledAppsWhenIdle(true)&&Emulator.resets==1,"successful refresh consumed once");
  try{removed.clear();throw new AssertionError("mutable result");}catch(UnsupportedOperationException expected){}

  runtime=runtime(file(temporary,"reset-fails"));Emulator.failReset=true;
  try{runtime.uninstallApp(0xdeadbeef);throw new AssertionError("reset failure accepted");}
  catch(IOException expected){check(expected.getMessage().contains("刷新"),"reset failure is explicit");}
  check(!Emulator.aif.getParentFile().exists()&&Emulator.visible,"file removal and stale native snapshot remain distinguishable");
  int failed=Emulator.resets;
  check(!runtime.refreshInstalledAppsWhenIdle(false)&&Emulator.resets==failed,"busy retry never resets a running guest");
  Emulator.failReset=false;
  check(runtime.refreshInstalledAppsWhenIdle(true),"failed reset remains pending for an idle retry");
  check(runtime.apps().isEmpty()&&!runtime.refreshInstalledAppsWhenIdle(true),"retry clears stale icon and consumes pending state");

  runtime=runtime(file(temporary,"stale-native"));Emulator.staleAfterReset=true;
  try{runtime.uninstallApp(0xdeadbeef);throw new AssertionError("stale native icon accepted as success");}
  catch(IOException expected){check(expected.getMessage().contains("图标"),"success requires fresh catalog absence");}
  check(!Emulator.aif.getParentFile().exists(),"catalog failure never restores a removed game");

  runtime=runtime(file(temporary,"unsafe"));
  File outside=file(temporary,"outside");put(outside,new byte[]{7});
  Files.createSymbolicLink(file(Emulator.aif.getParentFile(),"save/link").toPath(),outside.toPath());
  try{runtime.uninstallApp(0xdeadbeef);throw new AssertionError("unsafe tree accepted");}catch(IOException expected){}
  check(Emulator.aif.isFile()&&outside.isFile()&&Emulator.resets==0,"unsafe complete tree is rejected before mutation/reset");
  System.out.println("PASS: "+checks+" runtime uninstall checks; real directory cleanup, unsigned UID, native cache refresh, failed reset retry and no false success");
 }
}'''

javac = shutil.which('javac')
assert javac, 'javac required'
java = str(Path(javac).resolve().with_name('java'))
with tempfile.TemporaryDirectory(prefix='eka-uninstall-runtime-') as directory:
    base = Path(directory)
    sources = []
    for name, text in stubs.items():
        target = base / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text)
        sources.append(str(target))
    sources.extend(str(ROOT / 'app/src/main/java/com/nokia/ultra' / name) for name in [
        'EkaRuntime.java', 'EkaFirmwareStore.java', 'InstallPackagePolicy.java',
        'InstalledAppsRefresh.java', 'InstalledGameFiles.java', 'SisPackageRegistry.java',
        'NgageCardInstaller.java', 'SafeStoragePaths.java'])
    subprocess.run([javac, '-encoding', 'UTF-8', '-d', str(base / 'classes'), *sources], check=True)
    subprocess.run([java, '-ea', '-cp', str(base / 'classes'), 'com.nokia.ultra.EkaUninstallHostTest',
                    str(base / 'files')], check=True)
