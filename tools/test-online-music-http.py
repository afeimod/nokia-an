#!/usr/bin/env python3
"""Exercise production music search/resolution over real HTTP; optionally decode live search hits.

Only Android Uri/player/preferences are boundary doubles. Production API/transport/policy
sources compile unchanged. Live failures are reported separately from deterministic checks.
"""
from pathlib import Path
import argparse
import datetime
import hashlib
import json
import os
import shutil
import subprocess
import tempfile
import time

ROOT = Path(__file__).resolve().parents[1]
RESULTS = Path('/tmp/nokia-029-online-results.json')
PRODUCTION = ['TtpodHttp', 'TtpodSourcePolicy', 'TtpodMusicApi']
JAVA = r'''package com.nokia.ultra;
import java.io.*;import java.net.*;import java.nio.charset.StandardCharsets;import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.*;import com.sun.net.httpserver.*;import org.json.*;
class TtpodPreferences {
 static boolean live;
 final String endpoint;
 TtpodPreferences(){endpoint=live?"https://api.qijieya.cn/meting/":MusicHttpBoundaryTest.base+"/meting";}
 TtpodPreferences(String endpoint){this.endpoint=endpoint;}
 String endpoint(){return endpoint;}
}
class MediaPlayerPanel {static class Track {final String title,key,mime,artist,album;final android.net.Uri uri;Track(String t,String k,android.net.Uri u,String m,Object b,String a,String l){title=t;key=k;uri=u;mime=m;artist=a;album=l;}}}
public class MusicHttpBoundaryTest {
 static String base;static final List<String> checks=new ArrayList<>();static final List<Request> requests=new CopyOnWriteArrayList<>();
 static final AtomicLong transferred=new AtomicLong();static final AtomicInteger forbidden=new AtomicInteger(),cancelHits=new AtomicInteger();
 static final byte[] AUDIO=new byte[2*1024*1024];static final Map<String,Integer> hits=new ConcurrentHashMap<>();
 interface Throwing {void run()throws Exception;}
 static void check(boolean value,String why){if(!value)throw new AssertionError(why);checks.add(why);}
 static void failure(Throwing action,String expected)throws Exception {try{action.run();throw new AssertionError("accepted: "+expected);}catch(IOException e){check(e.getMessage().contains(expected),"error reports "+expected+": "+e.getMessage());}}
 static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
 static void send(HttpExchange x,int status,String mime,byte[] body)throws IOException {x.getResponseHeaders().set("Content-Type",mime);x.sendResponseHeaders(status,body.length);try(OutputStream out=x.getResponseBody()){out.write(body);}finally{x.close();}}
 static void text(HttpExchange x,String s)throws IOException {send(x,200,"application/json",bytes(s));}
 static void redirect(HttpExchange x,String path)throws IOException {x.getResponseHeaders().set("Location",path);x.sendResponseHeaders(302,-1);x.close();}
 static void record(HttpExchange x){requests.add(new Request(x));hits.merge(x.getRequestURI().getPath(),1,Integer::sum);}
 static class Request {final String path,raw;final Map<String,String> query=new LinkedHashMap<>(),headers=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);Request(HttpExchange x){path=x.getRequestURI().getPath();raw=x.getRequestURI().getRawQuery();if(raw!=null)for(String item:raw.split("&")){String[] p=item.split("=",2);query.put(URLDecoder.decode(p[0],StandardCharsets.UTF_8),p.length==1?"":URLDecoder.decode(p[1],StandardCharsets.UTF_8));}x.getRequestHeaders().forEach((k,v)->headers.put(k,String.join(",",v)));}}
 static Request last(String path){for(int i=requests.size()-1;i>=0;i--)if(requests.get(i).path.equals(path))return requests.get(i);throw new AssertionError("no request "+path);}
 static int count(String path){return hits.getOrDefault(path,0);}
 static String[] play(String stem){String[] apis=new String[5];for(int i=0;i<5;i++)apis[i]=base+stem+(i+1)+"?id=%s&level="+(i==0||i==1?"exhigh":"standard");return apis;}
 static TtpodMusicApi api(String endpoint,String[] searches,String[] plays){return new TtpodMusicApi(new TtpodPreferences(endpoint),searches,plays);}
 static TtpodMusicApi.Song song(String id,String title,String artist,String source){return new TtpodMusicApi.Song(id,title,artist,"album",source);}
 static void stream(HttpExchange x)throws IOException {record(x);x.getResponseHeaders().set("Content-Type","audio/mpeg");x.sendResponseHeaders(200,AUDIO.length);try(OutputStream out=x.getResponseBody()){for(int i=0;i<AUDIO.length;i+=4096){out.write(AUDIO,i,4096);out.flush();transferred.addAndGet(4096);try{Thread.sleep(2);}catch(InterruptedException e){break;}}}catch(IOException expected){}finally{x.close();}}
 static void deterministic()throws Exception {
  AUDIO[0]='I';AUDIO[1]='D';AUDIO[2]='3';
  HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);ExecutorService workers=Executors.newCachedThreadPool();server.setExecutor(workers);base="http://127.0.0.1:"+server.getAddress().getPort();
  server.createContext("/audio",MusicHttpBoundaryTest::stream);
  server.createContext("/redirect",x->{record(x);redirect(x,"/audio");});
  server.createContext("/json",x->{record(x);text(x,"{\"data\":{\"URL\":[\"\",\""+base+"/redirect\"]}}");});
  server.createContext("/direct-never-get",x->{forbidden.incrementAndGet();text(x,"unexpected request");});
  server.createContext("/search-primary",x->{record(x);send(x,503,"application/json",bytes("unavailable"));});
  server.createContext("/search-backup",x->{record(x);text(x,"{\"data\":{\"abslist\":[{\"MUSICRID\":\"MUSIC_123\",\"NAME\":\"Sunny &amp; &quot;Blue&quot;\",\"ARTIST\":\"Singer&nbsp; One\",\"ALBUM\":\"&lt;Album&gt;\"},{\"musicrid\":\"music_456\",\"name\":\"Lower &apos;case&apos;\",\"artist\":\"Singer\"},{\"MUSICRID\":789,\"NAME\":\"Numeric\"},{\"MUSICRID\":\"MUSIC-987\",\"songName\":\"Hyphen\"},{\"MUSICRID\":\"aggregate-HASH\",\"NAME\":\"Invalid\"},{\"MUSICRID\":\"55\",\"NAME\":\"\"}]}}");});
  server.createContext("/search-empty",x->{record(x);text(x,"{\"abslist\":[]}");});
  server.createContext("/search-fallback",x->{record(x);text(x,"{\"abslist\":[{\"MUSICRID\":\"MUSIC_111\",\"NAME\":\"Other Song\",\"ARTIST\":\"Singer\"},{\"MUSICRID\":\"MUSIC_222\",\"NAME\":\"HELLO — (Live)\",\"ARTIST\":\"Singer\"}]}");});
  server.createContext("/play",x->{record(x);int n=Integer.parseInt(x.getRequestURI().getPath().substring(5));if(n==1)send(x,502,"text/plain",bytes("bad gateway"));else if(n==2)text(x,"not-json");else if(n==3)text(x,"{\"url\":\"\"}");else if(n==4)text(x,"{\"url\":\"file:///invalid\"}");else text(x,"{\"data\":{\"url\":\""+base+"/direct-never-get\"}}");});
  server.createContext("/fallback-play",x->{record(x);text(x,"{\"url\":\""+base+"/direct-never-get\"}");});
  server.createContext("/meting",x->{record(x);Request r=last("/meting");if("search".equals(r.query.get("type"))){if("netease".equals(r.query.get("server")))text(x,"[]");else text(x,"[{\"name\":\"晴天\",\"artist\":\"周杰伦\",\"id\":\"wrong-row-id\",\"url\":\""+base+"/meting?server=kugou&type=url&id=HASH%2B42\"}]");}else redirect(x,"/audio");});
  server.createContext("/meting-error",x->{record(x);Request r=last("/meting-error");if("netease".equals(r.query.get("server")))send(x,500,"text/plain",bytes("upstream failed"));else text(x,"[{\"name\":\"Fallback Row\",\"artist\":\"Artist\",\"id\":\"KUGOU-ID\"}]");});
  server.createContext("/meting-primary",x->{record(x);text(x,"[{\"name\":\"Netease Song\",\"artist\":\"Artist\",\"id\":\"N-ID\"}]");});
  server.createContext("/meting-fail",x->{record(x);send(x,503,"text/plain",bytes("no audio"));});
  server.createContext("/proxy",x->{record(x);x.getResponseHeaders().set("Content-Type","audio/mpeg");x.sendResponseHeaders(200,AUDIO.length);try{Thread.sleep(650);x.getResponseBody().write(AUDIO);}catch(IOException|InterruptedException ignored){}finally{x.close();}});
  server.createContext("/html",x->{record(x);send(x,200,"audio/mpeg",bytes("<!DOCTYPE html><html>error</html>"));});
  server.createContext("/bad-json",x->{record(x);text(x,"{\"code\":403,\"msg\":\"no address\"}");});
  server.createContext("/metadata-exact",x->{record(x);byte[] b=new byte[1024*1024];Arrays.fill(b,(byte)'x');send(x,200,"text/plain",b);});
  server.createContext("/metadata-large",x->{record(x);byte[] b=new byte[1024*1024+1];Arrays.fill(b,(byte)'x');try{send(x,200,"text/plain",b);}catch(IOException expected){}});
  server.createContext("/loop",x->{record(x);redirect(x,"/loop");});
  server.createContext("/missing-location",x->{record(x);x.sendResponseHeaders(302,-1);x.close();});
  server.createContext("/slow",x->{record(x);try{Thread.sleep(650);text(x,"{\"url\":\""+base+"/audio\"}");}catch(IOException|InterruptedException ignored){}});
  server.createContext("/cancel",x->{cancelHits.incrementAndGet();text(x,"{}");});
  server.start();try {
   String[] searches={base+"/search-primary",base+"/search-backup"};String[] plays=play("/play");TtpodMusicApi a=api(base+"/meting",searches,plays);
   List<TtpodMusicApi.Song> rows=a.search("  周杰伦 晴天  ","kuwo");
   check(rows.size()==4,"Kuwo filters nonnumeric RID and empty title");
   check(rows.get(0).id.equals("123")&&rows.get(1).id.equals("456")&&rows.get(2).id.equals("789")&&rows.get(3).id.equals("987"),"Kuwo uppercase/lowercase/numeric/hyphen RID normalize");
   check(rows.get(0).title.equals("Sunny & \"Blue\"")&&rows.get(0).artist.equals("Singer  One")&&rows.get(0).album.equals("<Album>"),"Kuwo title artist album entities decode");
   check(rows.get(1).title.equals("Lower 'case'")&&rows.get(3).title.equals("Hyphen"),"Kuwo alternate case and songName fields parse");
   check(rows.get(0).source.equals("kuwo"),"Kuwo catalog identity retained");
   check(requests.get(0).path.equals("/search-primary")&&requests.get(1).path.equals("/search-backup"),"Kuwo primary HTTP failure invokes backup in order");
   Map<String,String> expected=new LinkedHashMap<>();String fixed="vipver=1&client=kt&ft=music&cluster=0&strategy=2012&encoding=utf8&rformat=json&mobi=1&issubtitle=1&show_copyright_off=1&pn=0&rn=20";for(String p:fixed.split("&")){String[] kv=p.split("=");expected.put(kv[0],kv[1]);}expected.put("all","周杰伦 晴天");
   for(String path:searches){Request r=last(URI.create(path).getPath());check(r.query.equals(expected),"Kuwo exact search query "+r.path);check(r.raw.endsWith("all=%E5%91%A8%E6%9D%B0%E4%BC%A6%20%E6%99%B4%E5%A4%A9"),"Kuwo UTF-8 search encoding "+r.path);check(TtpodHttp.USER_AGENT.equals(r.headers.get("User-Agent")),"Kuwo desktop User-Agent "+r.path);check("https://www.kuwo.cn/".equals(r.headers.get("Referer")),"Kuwo Referer "+r.path);check("application/json, text/plain, */*".equals(r.headers.get("Accept"))&&"zh-CN,zh;q=0.9".equals(r.headers.get("Accept-Language")),"Kuwo Accept headers "+r.path);check("kw_token=abcdefghijklmnopqrst".equals(r.headers.get("Cookie"))&&"identity".equals(r.headers.get("Accept-Encoding")),"Kuwo cookie and no compressed body "+r.path);}
   int before=requests.size();check(a.search(" ","kuwo").isEmpty()&&requests.size()==before,"blank search performs no HTTP");
   TtpodMusicApi empty=api(base+"/meting",new String[]{base+"/search-empty",base+"/search-backup"},plays);check(empty.search("empty then backup","kuwo").size()==4&&count("/search-empty")==1,"Kuwo empty primary invokes backup");
   MediaPlayerPanel.Track k=a.resolve(song("314","Selected","Singer","kuwo"));check(k.uri.toString().equals(base+"/direct-never-get"),"Kuwo JSON direct link handed to player");check(k.key.equals("online:kuwo:314")&&k.title.equals("Selected")&&k.artist.equals("Singer"),"Kuwo playback retains selected metadata");
   List<String> playOrder=new ArrayList<>();for(Request r:requests)if(r.path.matches("/play[1-5]")){playOrder.add(r.path);check("314".equals(r.query.get("id")),"Kuwo play RID at "+r.path);check("https://www.kuwo.cn/".equals(r.headers.get("Referer"))&&TtpodHttp.USER_AGENT.equals(r.headers.get("User-Agent")),"Kuwo play headers at "+r.path);}
   check(playOrder.equals(Arrays.asList("/play1","/play2","/play3","/play4","/play5")),"five play endpoints fall back sequentially");check(forbidden.get()==0,"JSON direct audio links never GET during resolution");
   before=count("/redirect");check(TtpodMusicApi.resolveAudio(base+"/json",TtpodHttp.deadline(1500)).equals(base+"/redirect"),"nested JSON returns redirect URL unchanged");check(count("/redirect")==before,"nested JSON direct URL is not fetched");
   List<TtpodMusicApi.Song> aggregate=a.search("周杰伦 晴天","meting");TtpodMusicApi.Song selected=aggregate.get(0);check(selected.id.equals("HASH+42")&&selected.source.equals("kugou"),"Meting empty netease falls back to kugou and URL query ID");check(selected.title.equals("晴天")&&selected.artist.equals("周杰伦"),"Meting search preserves name and artist");
   List<Request> metingRequests=new ArrayList<>();for(Request r:requests)if(r.path.equals("/meting"))metingRequests.add(r);check(metingRequests.size()==2&&metingRequests.get(0).query.get("server").equals("netease")&&metingRequests.get(1).query.get("server").equals("kugou"),"Meting search server order");check(metingRequests.get(0).query.equals(Map.of("server","netease","type","search","id","周杰伦 晴天")),"Meting exact search parameters");
   TtpodMusicApi metingError=api(base+"/meting-error",searches,plays);List<TtpodMusicApi.Song> errorRows=metingError.search("q","meting");check(errorRows.get(0).source.equals("kugou")&&errorRows.get(0).id.equals("KUGOU-ID"),"Meting netease HTTP error falls back to kugou row ID");
   check(api(base+"/meting-primary",searches,plays).search("q","meting").get(0).source.equals("netease")&&count("/meting-primary")==1,"Meting successful netease stops server fallback");
   MediaPlayerPanel.Track m=a.resolve(selected);check(m.uri.toString().equals(base+"/audio"),"Meting redirect resolves final audio URL");check(m.key.equals("online:kugou:HASH+42")&&m.title.equals("晴天")&&m.artist.equals("周杰伦"),"Meting redirect retains selected catalog and song identity");check(last("/meting").query.equals(Map.of("server","kugou","type","url","id","HASH+42")),"Meting playback uses selected server and encoded ID");
   long start=System.nanoTime();String proxy=TtpodHttp.metingAudio(base+"/proxy?type=url",TtpodHttp.deadline(1200));check(proxy.equals(base+"/proxy?type=url"),"Meting header-only audio proxy accepted");check((System.nanoTime()-start)/1_000_000L<450,"Meting audio proxy returns before delayed body");
   TtpodMusicApi fallback=api(base+"/meting-fail",new String[]{base+"/search-fallback"},new String[]{base+"/fallback-play?id=%s"});MediaPlayerPanel.Track f=fallback.resolve(song("AGGREGATE-HASH","Hello","Singer","netease"));check(last("/search-fallback").query.get("all").equals("Singer Hello"),"aggregate fallback searches artist plus title");check(last("/fallback-play").query.get("id").equals("222"),"aggregate fallback chooses normalized matching title over first row");check(f.key.equals("online:netease:AGGREGATE-HASH")&&f.title.equals("Hello")&&f.artist.equals("Singer"),"aggregate fallback retains original identity");check(requests.stream().noneMatch(r->r.path.contains("play")&&"AGGREGATE-HASH".equals(r.query.get("id"))),"aggregate ID is never passed to Kuwo play API");
   transferred.set(0);TtpodHttp.Response audio=TtpodHttp.load(base+"/audio",true,TtpodHttp.deadline(1500));check(audio.audio&&audio.text.isEmpty()&&audio.url.equals(base+"/audio"),"2 MiB audio classified as stream not metadata");check(transferred.get()<1024*1024,"2 MiB audio body is not downloaded into text buffer");check(!last("/audio").headers.containsKey("Range"),"audio probe does not truncate JSON by setting Range");
   failure(()->TtpodHttp.load(base+"/audio",false,TtpodHttp.deadline(1500)),"当前操作需要文本响应");failure(()->TtpodMusicApi.resolveAudio(base+"/html",TtpodHttp.deadline(1500)),"不是有效音频");failure(()->TtpodMusicApi.resolveAudio(base+"/bad-json",TtpodHttp.deadline(1500)),"未提供音频地址");
   check(TtpodHttp.load(base+"/metadata-exact",false,TtpodHttp.deadline(1500)).text.length()==1024*1024,"metadata exactly 1 MiB allowed");failure(()->TtpodHttp.load(base+"/metadata-large",false,TtpodHttp.deadline(1500)),"超过 1 MB");
   failure(()->TtpodHttp.load(base+"/loop",true,TtpodHttp.deadline(1500)),"重定向过多");check(count("/loop")==6,"redirect loop limited to six requests");failure(()->TtpodHttp.load(base+"/missing-location",true,TtpodHttp.deadline(1500)),"重定向缺少地址");
   start=System.nanoTime();try{TtpodHttp.load(base+"/slow",true,TtpodHttp.deadline(100));throw new AssertionError("slow request accepted");}catch(IOException expectedTimeout){check((System.nanoTime()-start)/1_000_000L<500,"deadline bounds delayed response");}
   Thread.currentThread().interrupt();try{failure(()->TtpodHttp.load(base+"/cancel",true,TtpodHttp.deadline(1500)),"已取消");}finally{Thread.interrupted();}check(cancelHits.get()==0,"cancelled transport does not dispatch HTTP");
   int searchHits=count("/search-primary");Thread.currentThread().interrupt();try{try{a.search("cancel","kuwo");throw new AssertionError("cancelled API accepted");}catch(InterruptedIOException expectedCancel){check(true,"cancelled search propagates interruption without fallback");}}finally{Thread.interrupted();}check(count("/search-primary")==searchHits,"cancelled API does not contact primary or backup");
   failure(()->TtpodHttp.load("file:///tmp/no",true,TtpodHttp.deadline(1000)),"仅支持 HTTP/HTTPS");failure(()->TtpodHttp.load("http://user:pass@127.0.0.1/",true,TtpodHttp.deadline(1000)),"不能包含登录凭据");
   System.out.println("DETERMINISTIC_RESULT="+new JSONObject().put("checks",checks.size()).put("check_names",new JSONArray(checks)).put("requests",requests.size()).put("status","passed"));
  }finally{server.stop(0);workers.shutdownNow();}
 }
 static void live()throws Exception {
  TtpodPreferences.live=true;TtpodMusicApi a=new TtpodMusicApi(new TtpodPreferences());
  for(String source:new String[]{"kuwo","meting"}){
   JSONObject result=new JSONObject().put("source",source).put("query","周杰伦 晴天");long start=System.nanoTime();
   try{List<TtpodMusicApi.Song> rows=a.search("周杰伦 晴天",source);result.put("search_count",rows.size());if(rows.isEmpty())throw new IOException("real search returned no songs");TtpodMusicApi.Song first=rows.get(0);result.put("selected_id",first.id).put("selected_source",first.source).put("title",first.title).put("artist",first.artist);MediaPlayerPanel.Track track=a.resolve(first);result.put("url",track.uri.toString()).put("key",track.key).put("status","resolved");}
   catch(Exception e){result.put("status","failed").put("error",e.getClass().getSimpleName()+": "+e.getMessage());}
   result.put("seconds",(System.nanoTime()-start)/1_000_000_000.0);System.out.println("LIVE_RESULT="+result);System.out.flush();
  }
 }
 public static void main(String[] args)throws Exception {deterministic();if(args.length>0)live();}
}
'''
URI = '''package android.net;
public class Uri {
 final String value;private Uri(String v){value=v;}public static Uri parse(String s){return new Uri(s);}public String toString(){return value;}
 public String getQueryParameter(String key){try{String q=new java.net.URI(value).getRawQuery();if(q==null)return null;for(String p:q.split("&")){String[] a=p.split("=",2);if(java.net.URLDecoder.decode(a[0],"UTF-8").equals(key))return a.length<2?"":java.net.URLDecoder.decode(a[1],"UTF-8");}}catch(Exception ignored){}return null;}
}
'''


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--live', action='store_true', help='Search real Kuwo/Meting and decode the first result for about one second')
    args = parser.parse_args()
    jdk = Path(os.environ.get('NOKIA_TEST_JAVA_HOME') or os.environ.get('JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
    json_jars = list((Path.home()/'.gradle/caches/modules-2/files-2.1/org.json/json/20240303').glob('*/*.jar'))
    if not json_jars:
        raise SystemExit('org.json 20240303 test dependency is required in Gradle cache')
    proof = {'timestamp_utc': datetime.datetime.now(datetime.timezone.utc).isoformat(), 'live_requested': args.live,
             'scope': 'Production Java runtime integration over loopback HTTP and optional host ffmpeg decode; not Android device playback.',
             'production_sha256': {name: hashlib.sha256((ROOT/'app/src/main/java/com/nokia/ultra'/f'{name}.java').read_bytes()).hexdigest() for name in PRODUCTION}}
    with tempfile.TemporaryDirectory(prefix='nokia-online-http-') as tmp:
        work = Path(tmp)
        pkg = work/'com/nokia/ultra'
        pkg.mkdir(parents=True)
        for name in PRODUCTION:
            (pkg/f'{name}.java').write_text((ROOT/'app/src/main/java/com/nokia/ultra'/f'{name}.java').read_text())
        (pkg/'MusicHttpBoundaryTest.java').write_text(JAVA)
        uri = work/'android/net/Uri.java'
        uri.parent.mkdir(parents=True)
        uri.write_text(URI)
        jar = str(json_jars[0])
        compile_run = subprocess.run([str(jdk/'bin/javac'), '-cp', jar, '-d', tmp, *map(str, work.rglob('*.java'))], capture_output=True, text=True, timeout=45)
        if compile_run.stdout:
            print(compile_run.stdout, end='')
        if compile_run.stderr:
            print(compile_run.stderr, end='')
        proof['compile_exit_code'] = compile_run.returncode
        if compile_run.returncode:
            proof['compile_error'] = compile_run.stderr
            RESULTS.write_text(json.dumps(proof, ensure_ascii=False, indent=2)+'\n')
            return compile_run.returncode
        command = [str(jdk/'bin/java'), '-cp', tmp+os.pathsep+jar, 'com.nokia.ultra.MusicHttpBoundaryTest', *(['live'] if args.live else [])]
        try:
            run = subprocess.run(command, capture_output=True, text=True, timeout=240 if args.live else 35)
            stdout, stderr, code = run.stdout, run.stderr, run.returncode
        except subprocess.TimeoutExpired as error:
            stdout = error.stdout or b''
            stderr = error.stderr or b''
            stdout = stdout.decode() if isinstance(stdout, bytes) else stdout
            stderr = stderr.decode() if isinstance(stderr, bytes) else stderr
            code = 124
            proof['runtime_error'] = 'Java integration exceeded bounded subprocess timeout'
        print(stdout, end='')
        if stderr:
            print(stderr, end='')
        proof['java_exit_code'] = code
        proof['stderr'] = stderr
        proof['live'] = []
        for line in stdout.splitlines():
            if line.startswith('DETERMINISTIC_RESULT='):
                proof['deterministic'] = json.loads(line.split('=', 1)[1])
            elif line.startswith('LIVE_RESULT='):
                proof['live'].append(json.loads(line.split('=', 1)[1]))
        if not code and 'deterministic' not in proof:
            code = 1
        if args.live:
            ffmpeg = shutil.which('ffmpeg')
            proof['ffmpeg'] = ffmpeg
            for item in proof['live']:
                if item['status'] != 'resolved':
                    continue
                if not ffmpeg:
                    item['decode'] = {'status': 'unavailable', 'reason': 'ffmpeg not installed'}
                    continue
                started = time.monotonic()
                decode_command = [ffmpeg, '-nostdin', '-hide_banner', '-loglevel', 'error', '-rw_timeout', '10000000', '-i', item['url'], '-t', '1', '-f', 'null', '-']
                try:
                    decode = subprocess.run(decode_command, capture_output=True, text=True, timeout=30)
                    item['decode'] = {'status': 'passed' if decode.returncode == 0 else 'failed', 'exit_code': decode.returncode, 'decoded_seconds': 1, 'stderr': decode.stderr, 'seconds': round(time.monotonic()-started, 3), 'custom_http_headers': False}
                except subprocess.TimeoutExpired:
                    item['decode'] = {'status': 'failed', 'exit_code': 124, 'error': 'ffmpeg exceeded 30 second timeout', 'seconds': round(time.monotonic()-started, 3)}
                print('LIVE_DECODE='+json.dumps(item, ensure_ascii=False), flush=True)
            if len(proof['live']) != 2 or any(item.get('decode', {}).get('status') != 'passed' for item in proof['live']):
                code = code or 1
        proof['exit_code'] = code
        proof['production_unchanged'] = all(hashlib.sha256((ROOT/'app/src/main/java/com/nokia/ultra'/f'{name}.java').read_bytes()).hexdigest() == proof['production_sha256'][name] for name in PRODUCTION)
        if not proof['production_unchanged']:
            code = proof['exit_code'] = 1
        RESULTS.write_text(json.dumps(proof, ensure_ascii=False, indent=2)+'\n')
        print(f"Online integration: {proof.get('deterministic', {}).get('checks', 0)} deterministic checks; exit {code}; evidence {RESULTS}", flush=True)
        return code


if __name__ == '__main__':
    raise SystemExit(main())
