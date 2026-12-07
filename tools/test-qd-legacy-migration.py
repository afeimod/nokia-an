#!/usr/bin/env python3
"""Compatibility checks: historical QD receipts cannot re-enable isolated user drives."""
from pathlib import Path
import os
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
HARNESS = r'''package com.nokia.ultra;
import java.io.*;import java.nio.file.*;
public final class QdLegacyMigrationHostTest {
 static int checks,contracts;
 interface Test{void run()throws Exception;}
 static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
 static void run(String name,Test test)throws Exception{test.run();contracts++;System.out.println("PASS "+name);}
 static File f(File root,String path){return new File(root,path);}
 static void put(File file,String text)throws Exception{file.getParentFile().mkdirs();Files.write(file.toPath(),text.getBytes("UTF-8"));}
 static String text(File file)throws Exception{return new String(Files.readAllBytes(file.toPath()),"UTF-8");}
 public static void main(String[] args)throws Exception{
  File base=new File(args[0]);base.mkdirs();
  run("old entrypoint never moves shared applications into isolated folders",()->{
   File root=f(base,"fresh");for(String name:new String[]{"6R21","ZHEN","mb2"})put(f(root,"data/drives/e/system/apps/"+name+"/entry.app"),name);
   EkaFirmwareStore.MigrationResult result=EkaFirmwareStore.migrateLegacyQdApps(root);
   check(result.copiedFiles==0&&!result.changed,"no forward move");check(!f(root,"data/drives/rh-29").exists(),"no active isolated user disk");
   for(String name:new String[]{"6R21","ZHEN","mb2"})check(text(f(root,"data/drives/e/system/apps/"+name+"/entry.app")).equals(name),"shared app retained "+name);
  });
  run("old completed receipt does not suppress reverse recovery and original games remain",()->{
   File root=f(base,"old-complete");f(root,".qd-legacy-apps-v1").mkdirs();put(f(root,"data/drives/rh-29/e/system/apps/mb2/save"),"old-save");
   EkaFirmwareStore.MigrationResult result=EkaFirmwareStore.migrateLegacyQdApps(root);
   check(result.copiedFiles==1,"old receipt does not skip recovery");check(text(f(root,"data/drives/e/system/apps/mb2/save")).equals("old-save"),"save now shared");check(text(f(root,".qd-isolated-drives-backup-v1/e/system/apps/mb2/save")).equals("old-save"),"original backup retained");check(f(root,".qd-legacy-apps-v1").isDirectory(),"historical receipt untouched");check(EkaFirmwareStore.migrateLegacyQdApps(root).alreadyComplete,"new receipt prevents repeated copies");
  });
  run("malformed historical receipt is ignored while malformed new receipt fails closed",()->{
   File root=f(base,"old-malformed");put(f(root,".qd-legacy-apps-v1"),"historical");put(f(root,"data/drives/rh-29/c/system/libs/a.dll"),"dependency");
   check(EkaFirmwareStore.migrateLegacyQdApps(root).copiedFiles==1,"old marker never blocks safe recovery");check(text(f(root,".qd-legacy-apps-v1")).equals("historical"),"old marker not rewritten");
   File bad=f(base,"new-malformed");put(f(bad,".qd-shared-drives-v1"),"invalid");put(f(bad,"data/drives/rh-29/e/game"),"game");
   try{EkaFirmwareStore.migrateLegacyQdApps(bad);throw new AssertionError("invalid receipt accepted");}catch(IOException expected){check(text(f(bad,"data/drives/rh-29/e/game")).equals("game"),"source safe after invalid new receipt");}
  });
  run("upper-case source and shared destination roots reuse actual existing casing",()->{
   File root=f(base,"case");put(f(root,"Data/Drives/RH-29/E/SYSTEM/APPS/6r21/Entry.APP"),"entry");put(f(root,"Data/Drives/E/System/Apps/6R21/user"),"user");
   check(EkaFirmwareStore.migrateLegacyQdApps(root).copiedFiles==1,"case merge");check(text(f(root,"Data/Drives/E/System/Apps/6R21/Entry.APP")).equals("entry"),"existing target casing reused");check(!f(root,"data").exists(),"no duplicate lower-case path");check(text(f(root,".qd-isolated-drives-backup-v1/E/SYSTEM/APPS/6r21/Entry.APP")).equals("entry"),"original case-preserved backup");
  });
  run("exclusive publication cannot overwrite a destination appearing after validation",()->{
   File root=f(base,"race");root.mkdirs();File staged=f(root,"staged");put(staged,"old");File destination=f(root,"destination");
   File racing=new File(destination.getPath()){@Override public boolean createNewFile()throws IOException{Files.write(toPath(),"new-user-file".getBytes("UTF-8"),StandardOpenOption.CREATE_NEW);return false;}};
   java.lang.reflect.Method method=EkaFirmwareStore.class.getDeclaredMethod("publishNew",File.class,File.class);method.setAccessible(true);
   check(!(Boolean)method.invoke(null,staged,racing),"existing file never opened");check(text(destination).equals("new-user-file"),"new user bytes retained");check(text(staged).equals("old"),"source stage retained");
  });
  System.out.println("QD legacy receipt compatibility: "+contracts+" contracts; "+checks+" checks passed (production Java + real host filesystem).");
 }
}'''

def main():
    home = Path(os.environ.get('NOKIA_TEST_JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
    with tempfile.TemporaryDirectory(prefix='qd-legacy-compat-') as directory:
        base = Path(directory)
        harness = base / 'com/nokia/ultra/QdLegacyMigrationHostTest.java'
        harness.parent.mkdir(parents=True)
        harness.write_text(HARNESS)
        production = [ROOT / 'app/src/main/java/com/nokia/ultra' / name for name in [
            'EkaFirmwareStore.java', 'InstallPackagePolicy.java', 'NgageCardInstaller.java', 'SafeStoragePaths.java']]
        subprocess.run([str(home / 'bin/javac'), '-encoding', 'UTF-8', '-d', str(base / 'classes'), str(harness), *map(str, production)], check=True)
        subprocess.run([str(home / 'bin/java'), '-ea', '-cp', str(base / 'classes'), 'com.nokia.ultra.QdLegacyMigrationHostTest', str(base / 'files')], check=True)

if __name__ == '__main__':
    main()
