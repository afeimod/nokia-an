#!/usr/bin/env python3
"""Execute real bounded ZIP recognition and non-destructive QD card publication on host Java."""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JAVAC = shutil.which('javac') or '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64/bin/javac'
JAVA = str(Path(JAVAC).with_name('java'))
HARNESS = r'''package com.nokia.ultra;
import java.io.*; import java.nio.file.*; import java.util.*; import java.util.zip.*;
public class NgageArchiveHostTest {
 static int checks;
 static void check(boolean value,String msg){checks++;if(!value)throw new AssertionError(msg);}
 static void put(File f,int value)throws Exception{f.getParentFile().mkdirs();Files.write(f.toPath(),new byte[]{(byte)value});}
 static void content(File f,int value)throws Exception{check(f.isFile() && Arrays.equals(Files.readAllBytes(f.toPath()),new byte[]{(byte)value}),"content "+f);}
 static File zip(File base,String name,String... entries)throws Exception{
  File target=new File(base,name);try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(target))){
   for(int i=0;i<entries.length;i++){z.putNextEntry(new ZipEntry(entries[i]));if(!entries[i].endsWith("/"))z.write(i+1);z.closeEntry();}
  }return target;
 }
 static File drive(File base,String name)throws Exception{File f=new File(base,name);check(f.mkdir(),"mkdir");return f;}
 static void install(File archive,File stage,File drive)throws Exception{
  try(InstallPackagePolicy.Plan p=InstallPackagePolicy.prepare(archive,stage,null)){
   check(p.kind==InstallPackagePolicy.Kind.NGAGE_CARD,"card recognized");NgageCardInstaller.install(p.payload,drive);
  }
 }
 static void reject(File archive,File stage,File drive)throws Exception{
  try{install(archive,stage,drive);throw new AssertionError("accepted "+archive);}catch(IOException expected){checks++;}
 }
 static void noStage(File base){for(File f:base.listFiles())check(!f.getName().startsWith(".eka-install-"),"staging cleaned");}
 public static void main(String[] args)throws Exception{
  File base=new File(args[0]);check(base.mkdir(),"base");
  // System has semantic E-root placement; preserve all resources and multiple games, no wrappers.
  File e=drive(base,"system-case");new File(e,"sYsTeM/aPpS").mkdirs();
  File first=zip(base,"system.zip","download/title/SYSTEM/APPS/A/a.app","download/title/SYSTEM/APPS/B/b.app",
   "download/title/SYSTEM/LIBS/shared.dll","download/ignored/apps/ignored/i.app","download/title/readme.txt");
  install(first,base,e);
  content(new File(e,"sYsTeM/aPpS/A/a.app"),1);content(new File(e,"sYsTeM/aPpS/B/b.app"),2);
  content(new File(e,"sYsTeM/LIBS/shared.dll"),3);check(!new File(e,"System").exists(),"no duplicate System casing");
  check(!new File(e,"sYsTeM/aPpS/ignored").exists(),"System priority over loose apps");
  check(!new File(e,"download").exists(),"wrapper discarded");
  install(first,base,e);content(new File(e,"sYsTeM/aPpS/A/a.app"),1);

  // System recognition is independent of apps/native one-game AIF limitations.
  File libs=drive(base,"libs-only");install(zip(base,"libs.zip","wrapped/System/libs/x.dll"),base,libs);
  content(new File(libs,"System/libs/x.dll"),1);
  File direct=drive(base,"direct-system");put(new File(direct,"System/apps/one/a.app"),6);
  File directE=drive(base,"direct-e");install(new File(direct,"System"),base,directE);
  content(new File(directE,"System/apps/one/a.app"),6);

  // No System: all apps roots are merged under E:/system/apps, with existing casing inherited.
  File fallback=drive(base,"fallback");new File(fallback,"SYSTEM/Apps").mkdirs();
  File multi=zip(base,"apps.zip","wrap/one/APPS/G1/one.app","other/two/apps/G2/two.app");
  install(multi,base,fallback);
  content(new File(fallback,"SYSTEM/Apps/G1/one.app"),1);content(new File(fallback,"SYSTEM/Apps/G2/two.app"),2);
  File fresh=drive(base,"fresh-fallback");install(multi,base,fresh);
  content(new File(fresh,"system/apps/G1/one.app"),1);content(new File(fresh,"system/apps/G2/two.app"),2);
  check(!new File(fresh,"System").exists(),"fallback default lowercase system");

  // Several wrapped System trees also merge; different games must not be silently discarded.
  File systems=drive(base,"systems");install(zip(base,"systems.zip","one/System/apps/a/a.app","two/system/apps/b/b.app"),base,systems);
  content(new File(systems,"System/apps/a/a.app"),1);content(new File(systems,"System/apps/b/b.app"),2);

  // Conflicting incoming mappings and target files are rejected BEFORE publishing any file.
  File incoming=drive(base,"incoming-conflict");reject(zip(base,"collision.zip","one/apps/same/a.app","two/apps/SAME/A.APP"),base,incoming);
  check(incoming.list().length==0,"incoming conflict is atomic");
  File target=drive(base,"target-conflict");put(new File(target,"system/apps/game/save.dat"),99);
  File conflict=zip(base,"target-conflict.zip","System/apps/new/new.app","System/apps/game/save.dat");
  reject(conflict,base,target);content(new File(target,"system/apps/game/save.dat"),99);
  check(!new File(target,"system/apps/new").exists(),"preflight prevents partial install");
  File caseConflict=drive(base,"case-conflict");new File(caseConflict,"System").mkdir();new File(caseConflict,"SYSTEM").mkdir();
  reject(first,base,caseConflict);check(caseConflict.list().length==2,"ambiguous existing case preserved");
  File parentFile=drive(base,"parent-file");put(new File(parentFile,"System"),42);reject(first,base,parentFile);content(new File(parentFile,"System"),42);

  // ZipSlip, Windows paths, duplicate normalization, corrupt/truncated data never touch E:.
  File safe=drive(base,"safe");
  for(String bad:new String[]{"../escape","/absolute","C:/outside","a/../System/x","a\\..\\escape","a//System/x"})
   reject(zip(base,"bad-"+checks+".zip",bad,"System/apps/new/a.app"),base,safe);
  reject(zip(base,"duplicate.zip","System/apps/x/a.app","System/apps/x\\a.app"),base,safe);
  File original=zip(base,"valid.zip","System/apps/x/a.app");byte[] bytes=Files.readAllBytes(original.toPath());
  File truncated=new File(base,"truncated.zip");Files.write(truncated.toPath(),Arrays.copyOf(bytes,bytes.length-20));reject(truncated,base,safe);
  check(safe.list().length==0,"invalid archives cannot publish");check(!new File(base.getParentFile(),"escape").exists(),"no traversal output");

  // Host symlinks (including an internal symlink) are not accepted as archive data or targets.
  File outside=drive(base,"outside");File linked=drive(base,"linked");Files.createSymbolicLink(new File(linked,"system").toPath(),outside.toPath());
  reject(linked,base,safe);check(outside.list().length==0,"source link untouched");
  File targetLink=drive(base,"target-link");Files.createSymbolicLink(new File(targetLink,"System").toPath(),outside.toPath());
  reject(first,base,targetLink);check(outside.list().length==0,"target link untouched");
  File inner=drive(base,"internal-link");File real=new File(inner,"real");real.mkdir();Files.createSymbolicLink(new File(inner,"System").toPath(),real.toPath());
  reject(first,base,inner);check(real.list().length==0,"internal alias rejected");

  // Android OS root aliases are normalized once. Ordinary children are then checked as plain paths.
   for(String layout:new String[]{"data/data","storage/emulated/0"}){
    File realRoot=new File(base,"real-"+checks);check(realRoot.mkdir(),"real Android root");
    File aliasRoot=new File(base,"android-"+checks+"/"+layout);aliasRoot.getParentFile().mkdirs();
    Files.createSymbolicLink(aliasRoot.toPath(),realRoot.toPath());
    File privateE=new File(aliasRoot,"com.nokia.ultra/files/eka/data/drives/rh-29/e");privateE.mkdirs();
    File normalized=SafeStoragePaths.normalizeUnder(aliasRoot,privateE);
    check(normalized.equals(privateE.getCanonicalFile()),"OS alias normalized");
    install(first,base,normalized);content(new File(normalized,"System/APPS/A/a.app"),1);
    File malicious=new File(privateE,"System/inside");
    Files.createSymbolicLink(malicious.toPath(),new File(normalized,"System/APPS").toPath());
    try{SafeStoragePaths.normalizeUnder(aliasRoot,malicious);throw new AssertionError("internal child alias accepted");}catch(IOException expected){checks++;}
    try{SafeStoragePaths.child(normalized,new File(normalized,"../escape"));throw new AssertionError("child traversal");}catch(IOException expected){checks++;}
    try{SafeStoragePaths.normalize(aliasRoot);throw new AssertionError("arbitrary selected symlink root trusted");}catch(IOException expected){checks++;}
   }

   // Case collisions and expanded/source size caps remain enforced.
   reject(zip(base,"zip-case.zip","System/apps/x/a.app","SYSTEM/apps/y/b.app"),base,safe);
   File oversized=drive(base,"oversized");File huge=new File(oversized,"System/apps/huge/huge.app");huge.getParentFile().mkdirs();
   try(RandomAccessFile sparse=new RandomAccessFile(huge,"rw")){sparse.setLength(InstallPackagePolicy.MAX_ENTRY_BYTES+1);}
   reject(oversized,base,safe);check(safe.list().length==0,"oversize never publishes");

   // N-Gage2 publishing retains the original and refuses duplicate/case-alias pending containers.
  File ng2=drive(base,"ng2");File raw=new File(base,"Title.n-gage");put(raw,13);
  File published=InstallPackagePolicy.importNgage2(raw,ng2);content(published,13);content(raw,13);
  try{InstallPackagePolicy.importNgage2(raw,ng2);throw new AssertionError("ng2 overwrite");}catch(IOException expected){checks++;}
  check(published.getParentFile().list().length==1,"no dangling ng2 temp");
  noStage(base);System.out.println("PASS: "+checks+" checks: wrapped/multiple System/apps, E-root routing/case reuse, merge and overwrite preflight, ZipSlip/truncation, symlink safety, ng2 durable copy");
 }
}'''
with tempfile.TemporaryDirectory(prefix='eka-card-archive-') as tmp:
    work = Path(tmp)
    harness = work / 'NgageArchiveHostTest.java'
    harness.write_text(HARNESS)
    src = ROOT / 'app/src/main/java/com/nokia/ultra'
    subprocess.run([JAVAC, '-encoding', 'UTF-8', '-d', str(work / 'classes'), str(harness),
                    str(src / 'InstallPackagePolicy.java'), str(src / 'NgageCardInstaller.java'),
                    str(src / 'SafeStoragePaths.java')], check=True)
    subprocess.run([JAVA, '-ea', '-cp', str(work / 'classes'), 'com.nokia.ultra.NgageArchiveHostTest',
                    str(work / 'files')], check=True)
