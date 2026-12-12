#!/usr/bin/env python3
"""Run real host menu-repeat and SAF package policies without an Android device."""
from pathlib import Path
import os
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / 'app/src/main/java/com/nokia/ultra'

SOURCES = {
'android/net/Uri.java': '''package android.net;
public final class Uri { final String value; private Uri(String s){value=s;}
public static Uri parse(String value){return new Uri(value);}
public String getScheme(){int colon=value.indexOf(':');return colon<0?null:value.substring(0,colon);}}''',
'android/content/Intent.java': '''package android.content;
import android.net.Uri; import java.util.*;
public final class Intent {
public static final String ACTION_OPEN_DOCUMENT="android.intent.action.OPEN_DOCUMENT",CATEGORY_OPENABLE="android.intent.category.OPENABLE";
public static final int FLAG_GRANT_READ_URI_PERMISSION=1,FLAG_GRANT_WRITE_URI_PERMISSION=2,FLAG_GRANT_PERSISTABLE_URI_PERMISSION=64;
public String action,type; public int flags; public Uri data; public final Set<String> categories=new HashSet<>();
public Intent(String a){action=a;}public Intent addCategory(String c){categories.add(c);return this;}
public Intent setType(String t){type=t;return this;} public Intent addFlags(int f){flags|=f;return this;}
public Intent setData(Uri u){data=u;return this;}public Uri getData(){return data;}public int getFlags(){return flags;}}''',
'com/nokia/ultra/MenuFilesHostTest.java': r'''package com.nokia.ultra;
import java.io.*;import java.util.*;import android.content.Intent;import android.net.Uri;
public final class MenuFilesHostTest {
 static int checks;static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
 static final class Scheduler implements MenuNavigationRepeat.Scheduler {
  static final class Job {Runnable action;long due;Job(Runnable a,long d){action=a;due=d;}}
  long now;List<Job> jobs=new ArrayList<>();List<Runnable> retired=new ArrayList<>();
  public void postDelayed(Runnable a,long ms){jobs.add(new Job(a,now+ms));}
  public void removeCallbacks(Runnable a){for(Job j:jobs)if(j.action==a)retired.add(a);jobs.removeIf(j->j.action==a);}
  void advance(long delta){long end=now+delta;while(true){Job next=null;for(Job j:jobs)if(j.due<=end&&(next==null||j.due<next.due))next=j;if(next==null)break;jobs.remove(next);now=next.due;next.action.run();}now=end;}
 }
 static final class Host implements MenuNavigationRepeat.Host {
  boolean enabled=true;List<String> moves=new ArrayList<>();MenuNavigationRepeat repeat;boolean navigate;
  public boolean canMove(){return enabled;}public void move(String d){moves.add(d);if(navigate)repeat.cancel();}
 }
 static void menu() {
  Scheduler clock=new Scheduler();Host host=new Host();MenuNavigationRepeat repeat=new MenuNavigationRepeat(clock,host);host.repeat=repeat;
  check(!repeat.press("touch", "OK"),"only directions repeat");
  check(repeat.press("touch", "DOWN")&&host.moves.size()==1,"press moves immediately");
  repeat.press("touch", "DOWN");check(host.moves.size()==1,"duplicate hardware down never double moves");
  clock.advance(349);check(host.moves.size()==1,"hold delay");clock.advance(1);check(host.moves.size()==2,"350ms starts repeat");
  clock.advance(240);check(host.moves.size()==5,"80ms cadence");
  check(repeat.release("touch"),"release owns gesture");clock.advance(2000);check(host.moves.size()==5&&clock.jobs.isEmpty(),"release stops");
  repeat.press("physical", "UP");repeat.press("touch", "RIGHT");int before=host.moves.size();clock.advance(350);
  check(host.moves.size()==before+1&&host.moves.get(before).equals("RIGHT"),"latest independent owner controls repeat");
  repeat.release("physical");clock.advance(80);check(host.moves.size()==before+2,"old source release leaves new owner");
  repeat.cancel();before=host.moves.size();for(Runnable stale:new ArrayList<>(clock.retired))stale.run();clock.advance(2000);
  check(host.moves.size()==before&&clock.jobs.isEmpty(),"cancel generation rejects queued late callbacks");
  host.enabled=false;check(!repeat.press("game", "LEFT"),"guest runtime bypasses host repeat");host.enabled=true;
  repeat.press("focus", "LEFT");before=host.moves.size();host.enabled=false;clock.advance(350);
  check(host.moves.size()==before&&clock.jobs.isEmpty(),"lost focus/background guard stops callback");host.enabled=true;
  host.navigate=true;repeat.press("page", "DOWN");before=host.moves.size();clock.advance(3000);
  check(host.moves.size()==before&&clock.jobs.isEmpty(),"page switch inside first move cancels scheduling");
 }
 interface Attempt {void run() throws Exception;}
 static void fails(Attempt action,String expected) throws Exception {try{action.run();throw new AssertionError("accepted "+expected);}catch(IOException e){check(e.getMessage().contains(expected),"expected "+expected+": "+e);}}
 static void picker() throws Exception {
  Intent request=InstallDocumentPicker.intent();check(request.action.equals(Intent.ACTION_OPEN_DOCUMENT),"SAF open document");
  check(request.categories.contains(Intent.CATEGORY_OPENABLE)&&request.type.equals("*/*"),"openable generic MIME includes SIS JAR ZIP");
  check(request.flags==Intent.FLAG_GRANT_READ_URI_PERMISSION,"requests only transient read, no broad storage grant");
  check(InstallDocumentPicker.selectedUri(null)==null,"cancel result");
  check(InstallDocumentPicker.selectedUri(new Intent("result").setData(Uri.parse("content://provider/game.jar")))==null,"missing returned read grant rejected");
  Intent result=new Intent("result").setData(Uri.parse("content://provider/game.jar")).addFlags(1|64);
  check(InstallDocumentPicker.selectedUri(result)!=null,"actual read grant accepted without retaining persistable permission");
  check(InstallDocumentPicker.selectedUri(new Intent("result").setData(Uri.parse("file:///sdcard/game.jar")).addFlags(1))==null,"ungranted filesystem path rejected");
  byte[] bytes=new byte[131073];for(int n=0;n<bytes.length;n++)bytes[n]=(byte)n;
  ByteArrayOutputStream output=new ByteArrayOutputStream();InstallDocumentPicker.copy(new ByteArrayInputStream(bytes),output);
  check(Arrays.equals(bytes,output.toByteArray()),"streaming copies exact bytes across buffer boundaries");
  fails(()->InstallDocumentPicker.copy(null,new ByteArrayOutputStream()),"不可读取");
  fails(()->InstallDocumentPicker.copy(new ByteArrayInputStream(new byte[0]),new ByteArrayOutputStream()),"为空");
  fails(()->InstallDocumentPicker.copy(new InputStream(){long remaining=InstallDocumentPicker.MAX_PACKAGE_BYTES+1;public int read(){return -1;}public int read(byte[] b){if(remaining==0)return -1;int n=(int)Math.min(remaining,b.length);remaining-=n;return n;}},OutputStream.nullOutputStream()),"512 MB");
  Thread.currentThread().interrupt();try{fails(()->InstallDocumentPicker.copy(new ByteArrayInputStream(bytes),OutputStream.nullOutputStream()),"取消");}finally{Thread.interrupted();}
 }
 public static void main(String[] args)throws Exception {menu();picker();System.out.println("Menu/files host policies: "+checks+" checks passed");}
}'''
}
for name in ['MenuNavigationRepeat', 'InstallDocumentPicker']:
    SOURCES[f'com/nokia/ultra/{name}.java'] = (APP / f'{name}.java').read_text()
source = (APP / 'MainActivity.java').read_text()
# Contract assertions are supplementary to executable policy tests; Android UI
# dispatch and actual provider grants remain device integration checks.
required = [
 'push(() -> fileRoots("packages"));',
 'else if ("phone-picker".equals(row.key)) chooseInstallPackageFromPhone();',
 'startActivityForResult(InstallDocumentPicker.intent(), INSTALL_PACKAGE_DOCUMENT);',
 'InstallDocumentPicker.copy(in, out);',
 'if (!beginMenuNavigation("touch:" + pointer, key)) MainActivity.this.key(key);',
 'event.getAction() == KeyEvent.ACTION_UP && releaseMenuNavigation(owner)',
 'void cancelMenuNavigation()',
]
for fragment in required:
    assert fragment in source, fragment
assert 'takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)' not in source[source.index('if (req == INSTALL_PACKAGE_DOCUMENT)'):source.index('if (req == MRP_RESOURCE_DIRECTORY)')]
java_home = os.environ.get('JAVA_HOME')
if not java_home:
    candidate = Path('/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64')
    if candidate.is_dir(): java_home = str(candidate)
javac = str(Path(java_home) / 'bin/javac') if java_home else shutil.which('javac')
java = str(Path(java_home) / 'bin/java') if java_home else shutil.which('java')
with tempfile.TemporaryDirectory(prefix='menu-files-host-') as tmp:
    root=Path(tmp)
    for name,text in SOURCES.items():
        path=root/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(text)
    subprocess.run([javac,'-encoding','UTF-8','-d',str(root/'classes'),*[str(root/name) for name in SOURCES]],check=True)
    subprocess.run([java,'-cp',str(root/'classes'),'com.nokia.ultra.MenuFilesHostTest'],check=True)
print('MainActivity menu and default LCD / explicit phone picker wiring: 8 contracts passed')
