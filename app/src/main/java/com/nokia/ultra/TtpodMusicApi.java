package com.nokia.ultra;

import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Java adaptation of the reference KuwoMusicApi/MetingMusicApi search and play strategy. */
final class TtpodMusicApi {
  static final String[] SEARCH_BASES={
      "http://www.kuwo.cn/search/searchMusicBykeyWord", "https://search.kuwo.cn/r.s"};
  static final String[] PLAY_URL_APIS={
      "https://musicapi.haitangw.net/music/kw.php?id=%s&level=exhigh&type=json",
      "https://kw-api.cenguigui.cn/?id=%s&type=song&level=exhigh&format=json",
      "http://music.nxinxz.com/kw.php?id=%s&level=standard&type=json",
      "https://kw-api.cenguigui.cn/?id=%s&type=song&level=standard&format=json",
      "https://musicapi.haitangw.net/music/kw.php?id=%s&level=standard&type=json"};
  static final class Song {
    final String id, title, artist, album, source;
    Song(String id, String title, String artist, String album, String source) {
      this.id=id; this.title=title; this.artist=artist; this.album=album; this.source=source;
    }
  }
  private final TtpodPreferences prefs;
  private final String[] searchBases, playApis;
  TtpodMusicApi(TtpodPreferences prefs) { this(prefs,SEARCH_BASES,PLAY_URL_APIS); }
  // Same production paths with loopback endpoints for deterministic HTTP integration checks.
  TtpodMusicApi(TtpodPreferences prefs,String[] searchBases,String[] playApis) {
    this.prefs=prefs;this.searchBases=searchBases.clone();this.playApis=playApis.clone();
  }
  private static Map<String,String> headers(boolean search) {
    Map<String,String> result=new LinkedHashMap<>();
    result.put("Referer","https://www.kuwo.cn/");
    if(search) {
      result.put("Accept","application/json, text/plain, */*");
      result.put("Accept-Language","zh-CN,zh;q=0.9");
      result.put("Cookie","kw_token=abcdefghijklmnopqrst");
    }
    return result;
  }
  List<Song> search(String query, String source) throws Exception {
    String keyword=query.trim();
    if(keyword.isEmpty())return new ArrayList<>();
    if("kuwo".equals(source))return searchKuwo(keyword);
    // The reference exposes one aggregate source: netease first, then kugou on empty/error.
    Exception last=null;
    for(String server:new String[]{"netease","kugou"}) {
      try {
        String text=TtpodHttp.load(meting(server,"search",keyword),false,TtpodHttp.deadline(27000),
            java.util.Collections.singletonMap("Accept","application/json, text/plain, */*")).text;
        List<Song> songs=parseMetingSearch(new JSONArray(text),server);
        if(!songs.isEmpty())return songs;
      } catch(Exception failure) { checkCancelled(failure);last=failure; }
    }
    if(last!=null)throw new IOException("聚合搜索失败："+message(last),last);
    return new ArrayList<>();
  }
  private List<Song> searchKuwo(String query) throws Exception {
    String params="vipver=1&client=kt&ft=music&cluster=0&strategy=2012&encoding=utf8"
        +"&rformat=json&mobi=1&issubtitle=1&show_copyright_off=1&pn=0&rn=20&all="+enc(query);
    Exception last=null;
    for(String base:searchBases) {
      try {
        String body=TtpodHttp.load(base+"?"+params,false,TtpodHttp.deadline(27000),headers(true)).text;
        List<Song> songs=parseKuwoSearch(body);
        if(!songs.isEmpty())return songs;
        last=new IOException("接口未返回歌曲数据");
      } catch(Exception failure) { checkCancelled(failure);last=failure; }
    }
    throw new IOException("酷我搜索失败："+message(last),last);
  }
  private static List<Song> parseKuwoSearch(String body) throws Exception {
    JSONObject root=new JSONObject(body);JSONArray rows=root.optJSONArray("abslist");
    if(rows==null && root.optJSONObject("data")!=null)rows=root.optJSONObject("data").optJSONArray("abslist");
    List<Song> songs=new ArrayList<>();
    if(rows!=null)for(int i=0;i<rows.length();i++) {
      JSONObject row=rows.optJSONObject(i);if(row==null)continue;
      String rid=str(row,"MUSICRID","musicrid").replace("MUSIC_","").replace("music_","").replace("MUSIC-","");
      String title=decode(str(row,"NAME","name","songName"));
      if(!rid.matches("[0-9]+") || title.isEmpty())continue;
      songs.add(new Song(rid,title,decode(str(row,"ARTIST","artist")).replace("&nbsp;"," ").trim(),
          decode(str(row,"ALBUM","album")),"kuwo"));
    }
    return songs;
  }
  private static List<Song> parseMetingSearch(JSONArray rows,String server) {
    List<Song> songs=new ArrayList<>();
    for(int i=0;i<rows.length();i++) {
      JSONObject row=rows.optJSONObject(i);if(row==null)continue;
      String name=str(row,"name");if(name.isEmpty())continue;
      String id="";
      try { id=Uri.parse(str(row,"url")).getQueryParameter("id"); }catch(RuntimeException ignored){}
      if(id==null || id.isEmpty())id=str(row,"id");
      if(!id.isEmpty())songs.add(new Song(id,name,str(row,"artist"),"",server));
    }
    return songs;
  }
  MediaPlayerPanel.Track resolve(Song song) throws Exception {
    String url;
    if("kuwo".equals(song.source))url=kuwoPlayUrl(song.id);
    else {
      try { url=TtpodHttp.metingAudio(meting(song.source,"url",song.id),TtpodHttp.deadline(22000)); }
      catch(Exception original) {
        checkCancelled(original);
        // Reference fallback searches artist + title; never send an aggregate ID to Kuwo.
        try {
          List<Song> candidates=searchKuwo((song.artist+" "+song.title).trim());
          Song best=candidates.get(0);String target=normalizeTitle(song.title);
          for(Song candidate:candidates) {
            String name=normalizeTitle(candidate.title);
            if(!target.isEmpty() && !name.isEmpty() && (name.contains(target)||target.contains(name))) {best=candidate;break;}
          }
          url=kuwoPlayUrl(best.id);
        } catch(Exception failure) {
          checkCancelled(failure);
          throw new IOException("聚合源及酷我歌名备用源均不可用："+message(original)+"；"+message(failure),original);
        }
      }
    }
    // Retain the selected song/catalog identity, as the reference player does on fallback.
    return new MediaPlayerPanel.Track(song.title,"online:"+song.source+":"+song.id,Uri.parse(url),"audio/mpeg",null,song.artist,song.album);
  }
  private String kuwoPlayUrl(String id) throws Exception {
    Exception last=null;
    for(String template:playApis) {
      try { return resolveAudio(String.format(Locale.ROOT,template,enc(id)),TtpodHttp.deadline(22000),headers(false)); }
      catch(Exception failure) {checkCancelled(failure);last=failure;}
    }
    throw new IOException("无法获取酷我播放链接："+message(last),last);
  }
  static String resolveAudio(String address,long deadline) throws Exception {
    return resolveAudio(address,deadline,java.util.Collections.emptyMap());
  }
  private static String resolveAudio(String address,long deadline,Map<String,String> headers) throws Exception {
    TtpodHttp.Response response=TtpodHttp.load(address,true,deadline,headers);
    if(response.audio)return response.url;
    String text=response.text.trim();
    // Match reference: extract the direct URL and hand it to the player. Do not open/download the song here.
    String url=extractUrl(text.startsWith("https://") || text.startsWith("http://") ? text : new JSONTokener(text).nextValue());
    URL checked=new URL(url);
    if(checked.getUserInfo()!=null)throw new IOException("音乐地址不能包含登录凭据");
    return url;
  }
  String lyrics(String key) throws Exception {
    String[] parts=key.split(":",3);if(parts.length!=3 || !"online".equals(parts[0]))return "";
    if("kuwo".equals(parts[1])) {
      String address="https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId="+enc(parts[2]);
      Map<String,String> lyricHeaders=new LinkedHashMap<>();
      lyricHeaders.put("User-Agent","Mozilla/5.0 (iPhone; CPU iPhone OS 16_0 like Mac OS X)");
      lyricHeaders.put("Referer","https://m.kuwo.cn/yinyue/"+parts[2]);
      lyricHeaders.put("Accept","application/json, text/plain, */*");
      JSONObject root=new JSONObject(TtpodHttp.load(address,false,TtpodHttp.deadline(22000),lyricHeaders).text);
      JSONObject data=root.optJSONObject("data");JSONArray rows=data==null?null:data.optJSONArray("lrclist");
      StringBuilder lrc=new StringBuilder();
      if(rows!=null)for(int i=0;i<rows.length();i++) {
        JSONObject row=rows.optJSONObject(i);if(row==null)continue;
        long millis=Math.max(0,(long)(row.optDouble("time",0)*1000));
        lrc.append(String.format(Locale.ROOT,"[%02d:%02d.%03d]",millis/60000,(millis/1000)%60,millis%1000)).append(row.optString("lineLyric")).append('\n');
      }
      return lrc.toString();
    }
    return get(meting(parts[1],"lrc",parts[2]));
  }
  private String meting(String source,String type,String id) throws Exception {
    String base=prefs.endpoint();URL checked=new URL(base);
    if(!"https".equals(checked.getProtocol()) && !"http".equals(checked.getProtocol()))throw new IOException("音乐源仅支持 HTTP/HTTPS");
    if(checked.getUserInfo()!=null)throw new IOException("音乐源地址不能包含登录凭据");
    return base+(base.contains("?")?"&":"?")+"server="+enc(source)+"&type="+enc(type)+"&id="+enc(id);
  }
  private static String str(JSONObject object,String... names) {
    for(String name:names)if(object.has(name) && !object.isNull(name)) {
      String value=object.optString(name,"");if(!value.isEmpty())return value;
    }
    return "";
  }
  private static String normalizeTitle(String value) {return value.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}]","");}
  private static void checkCancelled(Exception failure) throws Exception {if(Thread.currentThread().isInterrupted())throw failure;}
  private static String extractUrl(Object value) throws IOException {
    if(value instanceof String) {String s=((String)value).trim();if(s.startsWith("https://")||s.startsWith("http://"))return s;}
    if(value instanceof JSONArray) {
      JSONArray array=(JSONArray)value;
      for(int i=0;i<array.length();i++)try{return extractUrl(array.opt(i));}catch(IOException ignored){}
    }
    if(value instanceof JSONObject) {
      JSONObject object=(JSONObject)value;
      for(String name:new String[]{"url","URL","data"}) {Object child=object.opt(name);if(child!=null)try{return extractUrl(child);}catch(IOException ignored){}}
    }
    throw new IOException("播放源未提供音频地址（可能无版权或服务不可用）");
  }
  static String readText(InputStream in) throws IOException {
    ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[4096];int count;
    while((count=in.read(buffer))!=-1) {
      if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException("歌词读取已取消");
      if(out.size()+count>TtpodHttp.MAX_TEXT_BYTES)throw new IOException("歌词或接口文本超过 1 MB");
      out.write(buffer,0,count);
    }
    return new String(out.toByteArray(),StandardCharsets.UTF_8);
  }
  static String get(String url) throws Exception {return TtpodHttp.load(url,false,TtpodHttp.deadline(27000)).text;}
  static String message(Throwable error) {return error==null?"未知错误":error.getMessage()==null?error.getClass().getSimpleName():error.getMessage();}
  private static String enc(String value) throws Exception {return URLEncoder.encode(value,"UTF-8").replace("+","%20");}
  private static String decode(String value) {return value.replace("&amp;","&").replace("&quot;","\"").replace("&apos;","'").replace("&lt;","<").replace("&gt;",">");}
}
