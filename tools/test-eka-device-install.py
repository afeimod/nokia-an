#!/usr/bin/env python3
"""Host regression: real QD/client assets + Java runtime routing, deterministic fake JNI boundary."""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile

ROOT=Path(__file__).resolve().parents[1]
JAVAC=shutil.which('javac') or '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64/bin/javac'
JAVA=str(Path(JAVAC).with_name('java'))
STUBS={
'android/content/Context.java': '''package android.content;
public class Context {
 private final java.io.File files; private final android.content.res.AssetManager assets;
 public Context(java.io.File files,java.io.File assets){this.files=files;this.assets=new android.content.res.AssetManager(assets);}
 public Context getApplicationContext(){return this;}
 public java.io.File getFilesDir(){return files;}
 public android.content.res.AssetManager getAssets(){return assets;}
}''',
'android/content/res/AssetManager.java': '''package android.content.res;
public class AssetManager {
 private final java.io.File base; public AssetManager(java.io.File base){this.base=base;}
 public java.io.InputStream open(String name)throws java.io.IOException{return new java.io.FileInputStream(new java.io.File(base,name));}
 public String[] list(String name){String[] files=new java.io.File(base,name).list();return files==null?new String[0]:files;}
}''',
'android/graphics/Bitmap.java':'package android.graphics; public class Bitmap {}',
'android/util/Log.java':'package android.util; public class Log {public static int w(String a,String b){return 0;} public static int w(String a,String b,Throwable c){return 0;}}',
'android/os/StatFs.java':'package android.os; public class StatFs {public StatFs(String p){} public long getAvailableBytes(){return Long.MAX_VALUE;}}',
'com/nokia/ultra/SisFrameRateConfig.java':'package com.nokia.ultra; class SisFrameRateConfig {static void apply(java.io.File f,int uid,String mode){}}',
'com/github/eka2l1/emu/Emulator.java': '''package com.github.eka2l1.emu;
public class Emulator {
 public static boolean initialized, card, externalVisible, failReset; public static int resets, cardCalls, cardCode; public static String firmware, root;
 public static boolean isInitialized(){return initialized;}
 public static boolean expectNgageRemoved;
 public static void initialize(android.content.Context c,String value){
  if(expectNgageRemoved&&new java.io.File(value,"data/drives/rm-530/e/N-GAGE").exists())
   throw new AssertionError("remove legacy platform before initializing native core");
  initialized=true;root=value;
 }
 public static boolean e72iInstalled;
 public static String[] getDeviceFirmwareCodes(){return e72iInstalled?new String[]{"rm-409","rh-29","rm-530"}:new String[]{"rm-409","rh-29"};}
 public static int installDevice(String rpkg,String rom,boolean raw,boolean isolated){
  if(!new java.io.File(root,"data/drives/z/temp/resource/bootdata").isDirectory())
   throw new AssertionError("E72i needs lowercase bootdata before native registration");
  e72iInstalled=true; return 0;
 }
 public static void selectFirmware(String code){firmware=code;}
 public static boolean isFirmwareSelected(String code){return code.equals(firmware);}
 public static boolean closeSessionNative(){resets++;if(failReset)return false;externalVisible=new java.io.File(root,"data/drives/e/sYsTeM/aPpS/external/external.app").isFile();return true;}
 public static boolean setRenderScale(int n){return true;}
 public static int[] getRenderBufferSize(){return null;}
 public static void updateAppSetting(int uid){}
 public static int launches;
 public static void launchApp(int uid){launches++;}
 public static int installApp(String path){return 0;}
 public static String[] getPackages(){return new String[0];}
 public static void uninstallPackage(int uid,int index){throw new AssertionError("No SIS fixture package");}
 public static int installNGageGame(String path){cardCalls++;card=true;return cardCode;}
 public static android.graphics.Bitmap getAppIcon(long uid){return null;}
 public static String[] getApps(){
  if("rh-29".equals(firmware)) return externalVisible?new String[]{"270486738","Menu","268444724","QD game","268444725","External game"}:card?new String[]{"270486738","Menu","268444724","QD game"}:new String[]{"270486738","Menu"};
  if("rm-530".equals(firmware)) return new String[0];
  return new String[]{"536886136","Games"};
 }
}''',
'com/nokia/ultra/EkaDeviceInstallHostTest.java': r'''package com.nokia.ultra;
import java.io.*; import java.nio.file.*; import java.util.*;
import com.github.eka2l1.emu.Emulator;
public class EkaDeviceInstallHostTest {
 static void check(boolean c,String m){if(!c)throw new AssertionError(m);}
 static void put(File f,byte[] b)throws Exception{f.getParentFile().mkdirs();Files.write(f.toPath(),b);}
 static byte[] aif(int uid){byte[] b={0x37,0,0,0x10,0x38,0x3a,0,0x10,0,0,0,0};for(int i=0;i<4;i++)b[8+i]=(byte)(uid>>>(8*i));return b;}
 public static void main(String[] args)throws Exception {
  File tmp=new File(args[0]), assets=new File(args[1]), root=new File(tmp,"eka");
  File metadata=new File(root,"data/devices.yml");
  String original="RM-409:\n  model: User renamed 5320\n  platver: epoc93fp2\n  firmcode: RM-409\n  machine-uid: 536926810\n  isolated-drives: false\n";
  put(metadata,original.getBytes("UTF-8"));
  File user=new File(root,"data/drives/c/resource/apps/ngiinstaller_loc.rsc");put(user,new byte[]{1,2,3});
  android.content.Context context=new android.content.Context(tmp,assets);
  EkaRuntime phone=new EkaRuntime(context,EkaRuntime.Profile.NOKIA_5320);phone.prepare(null);
  File config=new File(root,"config.yml");
  check(Files.readAllLines(config.toPath()).contains("language: 31"),"Chinese system language at first boot");
  String merged=new String(Files.readAllBytes(metadata.toPath()),"UTF-8");
  check(merged.startsWith(original)&&merged.contains("RH-29:")&&!merged.contains("isolated-drives: true"),"preserve existing device metadata; QD uses upstream shared drives");
  check(Arrays.equals(Files.readAllBytes(user.toPath()),new byte[]{1,2,3}),"never replace existing client/user files");
  check(new File(root,"data/roms/rh-29/SYM.ROM").length()==19464192,"real QD ROM installed");
  check(!new File(root,"data/drives/rh-29").exists(),"no isolated QD C/D/E invented");
  File source=new File(tmp,"incoming/game.n-gage");put(source,new byte[]{4,5,6});
  int before=Emulator.resets;
  EkaRuntime.InstallResult result=phone.installAuto(source);
  check(!result.requiresClientLaunch && result.clientUid==0,"copy only, no automatic launch request");
  check(result.message.contains("手动启动 N-Gage 游戏平台"),"manual platform instructions");
  check(new File(root,"data/drives/e/n-gage/game.n-gage").isFile(),"shared E inbox path");
  check(Emulator.launches==0,"copy never launches importer or platform");
  check(Emulator.resets==before,"container import never resets guest/pretends registry installation");
  check(phone.pendingNgage2Packages().size()==1,"pending import survives plan cleanup");
  check(phone.continueNgage2Installation().uid==0x20003b78,"manual adapter references Games, not importer");
  File importer=new File(root,"data/drives/c/sys/bin/ngiinstaller.exe");
  byte[] importerBytes=Files.readAllBytes(importer.toPath());put(importer,new byte[]{1});
  File second=new File(tmp,"incoming/second.n-gage");put(second,new byte[]{7});
  check(!phone.installAuto(second).requiresClientLaunch,"copy does not require functioning importer");
  List<File> sharedPending=phone.pendingNgage2Packages();
  check(sharedPending.size()==2,"both 5320 imports pending before switching firmware");
  put(importer,importerBytes);
  try{phone.installAuto(source);throw new AssertionError("duplicate");}catch(IOException expected){check(expected.getMessage().contains("同名"),"duplicate is explicit");}
  File card=new File(tmp,"card");put(new File(card,"system/apps/game/game.app"),new byte[]{1});put(new File(card,"system/apps/game/game.aif"),aif(0x10002434));
  try{phone.installAuto(card);throw new AssertionError("wrong profile");}catch(IOException expected){check(Emulator.cardCalls==0,"reject before native card writes");}
  EkaRuntime qd=new EkaRuntime(context,EkaRuntime.Profile.NGAGE_QD);qd.prepare(null);
  check(qd.driveRoot('e').equals(new File(root,"data/drives/e")),"QD drive routing");
  check(qd.packageRegistryDirectory().equals(new File(root,"data/drives/c/sys/install/sisregistry")),"QD uninstall registry routing");
  check(qd.apps().isEmpty(),"QD legacy ROM AIF registrations stay hidden");
  try{phone.apps();throw new AssertionError("stale profile");}catch(IllegalStateException expected){}
  File existingApps=NgageCardInstaller.appsDirectory(qd.driveRoot('e'));
   check(existingApps.mkdirs()||existingApps.isDirectory(),"create explicit mixed-case fixture tree");
  File mixedSystem=new File(qd.driveRoot('e'),"sYsTeM");
  check(existingApps.isDirectory()&&!mixedSystem.exists(),"fixture has one existing System tree");
  Files.move(existingApps.getParentFile().toPath(),mixedSystem.toPath());
  Files.move(new File(mixedSystem,existingApps.getName()).toPath(),new File(mixedSystem,"aPpS").toPath());
  qd.installAuto(card);check(Emulator.cardCalls==0&&Emulator.resets==before+1,"host card copy plus one refresh, no single-app JNI");
  check(new File(qd.driveRoot('e'),"sYsTeM/aPpS/game/game.app").isFile(),"QD system contents published preserving existing case");
  Emulator.card=true;
  check(qd.apps().size()==1,"QD user game belongs to its own registry");
  try{qd.installAuto(source);throw new AssertionError("wrong ng2 profile");}catch(IOException expected){}
  put(new File(card,"system/apps/game/game.app"),new byte[]{9});
  try{qd.installAuto(card);throw new AssertionError("overwrite");}catch(IOException expected){check(expected.getMessage().contains("未覆盖"),"preserve existing card data");}
  check(!qd.refreshInstalledAppsWhenIdle(true),"preflight conflict made no registry mutation");
  check(!qd.refreshInstalledAppsWhenIdle(true),"refresh consumed once");
   int externalResets=Emulator.resets;
   File external=new File(qd.driveRoot('e'),"sYsTeM/aPpS/external/external.app");
   File externalAif=new File(external.getParentFile(),"external.AIF");
   put(external,new byte[]{3});put(externalAif,aif(0x10002435));
   check(qd.installedAppsChangedOnDisk(),"external copy detected without explicit install marker");
   check(qd.apps().size()==1,"native catalog stays stale before reset");
   check(!qd.refreshInstalledAppsWhenIdle(false)&&Emulator.resets==externalResets,"running guest never reset");
   check(qd.installedAppsChangedOnDisk(),"busy probe does not consume change");
   Emulator.failReset=true;
   try{qd.refreshInstalledAppsWhenIdle(true);throw new AssertionError("failed reset accepted");}catch(IOException expected){}
   check(qd.installedAppsChangedOnDisk(),"failed reset keeps snapshot pending");
   Emulator.failReset=false;
   check(qd.refreshInstalledAppsWhenIdle(true),"idle retry refreshes external card");
   check(qd.apps().size()==2,"external copied game appears after real production refresh path");
   check(!qd.installedAppsChangedOnDisk()&&!qd.refreshInstalledAppsWhenIdle(true),"unchanged list does not reset");
   long aifTime=externalAif.lastModified();put(externalAif,aif(0x10002436));externalAif.setLastModified(aifTime);
   check(qd.installedAppsChangedOnDisk(),"AIF UID change detected even at same size and timestamp");
   qd.refreshInstalledAppsWhenIdle(true);
   put(new File(external.getParentFile(),"save.dat"),new byte[]{9});
   check(!qd.installedAppsChangedOnDisk(),"save file changes do not invalidate native registry");
   check(external.delete()&&externalAif.delete(),"remove copied registration");
   check(qd.installedAppsChangedOnDisk()&&qd.refreshInstalledAppsWhenIdle(true),"external removal refreshes");
   check(qd.apps().size()==1,"removed external game disappears");
  check(EkaRuntime.legacyRegistrationUidFromHeader(aif(0xdeadbeef))==0xdeadbeefL,"unsigned legacy AIF UID");
  check(EkaFirmwareStore.withQdDevice(merged).equals(merged),"QD metadata addition idempotent");
  try{EkaFirmwareStore.withQdDevice("RH-29:\n  platver: epoc93fp2\n  isolated-drives: false\n");throw new AssertionError("shared qd");}catch(IOException expected){}
  File conflict=new File(tmp,"conflict");
  put(new File(conflict,"data/devices.yml"),"RH-29:\n  platver: epoc93fp2\n  isolated-drives: false\n".getBytes("UTF-8"));
  try(InputStream zip=new FileInputStream(new File(assets,"presets/ngage-qd.zip"))){
   try{EkaFirmwareStore.installQd(conflict,zip);throw new AssertionError("conflicting device");}catch(IOException expected){}
  }
  check(!new File(conflict,"data/roms/rh-29/SYM.ROM").exists(),"metadata conflict detected before publishing firmware");
  put(config,"language: 159\n".getBytes("UTF-8"));
  File e72Font=new File(root,"data/drives/z/rm-530/resource/Fonts/NOSNR60.TTF");
  put(e72Font,new byte[]{99});
  File legacyResource=new File(root,"data/drives/rm-530/c/resource/apps/ngiinstaller_loc.rsc");
  put(legacyResource,new byte[]{10,20,30});
  File save=new File(root,"data/drives/rm-530/e/private/user-game/save.dat");
  put(save,new byte[]{40,50});
  EkaRuntime e72i=new EkaRuntime(context,EkaRuntime.Profile.NOKIA_E72I);e72i.prepare(null);
  check(Emulator.e72iInstalled && "rm-530".equals(Emulator.firmware),"E72i install and select");
  check(!legacyResource.exists(),"remove old platform resource at first preparation");
  int defaults=0;
  try(java.util.zip.ZipFile zip=new java.util.zip.ZipFile(new File(assets,"presets/e72i-defaults.zip"))){
   java.util.Enumeration<? extends java.util.zip.ZipEntry> entries=zip.entries();
   while(entries.hasMoreElements()){
    java.util.zip.ZipEntry entry=entries.nextElement();defaults++;
    check(entry.getName().contains("/resource/fonts/"),"E72i asset contains fonts only");
    File installed=new File(root,entry.getName());
    if(entry.getName().startsWith("data/drives/z/rm-530/resource/fonts/"))
     installed=installed.getName().equalsIgnoreCase(e72Font.getName())?e72Font:new File(e72Font.getParentFile(),installed.getName());
    try(InputStream in=zip.getInputStream(entry)){
     check(Arrays.equals(in.readAllBytes(),Files.readAllBytes(installed.toPath())),"E72i font: "+entry.getName());
    }
   }
  }
  check(defaults==9,"only 9 fonts installed; no platform, games or dependencies");
  check(!new File(e72Font.getParentFile().getParentFile(),"fonts").exists(),"reuse existing font directory case");
  check(Arrays.equals(Files.readAllBytes(save.toPath()),new byte[]{40,50}),"unrelated E72i game save preserved");
  check(Arrays.equals(Files.readAllBytes(user.toPath()),new byte[]{1,2,3}),"shared platform resource untouched");
  try{e72i.installAuto(source);throw new AssertionError("E72i N-Gage import accepted");}catch(IOException expected){
   check(expected.getMessage().contains("E72i 已移除"),"E72i import explains removal");
  }
  check(!new File(root,"data/drives/rm-530/e/n-gage/game.n-gage").exists(),"no E72i pending package created");
  check(e72i.pendingNgage2Packages().isEmpty(),"E72i has no pending installation support");
  try{e72i.continueNgage2Installation();throw new AssertionError("E72i continuation accepted");}catch(IOException expected){}
  check(Emulator.launches==0,"removal never launches platform");
  check(new File(root,".e72i-defaults-v1").isFile(),"font upgrade receipt");
  File removedMarker=new File(root,".e72i-ngage-removed-v1");
  check(removedMarker.isFile(),"fresh installation commits N-Gage cleanup receipt");
  File alias=new File(args[2]);
  Files.createSymbolicLink(alias.toPath(),tmp.getParentFile().toPath());
  android.content.Context aliased=new android.content.Context(new File(alias,tmp.getName()),assets);
  List<String> cleanup=Files.readAllLines(new File(assets,"presets/e72i-ngage-remove.files").toPath());
  check(cleanup.size()==360,"complete legacy platform and game cleanup inventory");
  for(String path:cleanup){
   File residue=new File(root,path);
   if(path.matches(".*/(?:private|sisregistry)/[0-9a-f]{8}")||path.endsWith("/n-gage"))
    residue=new File(residue,"runtime-created/residue.dat");
   put(residue,new byte[]{1,3,5});
  }
  File pending=new File(root,"data/drives/rm-530/e/N-GAGE");
  new File(root,"data/drives/rm-530/e/n-gage").renameTo(pending);
  File bin=new File(root,"data/drives/rm-530/e/sys/bin");
  File upperBin=new File(bin.getParentFile(),"BIN");
  check(bin.renameTo(upperBin),"simulate mixed-case platform directories");
  File persisted=new File(root,"data/drives/rm-530/c/private/10202be9/persists/rm-530/20008bb7.cre");
  check(persisted.isFile(),"legacy platform settings seeded");
  File unrelatedRepository=new File(persisted.getParentFile(),"12345678.cre");
  put(unrelatedRepository,new byte[]{55,66});
  File unrelatedBinary=new File(upperBin,"other-game.exe");put(unrelatedBinary,new byte[]{70,71});
  File unrelatedName=new File(root,"data/drives/rm-530/c/data/ngage-notes.txt");put(unrelatedName,new byte[]{72});
  File fullMarker=new File(root,".e72i-ngage-full-v2");put(fullMarker,new byte[]{1});
  File observed=new File(root,".eka-installed-uids-rm-530");put(observed,"20003b78\n".getBytes("UTF-8"));
  File sharedBinary=new File(root,"data/drives/e/sys/bin/ngiplaycommon.dll");put(sharedBinary,new byte[]{80});
  File sharedSettings=new File(root,"data/drives/c/private/10202be9/persists/rm-409/20008bb7.cre");put(sharedSettings,new byte[]{81});
  File romFont=new File(e72Font.getParentFile(),"HeiseiGothS60.ttf");
  File lowerFont=new File(e72Font.getParentFile(),"heiseigoths60.ttf");
  put(romFont,new byte[]{11});put(lowerFont,new byte[]{22});put(e72Font,new byte[]{77});
  put(new File(root,"data/drives/z/rm-530/resource/bootdata/languages.txt"),new byte[]{31});
  check(removedMarker.delete(),"simulate old E72i version before removal upgrade");
  Emulator.initialized=false;Emulator.expectNgageRemoved=true;
  new EkaRuntime(aliased,EkaRuntime.Profile.NOKIA_E72I).prepare(null);
  Emulator.expectNgageRemoved=false;
  for(String path:cleanup){
   if(path.contains("/e/sys/bin/"))path=path.replace("/e/sys/bin/","/e/sys/BIN/");
   check(!new File(root,path).exists(),"remove legacy file or tree: "+path);
  }
  check(!pending.exists(),"remove mixed-case pending directory and runtime-created files");
  check(!fullMarker.exists()&&!observed.exists(),"discard platform receipt and E72i application cache");
  check(removedMarker.isFile(),"completed legacy cleanup receipt");
  check(Arrays.equals(Files.readAllBytes(unrelatedBinary.toPath()),new byte[]{70,71}),"other E72i executable remains");
  check(Arrays.equals(Files.readAllBytes(unrelatedRepository.toPath()),new byte[]{55,66}),"other persisted settings remain");
  check(Arrays.equals(Files.readAllBytes(unrelatedName.toPath()),new byte[]{72}),"no broad ngage filename matching");
  check(Arrays.equals(Files.readAllBytes(save.toPath()),new byte[]{40,50}),"other E72i save remains");
  check(Arrays.equals(Files.readAllBytes(sharedBinary.toPath()),new byte[]{80}),"5320 binary untouched");
  check(Arrays.equals(Files.readAllBytes(sharedSettings.toPath()),new byte[]{81}),"5320 settings untouched");
  check(Arrays.equals(Files.readAllBytes(e72Font.toPath()),new byte[]{77}),"upgrade preserves applied Chinese fonts");
  check(Arrays.equals(Files.readAllBytes(romFont.toPath()),new byte[]{11})
      && Arrays.equals(Files.readAllBytes(lowerFont.toPath()),new byte[]{22}),"preserve both font spellings");
  new EkaRuntime(aliased,EkaRuntime.Profile.NOKIA_E72I).prepare(null);
  check(!new File(upperBin,"ngiplaycommon.dll").exists(),"second prepare never restores platform");
  check(new File(root,".e72i-defaults-v1").delete(),"simulate old fonts without receipt");
  new EkaRuntime(aliased,EkaRuntime.Profile.NOKIA_E72I).prepare(null);
  check(e72Font.length()==3334360,"font-only upgrade still applies Chinese fonts");
  check(Files.readAllLines(config.toPath()).equals(Arrays.asList("language: 159")),"keep explicit user language");
  phone.prepare(null);
  check(phone.pendingNgage2Packages().equals(sharedPending),"5320 pending inventory remains available");
  File guarded=new File(tmp,"guarded-cleanup");
  File outside=new File(tmp,"outside-ngage");put(new File(outside,"keep.dat"),new byte[]{90});
  File linked=new File(guarded,"data/drives/rm-530/e/private/20007b39");linked.getParentFile().mkdirs();
  Files.createSymbolicLink(linked.toPath(),outside.toPath());
  File retained=new File(guarded,"data/drives/rm-530/c/sys/bin/ngiinstaller.exe");put(retained,new byte[]{91});
  String removal="data/drives/rm-530/c/sys/bin/ngiinstaller.exe\ndata/drives/rm-530/e/private/20007b39\n";
  try{
   EkaFirmwareStore.removeE72iNgage(guarded,new ByteArrayInputStream(removal.getBytes("UTF-8")));
   throw new AssertionError("symlink cleanup accepted");
  }catch(IOException expected){}
  check(retained.isFile()&&new File(outside,"keep.dat").isFile(),"preflight rejects links before deleting any file");
  check(!new File(guarded,".e72i-ngage-removed-v1").exists(),"failed cleanup has no receipt");
  for(String invalid:new String[]{"data/drives/e/sys/bin/ngiplaycommon.dll\n", "data/drives/rm-530/e/../../c/file\n",
      "data/drives/rm-530/c/resource/fonts/font.ttf\n"}){
   try{
    EkaFirmwareStore.removeE72iNgage(guarded,new ByteArrayInputStream(invalid.getBytes("UTF-8")));
    throw new AssertionError("out-of-scope cleanup accepted");
   }catch(IOException expected){}
  }
  check(linked.delete(),"remove guarded symlink fixture");
  EkaFirmwareStore.removeE72iNgage(guarded,new ByteArrayInputStream(removal.getBytes("UTF-8")));
  check(!retained.exists()&&new File(guarded,".e72i-ngage-removed-v1").isFile(),"failed removal can retry");
  System.out.println("PASS: E72i font-only preset, complete legacy N-Gage cleanup, isolation, guards, retry and 5320/QD routing");
 }
}'''
}
with tempfile.TemporaryDirectory(prefix='eka-device-host-') as temp:
    base=Path(temp)
    # Redirect the OS-owned prefix in the temporary test build only.
    alias=base/'user0'
    paths=ROOT/'app/src/main/java/com/nokia/ultra/SafeStoragePaths.java'
    STUBS['com/nokia/ultra/SafeStoragePaths.java']=paths.read_text().replace('"/data/data"',f'"{alias}"')
    sources=[]
    for name,text in STUBS.items():
        path=base/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(text);sources.append(str(path))
    for name in ['EkaRuntime.java','Nokia700AppNames.java','EkaFirmwareStore.java','InstallPackagePolicy.java','InstalledAppsRefresh.java','InstalledGameFiles.java','SisPackageRegistry.java','NgageCardInstaller.java']:
        sources.append(str(ROOT/'app/src/main/java/com/nokia/ultra'/name))
    subprocess.run([JAVAC,'-encoding','UTF-8','-d',str(base/'classes'),*sources],check=True)
    assets=base/'assets'
    assets.mkdir()
    (assets/'eka-content').symlink_to(ROOT/'app/src/main/assets/eka-content')
    (assets/'presets').symlink_to(ROOT/'app/src/standard/assets/presets')
    subprocess.run([JAVA,'-ea','-cp',str(base/'classes'),'com.nokia.ultra.EkaDeviceInstallHostTest',str(base/'real/files'),str(assets),str(alias)],check=True)
