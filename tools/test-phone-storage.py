#!/usr/bin/env python3
"""Exercise production phone storage permission/API branches with Android boundaries stubbed."""
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JAVAC = shutil.which('javac') or '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64/bin/javac'
JAVA = str(Path(JAVAC).with_name('java'))
SOURCES = {
    'android/Manifest.java': '''package android;public class Manifest{public static class permission{
      public static final String READ_EXTERNAL_STORAGE="read",WRITE_EXTERNAL_STORAGE="write";}}''',
    'android/content/Context.java': '''package android.content;public class Context{
      public boolean read,write;public int checkSelfPermission(String p){return (p.equals("read")?read:write)?0:-1;}
      public String getPackageName(){return "com.nokia.ultra";}}''',
    'android/content/Intent.java': '''package android.content;public class Intent{
      public final String action;public final android.net.Uri data;public Intent(String a,android.net.Uri d){action=a;data=d;}}''',
    'android/content/pm/PackageManager.java': 'package android.content.pm;public class PackageManager{public static final int PERMISSION_GRANTED=0;}',
    'android/net/Uri.java': '''package android.net;public class Uri{
      final String value;private Uri(String v){value=v;}public static Uri parse(String v){return new Uri(v);}public String toString(){return value;}}''',
    'android/os/Build.java': 'package android.os;public class Build{public static class VERSION{public static int SDK_INT;}}',
    'android/os/Environment.java': '''package android.os;public class Environment{
      public static boolean granted;public static java.io.File root;
      public static boolean isExternalStorageManager(){return granted;}
      public static java.io.File getExternalStorageDirectory(){return root;}}''',
    'android/provider/Settings.java': 'package android.provider;public class Settings{public static final String ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION="manage-app-files";}',
    'com/nokia/ultra/PhoneStorageHostTest.java': r'''package com.nokia.ultra;
import android.os.*;import android.content.*;import java.io.*;import java.nio.file.*;
public class PhoneStorageHostTest{
 static int checks;static void check(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
 public static void main(String[] args)throws Exception{
  Context c=new Context();
  for(int sdk:new int[]{23,29}){
   Build.VERSION.SDK_INT=sdk;c.read=false;c.write=false;Environment.granted=true;
   check(!PhoneStorage.isGranted(c),"legacy denied");c.read=true;
   check(!PhoneStorage.isGranted(c),"legacy write required");c.write=true;
   check(PhoneStorage.isGranted(c),"legacy granted");c.read=false;
   check(!PhoneStorage.isGranted(c),"legacy revoke honored");
   try{PhoneStorage.accessSettingsIntent(c);throw new AssertionError("legacy special access");}catch(IllegalStateException expected){checks++;}
  }
  for(int sdk:new int[]{30,35}){
   Build.VERSION.SDK_INT=sdk;c.read=true;c.write=true;Environment.granted=false;
   check(!PhoneStorage.isGranted(c),"legacy grant cannot substitute all-files access");
   Intent intent=PhoneStorage.accessSettingsIntent(c);
   check(intent.action.equals("manage-app-files")&&intent.data.toString().equals("package:com.nokia.ultra"),"app-specific user settings");
   check(!Environment.granted,"request does not silently grant");Environment.granted=true;
   check(PhoneStorage.isGranted(c),"all-files granted by system");Environment.granted=false;
   check(!PhoneStorage.isGranted(c),"special access revoke honored");
  }
  File base=new File(args[0]);base.mkdirs();
  File real=new File(base,"real-primary");real.mkdir();
  File alias=new File(base,"storage/emulated/0");alias.getParentFile().mkdirs();Files.createSymbolicLink(alias.toPath(),real.toPath());
  Environment.root=alias;check(PhoneStorage.primaryRoot().equals(real.getCanonicalFile()),"framework primary alias canonicalized");
  File download=new File(real,"Download");download.mkdir();
  File link=new File(alias,"Download/link");Files.createSymbolicLink(link.toPath(),download.toPath());
  try{SafeStoragePaths.normalizeUnder(alias,link);throw new AssertionError("malicious child alias");}catch(IOException expected){checks++;}
  Environment.root=null;try{PhoneStorage.primaryRoot();throw new AssertionError("missing primary");}catch(IOException expected){checks++;}
  System.out.println("PASS: "+checks+" checks: Android 23/29 legacy, 30/35 special access/revocation, user settings, OS-root alias and malicious child link");
 }
}''',
}
with tempfile.TemporaryDirectory(prefix='phone-storage-') as folder:
    work = Path(folder)
    paths = []
    for name, source in SOURCES.items():
        path = work / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(source)
        paths.append(str(path))
    paths += [str(ROOT / 'app/src/main/java/com/nokia/ultra' / name)
              for name in ['PhoneStorage.java', 'SafeStoragePaths.java']]
    subprocess.run([JAVAC, '-encoding', 'UTF-8', '-d', str(work / 'classes'), *paths], check=True)
    subprocess.run([JAVA, '-ea', '-cp', str(work / 'classes'), 'com.nokia.ultra.PhoneStorageHostTest', str(work / 'files')], check=True)
