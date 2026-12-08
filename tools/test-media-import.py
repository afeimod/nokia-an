#!/usr/bin/env python3
"""Run real media picker/scanner and extracted Main/MediaLibrary methods on JVM boundaries."""
from pathlib import Path
import os
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JDK = Path(os.environ.get('NOKIA_TEST_JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
MAIN = (ROOT / 'app/src/main/java/com/nokia/ultra/MainActivity.java').read_text()
LIB = (ROOT / 'app/src/main/java/com/nokia/ultra/MediaLibrary.java').read_text()

def block(text, signature):
    masked = re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'', lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), text)
    start = masked.index(signature)
    opening = masked.index('{', start)
    depth = 0
    for end in range(opening, len(masked)):
        depth += (masked[end] == '{') - (masked[end] == '}')
        if not depth:
            return text[start:end + 1]
    raise AssertionError(signature)

sources = {
'android/net/Uri.java': r'''package android.net;import java.util.*;import java.net.*;public class Uri{
 final String value;Uri(String s){value=s;}public static Uri parse(String s){return new Uri(s);}
 public static Uri fromFile(java.io.File f){return parse(f.toURI().toString());}
 public String getScheme(){return URI.create(value).getScheme();}public String getAuthority(){return URI.create(value).getAuthority();}
 public String getPath(){return URI.create(value).getPath();}public List<String> getPathSegments(){List<String> r=new ArrayList<>();for(String s:URI.create(value).getRawPath().split("/"))if(!s.isEmpty())r.add(URLDecoder.decode(s,java.nio.charset.StandardCharsets.UTF_8));return r;}
 public String toString(){return value;}public boolean equals(Object o){return o instanceof Uri&&value.equals(o.toString());}public int hashCode(){return value.hashCode();}}''',
'android/content/UriPermission.java': '''package android.content;import android.net.Uri;public class UriPermission{final Uri uri;public boolean read=true;public UriPermission(Uri u){uri=u;}public Uri getUri(){return uri;}public boolean isReadPermission(){return read;}}''',
'android/content/Context.java': '''package android.content;public class Context{public final ContentResolver resolver=new ContentResolver();public ContentResolver getContentResolver(){return resolver;}}''',
'android/content/ContentResolver.java': r'''package android.content;import android.net.Uri;import android.database.Cursor;import java.util.*;public class ContentResolver{
 public final List<UriPermission> grants=new ArrayList<>();public final Map<String,List<Object[]>> docs=new HashMap<>();public boolean deny;
 public List<UriPermission> getPersistedUriPermissions(){return grants;}
 public Cursor query(Uri u,String[] p,String s,String[] a,String sort){if(deny)throw new SecurityException("revoked");String id=u.getPathSegments().get(u.getPathSegments().indexOf("document")+1);return new Cursor(docs.getOrDefault(id,Collections.emptyList()));}
 public String getType(Uri u){for(List<Object[]> rows:docs.values())for(Object[] r:rows)if(u.toString().endsWith("document/"+r[0]))return (String)r[2];return null;}}''',
'android/database/Cursor.java': '''package android.database;import java.util.*;public class Cursor implements AutoCloseable{final List<Object[]> rows;int i=-1;public Cursor(List<Object[]> r){rows=r;}public boolean moveToNext(){return ++i<rows.size();}public String getString(int n){return (String)rows.get(i)[n];}public void close(){}}''',
'android/provider/DocumentsContract.java': r'''package android.provider;import android.content.Context;import android.net.Uri;import java.net.URLEncoder;import java.nio.charset.StandardCharsets;public class DocumentsContract{
 public static String getTreeDocumentId(Uri u){int i=u.getPathSegments().indexOf("tree");if(i<0)throw new IllegalArgumentException();return u.getPathSegments().get(i+1);}
 public static String getDocumentId(Uri u){return u.getPathSegments().get(u.getPathSegments().indexOf("document")+1);}
 public static boolean isDocumentUri(Context c,Uri u){return u.getPathSegments().contains("document");}
 static String encode(String s){return URLEncoder.encode(s,StandardCharsets.UTF_8).replace("+","%20");}
 public static Uri buildDocumentUriUsingTree(Uri u,String id){return Uri.parse("content://"+u.getAuthority()+"/tree/"+encode(getTreeDocumentId(u))+"/document/"+encode(id));}
 public static Uri buildChildDocumentsUriUsingTree(Uri u,String id){return Uri.parse(buildDocumentUriUsingTree(u,id)+"/children");}
 public static class Document{public static final String COLUMN_DOCUMENT_ID="id",COLUMN_DISPLAY_NAME="name",COLUMN_MIME_TYPE="mime",MIME_TYPE_DIR="vnd.android.document/directory";}}''',
'android/os/Handler.java': '''package android.os;public class Handler{public boolean post(Runnable r){r.run();return true;}}''',
'android/webkit/MimeTypeMap.java': '''package android.webkit;public class MimeTypeMap{public static MimeTypeMap getSingleton(){return new MimeTypeMap();}public String getMimeTypeFromExtension(String e){return null;}}''',
'com/nokia/ultra/PhoneStorage.java': '''package com.nokia.ultra;import java.io.*;import android.content.Context;public class PhoneStorage{public static boolean granted;public static File root;public static boolean isGranted(Context c){return granted;}public static File primaryRoot()throws IOException{return root;}}''',
'com/nokia/ultra/DeviceServices.java': r'''package com.nokia.ultra;import java.io.*;import java.util.*;import android.net.Uri;import android.content.*;import android.database.Cursor;import android.provider.DocumentsContract;public class DeviceServices{
 public static class Row{final String title,detail,key;public Row(String t,String d,String k){title=t;detail=d;key=k;}}
 final Context context;final File home;public DeviceServices(Context c,File h){context=c;home=h;}public File defaultFilesDirectory(){return home;}
 public List<Row> documentRoots(){List<Row> r=new ArrayList<>();for(UriPermission p:context.getContentResolver().grants)if(p.read)r.add(new Row("授权树","目录",p.getUri().toString()));return r;}
 public List<Row> files(File dir){List<Row> r=new ArrayList<>();File[] f=dir.listFiles();if(f!=null){Arrays.sort(f,Comparator.comparing(File::getName));for(File c:f)r.add(new Row(c.getName(),c.isDirectory()?"文件夹":"文件",c.getAbsolutePath()));}return r;}
 public List<Row> documents(String key){Uri u=Uri.parse(key);String id=DocumentsContract.isDocumentUri(context,u)?DocumentsContract.getDocumentId(u):DocumentsContract.getTreeDocumentId(u);List<Row> r=new ArrayList<>();try(Cursor c=context.getContentResolver().query(DocumentsContract.buildChildDocumentsUriUsingTree(u,id),null,null,null,null)){while(c.moveToNext())r.add(new Row(c.getString(1),DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2))?"文件夹":"文件",DocumentsContract.buildDocumentUriUsingTree(u,c.getString(0)).toString()));}return r;}
 public String mime(String key){String type=key.startsWith("content:")?context.getContentResolver().getType(Uri.parse(key)):MediaLibrary.mediaMime(new File(key).getName());return type==null?"application/octet-stream":type;}
 public InputStream open(String key)throws IOException{return key.startsWith("content:")?new ByteArrayInputStream(new byte[0]):new FileInputStream(key);}}''',
'com/nokia/ultra/EkaRuntime.java': '''package com.nokia.ultra;import java.io.File;import java.util.*;class EkaRuntime{static class Drive{char letter;String label;File root;Drive(File r){letter='E';label="模拟盘";root=r;}}final List<Drive> drives=new ArrayList<>();List<Drive> driveRoots(){return drives;}}''',
}
lib_methods = '\n'.join(block(LIB, signature) for signature in [
    'interface Progress', 'static final class Entry', 'static final class ImportResult',
    'ImportResult importSelection(', 'static String mediaIdentity(', 'static String mediaMime(', 'void scan('])
sources['com/nokia/ultra/MediaLibrary.java'] = '''package com.nokia.ultra;import java.io.*;import java.util.*;import android.net.Uri;import android.database.Cursor;import android.provider.DocumentsContract;import android.webkit.MimeTypeMap;
final class MediaLibrary{static final int LIMIT=3000;final android.content.Context context=new android.content.Context();void scanMediaStore(boolean video,LinkedHashMap<String,Entry> result){}List<Entry> stored=new ArrayList<>();List<Entry> all(){return stored;}void save(List<Entry> e){stored=e;}''' + lib_methods + '\n}'
main_methods = '\n'.join(block(MAIN, signature) for signature in [
    'private void chooseMediaFiles(boolean video)', 'private void chooseMediaFolder(boolean video)',
    'private void chooseMediaSource(boolean video, boolean folder)'])
sources['com/nokia/ultra/MediaPickerHostTest.java'] = r'''package com.nokia.ultra;
import java.io.*;import java.nio.file.*;import java.util.*;import java.util.concurrent.*;import android.content.*;import android.net.Uri;import android.os.Handler;
public class MediaPickerHostTest extends Context{
 static int checks;static void check(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
 final MediaLibrary mediaLibrary=new MediaLibrary();final Handler handler=new Handler();Executor worker=Runnable::run;final EkaRuntime eka=new EkaRuntime();DeviceServices device;
 boolean powered=true;int pageEpoch=5;String title,path;String[] labels;Runnable[] actions;Runnable overlayMenuBack,overlayCancel;Object currentPlayer=new Object();int dismisses;
 void sheetContent(String t,String p,String[] l,Runnable[] a){dismissOverlay();title=t;path=p;labels=l;actions=a;check(l.length==a.length,"matching menu actions");}
 void dismissOverlay(){dismisses++;Runnable cancel=overlayCancel;overlayCancel=null;if(cancel!=null)cancel.run();}void click(String contains){for(int i=0;i<labels.length;i++)if(labels[i].contains(contains)){Runnable action=actions[i];overlayCancel=null;dismissOverlay();action.run();return;}throw new AssertionError("missing "+contains+" in "+Arrays.toString(labels));}
 __MAIN__
 static MediaImportScanner.Item node(String key,boolean dir,String mime){return new MediaImportScanner.Item(key,key,mime,key,dir);}
 static void scannerChecks(){
  Map<String,List<MediaImportScanner.Item>> tree=new HashMap<>();
  tree.put("root",Arrays.asList(node("sub",true,null),node("song",false,"audio/mpeg"),new MediaImportScanner.Item("alias","alias","audio/mpeg","song",false),node("video",false,"video/mp4"),node("denied",true,null),node("text",false,"text/plain")));
  tree.put("sub",Arrays.asList(node("root",true,null),node("nested",false,"audio/flac")));
  MediaImportScanner.Source src=p->{if(p.key.equals("denied"))throw new SecurityException();return tree.get(p.key);};
  MediaImportScanner.Result r=MediaImportScanner.scan(node("root",true,null),false,src,(p,f,d)->{});
  check(r.items.size()==2&&r.directories==3&&r.inaccessible==1,"recursive category dedup, cycle and permission boundary");
  check(MediaImportScanner.scan(node("root",true,null),true,src,(p,f,d)->{}).items.size()==1,"video isolation");
  List<MediaImportScanner.Item> large=new ArrayList<>();for(int i=0;i<4000;i++)large.add(node("song"+i,false,"audio/mpeg"));
  r=MediaImportScanner.scan(node("root",true,null),false,p->large,(p,f,d)->{});check(r.items.size()==3000&&r.limited,"media limit");
  r=MediaImportScanner.scan(node("dir0",true,null),false,p->{int n=Integer.parseInt(p.key.substring(3));return Arrays.asList(node("dir"+(n+1),true,null));},(p,f,d)->{});
  check(r.directories==12000&&r.limited,"directory limit");
 }
 static void mergeChecks(File home)throws Exception{
  MediaLibrary l=new MediaLibrary();String song=new File(home,"same.mp3").getAbsolutePath();
  l.stored.add(new MediaLibrary.Entry("Existing",song,"audio/mpeg","Artist","Album",false));
  l.stored.add(new MediaLibrary.Entry("Video","movie","video/mp4","","",true));
  MediaImportScanner.Item alias=new MediaImportScanner.Item("Alias",new File(song).toURI().toString(),"audio/mpeg","alias",false);
  MediaLibrary.ImportResult r=l.importSelection(alias,false,false,p->Collections.emptyList(),(p,f,d)->{});
  check(r.added==0&&r.duplicates==1&&l.stored.size()==2,"canonical/file URI merge dedup preserves video");
  MediaImportScanner.Item fresh=node(new File(home,"fresh.mp3").getAbsolutePath(),false,"audio/mpeg");
  r=l.importSelection(fresh,false,false,p->Collections.emptyList(),(p,f,d)->{});
  check(r.added==1&&l.stored.get(2).manual,"manual addition survives next full scan");
  check(l.stored.get(0).artist.equals("Artist")&&l.stored.get(0).title.equals("Existing")&&l.stored.get(0).key.equals(song)&&l.stored.get(0).manual,"chosen duplicate preserves metadata and becomes manual across future scans");
  l.scan(false,Collections.emptyList(),Collections.emptyList(),(p,f,d)->{});
   check(l.stored.stream().anyMatch(e->e.key.equals(song)&&e.manual&&e.artist.equals("Artist")),"subsequent automatic scan retains manually chosen duplicate");
   check(MediaLibrary.mediaIdentity("content://docs/tree/a/document/shared").equals(MediaLibrary.mediaIdentity("content://docs/tree/b/document/shared")),"overlapping SAF tree document dedup");
  check(!MediaLibrary.mediaIdentity("content://other/tree/a/document/shared").equals(MediaLibrary.mediaIdentity("content://docs/tree/a/document/shared")),"providers stay distinct");
 }
 public static void main(String[] args)throws Exception{
  File base=new File(args[0]);File home=new File(base,"home"),drive=new File(base,"drive"),shared=new File(base,"shared");home.mkdirs();drive.mkdirs();shared.mkdirs();PhoneStorage.root=shared;
  File album=new File(home,"album");album.mkdir();File sub=new File(album,"sub");sub.mkdir();
  Files.writeString(new File(album,"first.mp3").toPath(),"a");Files.writeString(new File(sub,"second.FLAC").toPath(),"b");Files.writeString(new File(sub,"movie.mp4").toPath(),"c");Files.writeString(new File(sub,"notes.txt").toPath(),"d");
  Files.createSymbolicLink(new File(album,"escape").toPath(),shared.toPath());
  MediaPickerHostTest h=new MediaPickerHostTest();h.device=new DeviceServices(h,home);h.eka.drives.add(new EkaRuntime.Drive(drive));Object player=h.currentPlayer;
  h.chooseMediaFiles(false);check(h.title.equals("添加文件"),"production Main opens inner file picker");h.click("未授权");check(h.title.equals("手机存储未授权")&&h.path.contains("F: 手机存储"),"denied F explains existing permission entry");h.click("返回");
  h.click("应用目录");h.click("album");check(Arrays.stream(h.labels).noneMatch(s->s.contains("escape")),"untrusted child alias hidden");h.click("first.mp3");h.click("添加所选");check(h.mediaLibrary.stored.size()==1&&h.path.contains("已加入 1"),"multi-select file import");
  h.chooseMediaFolder(false);h.click("应用目录");h.click("album");h.click("添加此文件夹");check(h.path.contains("已加入 1")&&h.path.contains("跳过 1"),"folder recursively appends and dedups");check(h.mediaLibrary.stored.size()==2,"folder excludes video and text");
  h.chooseMediaFolder(true);h.click("应用目录");h.click("album");h.click("添加此文件夹");check(h.mediaLibrary.stored.size()==3&&h.path.contains("已加入 1"),"video shares picker and category isolation");
  check(h.currentPlayer==player&&h.pageEpoch==5,"all production Main choose paths preserve active player and epoch");
  PhoneStorage.granted=true;Files.writeString(new File(shared,"shared.mp3").toPath(),"x");h.chooseMediaFiles(false);h.click("F: 手机存储");h.click("shared.mp3");PhoneStorage.granted=false;h.click("添加所选");check(h.path.contains("不可读")&&h.mediaLibrary.stored.size()==3,"all-files revoke checked again at import");
  Uri tree=Uri.parse("content://docs/tree/root");h.resolver.grants.add(new UriPermission(tree));
  h.resolver.docs.put("root",Arrays.asList(new Object[]{"nested","Nested","vnd.android.document/directory"},new Object[]{"docSong","Granted.mp3","application/octet-stream"}));
  h.resolver.docs.put("nested",Arrays.asList(new Object[]{"deepSong","Deep.flac","audio/flac"},new Object[]{"movie","Clip.mp4","video/mp4"}));
  h.chooseMediaFolder(false);h.click("已授权目录");h.click("添加此文件夹");check(h.path.contains("已加入 2")&&h.mediaLibrary.stored.size()==5,"granted tree recursion and extension fallback");
  h.chooseMediaFiles(false);h.click("已授权目录");h.click("Granted.mp3");h.resolver.grants.clear();h.click("添加所选");check(h.path.contains("不可读")&&h.mediaLibrary.stored.size()==5,"tree revoke checked before file import");
  h.resolver.grants.add(new UriPermission(tree));h.resolver.deny=true;h.chooseMediaFolder(false);h.click("已授权目录");check(h.title.equals("目录不可用"),"provider rejection handled without external activity");
  h.resolver.deny=false;
   ArrayDeque<Runnable> pending=new ArrayDeque<>();h.worker=pending::add;
   h.chooseMediaFiles(false);h.click("应用目录");check(!pending.isEmpty(),"directory read queued");
   h.dismissOverlay();h.pageEpoch=9;h.title="other task";h.pageEpoch=5;h.title="restored player";
   pending.remove().run();check(h.title.equals("restored player")&&h.overlayCancel==null,"END dismissal invalidates callbacks even after original epoch restored");
   check(h.currentPlayer==player,"END-style picker dismissal keeps underlying player");
   h.chooseMediaFiles(false);h.click("应用目录");h.chooseMediaFolder(false);String replacement=h.title;pending.remove().run();
   check(h.title.equals(replacement),"opening a new picker invalidates replaced picker");
   h.click("应用目录");pending.remove().run();h.click("album");pending.remove().run();
   check(Arrays.stream(h.labels).anyMatch(s->s.contains("添加此文件夹")),"picker actions work after task restore and reopen");
   h.click("添加此文件夹");h.dismissOverlay();h.pageEpoch=9;h.pageEpoch=5;h.title="restored controls";pending.remove().run();
   check(h.title.equals("restored controls")&&h.currentPlayer==player,"completed background import cannot cover restored player controls");
   MediaPickerHostTest full=new MediaPickerHostTest();full.device=new DeviceServices(full,home);
   for(int i=0;i<3000;i++)full.mediaLibrary.stored.add(new MediaLibrary.Entry("Existing"+i,"full"+i,"audio/mpeg","","",false));
   full.chooseMediaFiles(false);full.click("应用目录");full.click("album");full.click("first.mp3");full.click("添加所选");
   check(full.path.contains("上限")&&full.mediaLibrary.stored.size()==3000,"single-file import at category limit explains skipped files");
   scannerChecks();mergeChecks(home);
  System.out.println("PASS: "+checks+" checks: production Main choose methods, picker navigation/import, music/video recursion, dedup, permissions/revocation, symlinks, limits and preserved player");
 }
}
'''.replace('__MAIN__', main_methods)

# The new path has no dependency on an Activity/Intent or page reconstruction API.
for signature in ['private void chooseMediaFiles(boolean video)', 'private void chooseMediaFolder(boolean video)', 'private void chooseMediaSource(boolean video, boolean folder)']:
    method = block(MAIN, signature)
    assert not re.search(r'ACTION_OPEN_DOCUMENT|startActivity|\bbase\(|\bpush\(|mediaHome\(', method), signature
for signature in ['private void mediaHome(boolean video)', 'private void mediaLibraryOptions(boolean video)', 'private void mediaEntriesPage(boolean video, String group, String field, String value)', 'private void mediaSongOptions(int epoch)', 'private void mediaOptions(int epoch)']:
    assert 'chooseMediaFolder(' in block(MAIN, signature), signature

# Page completion belongs to its retained task; imports themselves cancel on overlay dismissal.
assert 'deliverPageResult(epoch' in block(MAIN, 'private void scanMedia(boolean video)')
queue_method = block(MAIN, 'private void playQueue(List<MediaLibrary.Entry> source, int selected)')
assert 'playTracks(tracks, selected)' in queue_method
tracks_method = block(MAIN, 'private void playTracks(List<MediaPlayerPanel.Track> source, int selected)')
assert tracks_method.index('resumeRetainedShellResource(') < tracks_method.index('showMediaPlayer(')
assert 'base(' in block(MAIN, 'private void showMediaPlayer(List<MediaPlayerPanel.Track> source, int selected,')

with tempfile.TemporaryDirectory(prefix='nokia-media-import-') as directory:
    work = Path(directory)
    paths = []
    for name, source in sources.items():
        path = work / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(source)
        paths.append(str(path))
    paths += [str(ROOT / 'app/src/main/java/com/nokia/ultra' / name) for name in ['MediaImportPicker.java', 'MediaImportScanner.java', 'SafeStoragePaths.java']]
    subprocess.run([str(JDK / 'bin/javac'), '-encoding', 'UTF-8', '-d', str(work / 'classes'), *paths], check=True)
    subprocess.run([str(JDK / 'bin/java'), '-ea', '-cp', str(work / 'classes'), 'com.nokia.ultra.MediaPickerHostTest', str(work / 'files')], check=True)
