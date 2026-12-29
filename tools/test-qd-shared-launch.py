#!/usr/bin/env python3
"""Execute production EkaRuntime/FirmwareStore on host FS with an explicit fake JNI boundary.
This checks shared-drive boot prerequisites and exact UID routing, not Android game compatibility.
"""
from pathlib import Path
import ast
import os
import shutil
import subprocess
import tempfile
import time
import hashlib

ROOT = Path(__file__).resolve().parents[1]
# Reuse only fixture source strings. Do not execute the other test's top-level runner.
fixture = ast.parse((ROOT / 'tools/test-eka-device-install.py').read_text())
STUBS = next(ast.literal_eval(node.value) for node in fixture.body
             if isinstance(node, ast.Assign) and any(isinstance(t, ast.Name) and t.id == 'STUBS' for t in node.targets))
STUBS.pop('com/nokia/ultra/EkaDeviceInstallHostTest.java')
STUBS['com/github/eka2l1/emu/Emulator.java'] = r'''package com.github.eka2l1.emu;
public class Emulator {
 public static boolean initialized; public static String root,firmware;public static int launches,lastUid,initializes;
 public static boolean isInitialized(){return initialized;}
 public static void initialize(android.content.Context context,String directory){
  root=directory;initializes++;
  try {
   String metadata=new String(java.nio.file.Files.readAllBytes(new java.io.File(root,"data/devices.yml").toPath()),"UTF-8");
   if(!metadata.contains("isolated-drives: false"))throw new AssertionError("shared metadata must precede native initialization");
   if(!new java.io.File(root,"data/drives/e/system/apps/qdgame/qdgame.app").isFile())throw new AssertionError("QD entry must be merged before native initialization");
   if(!new java.io.File(root,"data/drives/c/system/libs/qddependency.dll").isFile())throw new AssertionError("old QD dependency must precede native initialization");
   if(!new java.io.File(root,"data/drives/c/system/libs/shareddependency.dll").isFile())throw new AssertionError("preexisting shared dependency must stay visible");
  } catch(java.io.IOException error){throw new AssertionError(error);}
  initialized=true;
 }
 public static void selectFirmware(String code){firmware=code;}
 public static boolean isFirmwareSelected(String code){return code.equals(firmware);}
 public static boolean closeSessionNative(){return true;}
 public static String[] getDeviceFirmwareCodes(){return new String[]{"rm-409","rh-29"};}
 public static int installDevice(String p,String r,boolean a,boolean b){throw new AssertionError("unexpected device install");}
 public static boolean legacy;public static int scale;
 public static boolean setRenderScale(int n){scale=n;return !legacy;}
 public static int[] getRenderBufferSize(){return legacy?null:new int[]{176*scale,208*scale};}
 public static void updateAppSetting(int uid){}
 public static void launchApp(int uid){launches++;lastUid=uid;}
 public static int installApp(String p){return 0;}
 public static String[] getPackages(){return new String[0];}
 public static void uninstallPackage(int uid,int index){throw new AssertionError("No SIS fixture package");}
 public static android.graphics.Bitmap getAppIcon(long uid){return null;}
 public static String[] getApps(){return new String[]{"3735928559","QD title differs from entry"};}
}'''
STUBS['com/nokia/ultra/QdSharedLaunchHostTest.java'] = r'''package com.nokia.ultra;
import java.io.*;import java.nio.file.*;import java.security.*;import java.util.*;
import com.github.eka2l1.emu.Emulator;
public class QdSharedLaunchHostTest {
 static int checks,contracts;
 interface Test{void run()throws Exception;}
 static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
 static void run(String name,Test test)throws Exception{test.run();contracts++;System.out.println("PASS "+name);}
 static File f(File base,String relative){return new File(base,relative);}
 static void put(File file,String text)throws Exception{file.getParentFile().mkdirs();Files.write(file.toPath(),text.getBytes("UTF-8"));}
 static String text(File file)throws Exception{return new String(Files.readAllBytes(file.toPath()),"UTF-8");}
 static boolean receipt(File root){return f(root,".qd-shared-drives-v1").isDirectory();}
 static File old(File root,String path){return f(root,"data/drives/rh-29/"+path);}
  static File saved(File root,String path){return f(root,".qd-isolated-drives-backup-v1/"+path);}
 static File shared(File root,String path){return f(root,"data/drives/"+path);}
 static List<File> files(File root)throws Exception{List<File> result=new ArrayList<>();if(root.exists())try(java.util.stream.Stream<Path> paths=Files.walk(root.toPath())){paths.filter(Files::isRegularFile).forEach(p->result.add(p.toFile()));}return result;}
 static void failure(File root)throws Exception{try{EkaFirmwareStore.migrateQdSharedDrives(root);throw new AssertionError("expected migration failure");}catch(IOException expected){check(!receipt(root),"failed copy has no receipt");}}
 static String digest(String value)throws Exception{StringBuilder b=new StringBuilder();for(byte x:MessageDigest.getInstance("SHA-256").digest(value.getBytes("UTF-8")))b.append(String.format(Locale.ROOT,"%02x",x&255));return b.toString();}
 static byte[] aif(int uid){byte[] b={0x37,0,0,0x10,0x38,0x3a,0,0x10,0,0,0,0};for(int i=0;i<4;i++)b[8+i]=(byte)(uid>>>(8*i));return b;}
  static File pending(File root,String relative,String content)throws Exception{
   File txn=f(root,".qd-shared-drive-pending-v1/copy-"+UUID.randomUUID());txn.mkdirs();put(f(txn,"content"),content);
   try(DataOutputStream out=new DataOutputStream(new FileOutputStream(f(txn,"record")))){out.writeUTF(relative);out.writeUTF(digest(content));}f(txn,"ready").mkdir();return txn;
  }
 public static void main(String[] args)throws Exception{
  if(args[0].equals("migration-only")){EkaFirmwareStore.migrateQdSharedDrives(new File(args[1]));return;}
   File base=new File(args[0]);base.mkdirs();File assets=new File(args[1]);
  run("empty upgrade uses shared roots without inventing isolated folders or reversing the legacy move",()->{
   File root=f(base,"empty");put(shared(root,"e/system/apps/6R21/a.app"),"existing-shared-game");
   EkaFirmwareStore.MigrationResult result=EkaFirmwareStore.migrateQdSharedDrives(root);
   check(!result.changed&&result.copiedFiles==0&&receipt(root),"empty safe merge completes");
   check(!old(root,"").exists(),"no rh-29 user root created");
   check(text(shared(root,"e/system/apps/6R21/a.app")).equals("existing-shared-game"),"legacy shared application never moved away");
   check(EkaFirmwareStore.migrateLegacyQdApps(root).alreadyComplete,"old entrypoint cannot reverse the merge");
  });
  run("all isolated drives merge while original games saves and historical receipts survive",()->{
   File root=f(base,"all");f(root,".qd-legacy-apps-v1").mkdirs();
   put(old(root,"c/system/libs/dependency.dll"),"qd-dependency");put(old(root,"d/temp/session.dat"),"temporary-state");put(old(root,"e/system/apps/qdgame/game.app"),"game");put(old(root,"e/system/apps/qdgame/save.dat"),"save");
   put(shared(root,"c/system/libs/shared.dll"),"shared");
   EkaFirmwareStore.MigrationResult result=EkaFirmwareStore.migrateQdSharedDrives(root);
   check(result.copiedFiles==4&&result.preservedConflicts==0,"all drive files copied");
   for(String relative:new String[]{"c/system/libs/dependency.dll","d/temp/session.dat","e/system/apps/qdgame/game.app","e/system/apps/qdgame/save.dat"})check(text(saved(root,relative)).equals(text(shared(root,relative))),"source retained and verified "+relative);
   check(text(shared(root,"c/system/libs/shared.dll")).equals("shared"),"existing shared dependency retained");
   check(f(root,".qd-legacy-apps-v1").isDirectory()&&receipt(root),"historical receipt retained with new receipt");
   check(EkaFirmwareStore.migrateQdSharedDrives(root).alreadyComplete,"second merge no-op");
  });
  run("same files deduplicate and conflicts retain shared bytes plus content-addressed old bytes",()->{
   File root=f(base,"conflict");put(old(root,"e/system/apps/QD/SAVE.DAT"),"old-save");put(shared(root,"e/System/Apps/qd/save.dat"),"shared-save");put(old(root,"e/system/apps/QD/same.dat"),"same");put(shared(root,"e/System/Apps/qd/SAME.DAT"),"same");
   EkaFirmwareStore.MigrationResult result=EkaFirmwareStore.migrateQdSharedDrives(root);
   check(result.preservedConflicts==1&&result.copiedFiles==1,"one archive only");
   check(text(shared(root,"e/System/Apps/qd/save.dat")).equals("shared-save"),"active shared file wins");
   File archive=f(root,".qd-shared-drive-conflicts/e/system/apps/QD/SAVE.DAT."+digest("old-save"));
   check(text(archive).equals("old-save"),"old conflicting bytes archived outside guest drives");
   check(text(saved(root,"e/system/apps/QD/SAVE.DAT")).equals("old-save"),"old source archived intact");
   check(!shared(root,"e/system").exists(),"target casing reused without aliases");
  });
  run("file-directory conflicts preserve every source leaf and active destination node",()->{
   File root=f(base,"types");put(old(root,"c/system/libs/a.dll"),"old-a");put(shared(root,"c/system/libs"),"shared-file");put(old(root,"e/config"),"old-config");put(shared(root,"e/config/user.txt"),"shared-config");
   EkaFirmwareStore.MigrationResult result=EkaFirmwareStore.migrateQdSharedDrives(root);
   check(result.preservedConflicts==2,"both collisions archived");check(files(f(root,".qd-shared-drive-conflicts")).size()==2,"both original leaves retained separately");
   check(text(shared(root,"c/system/libs")).equals("shared-file")&&text(shared(root,"e/config/user.txt")).equals("shared-config"),"active nodes unchanged");check(text(saved(root,"c/system/libs/a.dll")).equals("old-a"),"source subtree archived intact");
  });
  run("partial failure leaves sources intact and safely retries after alias resolution",()->{
   File root=f(base,"retry");put(old(root,"e/a"),"first");put(old(root,"e/z"),"later");put(shared(root,"e/z"),"shared-one");put(shared(root,"e/Z"),"shared-two");failure(root);
   check(text(shared(root,"e/a")).equals("first")&&text(old(root,"e/a")).equals("first"),"partial durable copy and source both intact");check(text(old(root,"e/z")).equals("later"),"failed leaf intact");
   Files.move(shared(root,"e/Z").toPath(),shared(root,"e/user-backup").toPath());
   check(EkaFirmwareStore.migrateQdSharedDrives(root).preservedConflicts==1&&receipt(root),"retry completes idempotently");check(text(shared(root,"e/user-backup")).equals("shared-two"),"user backup preserved");
  });
  run("symlink sources and destinations never redirect migration writes",()->{
   File outside=f(base,"outside");put(f(outside,"secret"),"outside");File root=f(base,"symlink-source");old(root,"e").mkdirs();Files.createSymbolicLink(old(root,"e/escape").toPath(),outside.toPath());failure(root);check(text(f(outside,"secret")).equals("outside"),"external source untouched");
   File target=f(base,"symlink-target");put(old(target,"c/system/a"),"source");shared(target,"c").mkdirs();Files.createSymbolicLink(shared(target,"c/system").toPath(),outside.toPath());failure(target);check(!f(outside,"a").exists()&&text(old(target,"c/system/a")).equals("source"),"no external write or source deletion");
  });
  run("occupied archive never overwrites and retry retains all versions",()->{
   File root=f(base,"occupied");put(old(root,"e/save"),"old");put(shared(root,"e/save"),"active");File archive=f(root,".qd-shared-drive-conflicts/e/save."+digest("old"));put(archive,"occupied");failure(root);
   check(text(archive).equals("occupied")&&text(old(root,"e/save")).equals("old")&&text(shared(root,"e/save")).equals("active"),"all three versions untouched");
   Files.move(archive.toPath(),f(archive.getParentFile(),"user-backup").toPath());check(EkaFirmwareStore.migrateQdSharedDrives(root).preservedConflicts==1,"archive retry");check(text(archive).equals("old"),"correct source archive");
  });
  run("ready transactions recover absent and empty reservations while preserving ambiguous empty versions",()->{
    for(boolean empty:new boolean[]{false,true}){
     File root=f(base,"ready-"+empty);put(old(root,"e/game.app"),"complete-game");shared(root,"e").mkdirs();File txn=pending(root,"data/drives/e/game.app","complete-game");if(empty)put(shared(root,"e/game.app"),"");
     EkaFirmwareStore.migrateQdSharedDrives(root);check(text(shared(root,"e/game.app")).equals("complete-game"),"complete stage recovered");check(text(saved(root,"e/game.app")).equals("complete-game")&&!old(root,"").exists(),"source archived after recovery");check(!txn.exists()&&receipt(root),"pending retired only after full publication");
     if(empty){File copy=f(root,".qd-shared-drive-empty-recovery-v1/"+txn.getName());check(copy.isFile()&&copy.length()==0,"ambiguous legitimate empty version retained outside guest drives");}
    }
   });
   run("ready transaction preserves a nonempty user destination and verifies already-renamed files",()->{
    File root=f(base,"pending-user");put(old(root,"e/game.app"),"old-game");put(shared(root,"e/game.app"),"new-user-game");File txn=pending(root,"data/drives/e/game.app","old-game");
    EkaFirmwareStore.migrateQdSharedDrives(root);check(text(shared(root,"e/game.app")).equals("new-user-game"),"nonempty user game wins");check(text(f(root,".qd-shared-drive-conflicts/e/game.app."+digest("old-game"))).equals("old-game"),"old bytes separately archived");check(!txn.exists(),"superseded stage retired");
    File renamed=f(base,"pending-renamed");put(old(renamed,"e/game.app"),"game");put(shared(renamed,"e/game.app"),"game");File done=pending(renamed,"data/drives/e/game.app","game");Files.delete(f(done,"content").toPath());EkaFirmwareStore.migrateQdSharedDrives(renamed);check(receipt(renamed)&&!done.exists(),"rename-before-cleanup interruption resumes");
   });
   run("ready-first retirement resumes every cleanup interruption and validates all entries before deletion",()->{
     for(int removed=0;removed<4;removed++){
      File root=f(base,"cleanup-"+removed);put(old(root,"e/game.app"),"old-game");put(shared(root,"e/game.app"),"new-user-game");File txn=pending(root,"data/drives/e/game.app","old-game");String[] names={"ready","content","record"};for(int i=0;i<removed;i++)Files.delete(f(txn,names[i]).toPath());
      EkaFirmwareStore.migrateQdSharedDrives(root);check(receipt(root)&&!txn.exists(),"retirement interruption resumes at step "+removed);check(text(shared(root,"e/game.app")).equals("new-user-game"),"user destination survives cleanup step "+removed);check(text(saved(root,"e/game.app")).equals("old-game")&&text(f(root,".qd-shared-drive-conflicts/e/game.app."+digest("old-game"))).equals("old-game"),"original and conflict retained after cleanup step "+removed);
     }
     for(boolean wrongType:new boolean[]{false,true}){
      File root=f(base,"cleanup-invalid-"+wrongType);put(old(root,"e/game.app"),"old-game");put(shared(root,"e/game.app"),"new-user-game");File txn=pending(root,"data/drives/e/game.app","old-game");if(wrongType){Files.delete(f(txn,"record").toPath());f(txn,"record").mkdir();}else put(f(txn,"unexpected"),"user-data");failure(root);
      check(f(txn,"ready").isDirectory()&&text(f(txn,"content")).equals("old-game"),"all transaction entries validated before cleanup");check(text(shared(root,"e/game.app")).equals("new-user-game")&&text(old(root,"e/game.app")).equals("old-game"),"invalid cleanup leaves both originals intact");
     }
    });
    run("invalid or incomplete ready records cannot publish completion or overwrite paths",()->{
    File bad=f(base,"pending-missing");put(old(bad,"e/game.app"),"game");shared(bad,"e").mkdirs();File txn=pending(bad,"data/drives/e/game.app","game");Files.delete(f(txn,"content").toPath());failure(bad);check(text(old(bad,"e/game.app")).equals("game"),"missing-stage failure retains original");
    File corrupt=f(base,"pending-corrupt");put(old(corrupt,"e/game.app"),"game");shared(corrupt,"e").mkdirs();File corruptTxn=pending(corrupt,"data/drives/e/game.app","game");put(f(corruptTxn,"content"),"partial");failure(corrupt);check(!shared(corrupt,"e/game.app").exists(),"corrupt stage not published");
    File escape=f(base,"pending-escape");put(old(escape,"e/game.app"),"game");pending(escape,"../outside","game");failure(escape);check(!f(base,"outside").isFile(),"record traversal rejected");
    File alias=f(base,"pending-case");put(old(alias,"e/game.app"),"game");put(shared(alias,"e/game.app"),"one");put(shared(alias,"e/GAME.APP"),"two");pending(alias,"data/drives/e/game.app","game");failure(alias);check(text(shared(alias,"e/game.app")).equals("one")&&text(shared(alias,"e/GAME.APP")).equals("two"),"duplicate case aliases never overwritten");
    File link=f(base,"pending-link");put(old(link,"e/game.app"),"game");shared(link,"e").mkdirs();File linked=pending(link,"data/drives/e/game.app","game");Files.delete(f(linked,"content").toPath());File external=f(base,"outside-stage");put(external,"game");Files.createSymbolicLink(f(linked,"content").toPath(),external.toPath());failure(link);check(text(external).equals("game"),"linked stage rejected");
   });
   run("whole original archive never overwrites occupied backups and resumes both rename windows",()->{
    File root=f(base,"backup-occupied");put(old(root,"e/game"),"game");put(f(root,".qd-isolated-drives-backup-v1/user"),"backup-user");failure(root);check(text(old(root,"e/game")).equals("game")&&text(f(root,".qd-isolated-drives-backup-v1/user")).equals("backup-user"),"occupied archive preserves both roots");Files.move(f(root,".qd-isolated-drives-backup-v1").toPath(),f(root,"user-backup").toPath());EkaFirmwareStore.migrateQdSharedDrives(root);check(text(saved(root,"e/game")).equals("game")&&text(f(root,"user-backup/user")).equals("backup-user"),"archive collision resolves without loss");
    File reserved=f(base,"archive-reserved");put(old(reserved,"e/game"),"game");put(old(reserved,"extra/original"),"extra");f(reserved,".qd-isolated-archive-pending-v1/ready").mkdirs();f(reserved,".qd-isolated-drives-backup-v1").mkdirs();EkaFirmwareStore.migrateQdSharedDrives(reserved);check(receipt(reserved)&&text(saved(reserved,"extra/original")).equals("extra")&&!old(reserved,"").exists(),"reserved archive resumes as complete original root");
    File moved=f(base,"archive-renamed");put(saved(moved,"e/game"),"game");put(shared(moved,"e/game"),"game");f(moved,".qd-isolated-archive-pending-v1/ready").mkdirs();EkaFirmwareStore.migrateQdSharedDrives(moved);check(receipt(moved)&&text(saved(moved,"e/game")).equals("game"),"rename-before-marker resumes");
   });
   run("QD metadata migration changes only isolation and preserves other devices comments and CRLF",()->{
   String before="RM-409:\r\n  model: keep\r\n  isolated-drives: false\r\nRH-29:\r\n  platver: epoc6\r\n  machine-uid: 270512817\r\n  model: Custom QD\r\n  isolated-drives: true # old host choice\r\n  custom: preserve\r\nOTHER:\r\n  isolated-drives: true\r\n";
   String after=EkaFirmwareStore.withQdDevice(before);check(after.equals(before.replace("true # old host choice","false # old host choice")),"only targeted field changed");check(EkaFirmwareStore.withQdDevice(after).equals(after),"metadata idempotent");
   check(EkaFirmwareStore.withQdDevice("RH-29:\n  platver: epoc6\n  machine-uid: 270512817\n").contains("isolated-drives: false"),"missing isolation defaults explicitly to shared");
   for(String bad:new String[]{"RH-29:\n  platver: epoc93fp2\n  machine-uid: 270512817\n","RH-29:\n  platver: epoc6\n  machine-uid: 1\n","RH-29:\n  platver: epoc6\n  machine-uid: 270512817\n  isolated-drives: true\n  isolated-drives: false\n"})try{EkaFirmwareStore.withQdDevice(bad);throw new AssertionError("conflicting identity accepted");}catch(IOException expected){check(true,"invalid identity rejected");}
  });
  run("actual runtime prepares shared system dependencies before JNI then passes exact unsigned UID bits",()->{
   File tmp=f(base,"runtime"),root=f(tmp,"eka");String meta="RM-409:\n  model: Original 5320\n  platver: epoc93fp2\n  firmcode: RM-409\n  machine-uid: 536926810\n  isolated-drives: false\n"+EkaFirmwareStore.QD_METADATA.replace("isolated-drives: false","isolated-drives: true");put(f(root,"data/devices.yml"),meta);
   f(root,".qd-legacy-apps-v1").mkdirs();put(shared(root,"c/system/libs/shareddependency.dll"),"shared");put(old(root,"c/system/libs/qddependency.dll"),"qd");put(old(root,"e/system/apps/qdgame/qdgame.app"),"entry");File aif=old(root,"e/system/apps/qdgame/qdgame.aif");aif.getParentFile().mkdirs();Files.write(aif.toPath(),aif(0xdeadbeef));
   android.content.Context context=new android.content.Context(tmp,assets);EkaRuntime qd=new EkaRuntime(context,EkaRuntime.Profile.NGAGE_QD);qd.prepare(null);
   check(Emulator.initializes==1&&"rh-29".equals(Emulator.firmware),"only matching QD firmware selected");
   for(boolean oldCore:new boolean[]{false,true}){
    Emulator.legacy=oldCore;
    for(int n:new int[]{2,3,4,1,4}){
     check(qd.setRenderScale(n)==!oldCore&&qd.usesNativeRenderScale()==!oldCore,"scale interface selection");
     int[] size=qd.usesNativeRenderScale()?qd.getRenderBufferSize():qd.getProfile().defaultBufferSize(n);
     check(Arrays.equals(size,new int[]{176*n,208*n}),"QD native or fallback size");
    }
   }
   for(char d:new char[]{'c','d','e'})check(qd.driveRoot(d).equals(shared(root,String.valueOf(d))),"shared runtime drive "+d);
   check(qd.driveRoot('z').equals(f(root,"data/drives/z/rh-29")),"QD ROM Z remains device-specific");check(qd.packageRegistryDirectory().equals(shared(root,"c/sys/install/sisregistry")),"shared uninstall registry");
   check(text(saved(root,"e/system/apps/qdgame/qdgame.app")).equals("entry")&&!old(root,"").exists(),"old source archived outside guest drives before prepare");check(!new String(Files.readAllBytes(f(root,"data/devices.yml").toPath()),"UTF-8").contains("isolated-drives: true"),"native metadata shared");
   List<EkaRuntime.App> apps=qd.apps();check(apps.size()==1&&apps.get(0).unsignedUid()==0xdeadbeefL,"native UID and caption preserved");qd.launch(apps.get(0));check(Emulator.lastUid==0xdeadbeef&&Emulator.launches==1,"App path exact native UID bits");qd.launchUid(0x80000001);check(Emulator.lastUid==0x80000001&&Emulator.launches==2,"shortcut UID path not title/entry inference");
   EkaRuntime phone=new EkaRuntime(context,EkaRuntime.Profile.NOKIA_5320);phone.prepare(null);check(phone.driveRoot('e').equals(qd.driveRoot('e')),"S60v3 and QD share upstream E root");check(phone.driveRoot('z').equals(f(root,"data/drives/z/rm-409")),"S60v3 retains its ROM Z");
   try{qd.launchUid(0xdeadbeef);throw new AssertionError("stale QD firmware launch");}catch(IllegalStateException expected){check(Emulator.launches==2,"stale worker rejected before JNI");}
  });
  System.out.println("QD shared/launch: "+contracts+" contracts; "+checks+" checks passed (production Java, host filesystem, fake JNI only). No device game-launch claim.");
 }
}'''

def main():
    home = Path(os.environ.get('NOKIA_TEST_JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
    javac = str(home / 'bin/javac')
    java = str(home / 'bin/java')
    assert Path(javac).is_file() and Path(java).is_file(), 'specified JDK required'
    with tempfile.TemporaryDirectory(prefix='qd-shared-launch-') as directory:
        base = Path(directory)
        sources = []
        for name, source in STUBS.items():
            target = base / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(source)
            sources.append(str(target))
        sources.extend(str(ROOT / 'app/src/main/java/com/nokia/ultra' / name) for name in [
            'EkaRuntime.java', 'Nokia700AppNames.java', 'EkaFirmwareStore.java', 'InstallPackagePolicy.java',
            'InstalledAppsRefresh.java', 'InstalledGameFiles.java', 'SisPackageRegistry.java', 'NgageCardInstaller.java', 'SafeStoragePaths.java'])
        subprocess.run([javac, '-encoding', 'UTF-8', '-d', str(base / 'classes'), *sources], check=True)
        command = [java, '-ea', '-cp', str(base / 'classes'), 'com.nokia.ultra.QdSharedLaunchHostTest']
        assets = base / 'assets'
        assets.mkdir()
        (assets / 'eka-content').symlink_to(ROOT / 'app/src/main/assets/eka-content')
        (assets / 'presets').symlink_to(ROOT / 'app/src/standard/assets/presets')
        subprocess.run([*command, str(base / 'files'), str(assets)], check=True)
        # Exercise an actual process kill during the real production copy, with no migration mock.
        crash = base / 'crash'
        source = crash / 'data/drives/rh-29/e/game.app'
        source.parent.mkdir(parents=True)
        with source.open('wb') as stream:
            stream.truncate(256 * 1024 * 1024)
        process = subprocess.Popen([*command, 'migration-only', str(crash)])
        interrupted = False
        deadline = time.monotonic() + 30
        try:
            while process.poll() is None and time.monotonic() < deadline:
                stages = list((crash / '.qd-shared-drive-pending-v1').glob('copy-*/content'))
                if stages and 0 < stages[0].stat().st_size < source.stat().st_size:
                    active = crash / 'data/drives/e/game.app'
                    assert not active.exists(), 'partial bytes must never be written into active destination'
                    process.kill()
                    interrupted = True
                    break
                time.sleep(.001)
            assert interrupted, 'must observe and kill real production staged copy'
        finally:
            if process.poll() is None:
                process.kill()
            process.wait()
        assert source.is_file() and not (crash / '.qd-shared-drives-v1').exists()
        subprocess.run([*command, 'migration-only', str(crash)], check=True)
        active = crash / 'data/drives/e/game.app'
        backup = crash / '.qd-isolated-drives-backup-v1/e/game.app'
        def digest(path):
            result = hashlib.sha256()
            with path.open('rb') as stream:
                for chunk in iter(lambda: stream.read(1024 * 1024), b''):
                    result.update(chunk)
            return result.digest()
        assert active.stat().st_size == 256 * 1024 * 1024 and digest(active) == digest(backup)
        assert not source.exists() and (crash / '.qd-shared-drives-v1').is_dir()
        print('PASS real SIGKILL during staged production copy; restart verifies full active/archive bytes')

if __name__ == '__main__':
    main()
