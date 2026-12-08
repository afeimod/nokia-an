package com.nokia.ultra;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;

/** HTTP transport shared by the reference-compatible music search and resolvers. */
final class TtpodHttp {
  static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36";
  static final int MAX_TEXT_BYTES = 1024 * 1024;
  static final class Response {
    final String url, mime, text;
    final boolean audio;
    Response(String url, String mime, String text, boolean audio) {
      this.url=url; this.mime=mime; this.text=text; this.audio=audio;
    }
  }
  static long deadline(int millis) { return System.nanoTime() + millis * 1_000_000L; }
  private static int remaining(long deadline, int limit) throws InterruptedIOException {
    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("音乐请求已取消");
    long millis=(deadline-System.nanoTime())/1_000_000L;
    if(millis<=0) throw new InterruptedIOException("音乐源响应超时，请重试或切换音源");
    return (int)Math.min(millis,limit);
  }
  static HttpURLConnection openFollowing(String address, long deadline, Map<String,String> headers) throws IOException {
    URL url=new URL(address);
    for(int redirect=0;redirect<=5;redirect++) {
      remaining(deadline,10000);
      if(!"http".equals(url.getProtocol()) && !"https".equals(url.getProtocol())) throw new IOException("音乐源仅支持 HTTP/HTTPS");
      if(url.getUserInfo()!=null) throw new IOException("音乐源地址不能包含登录凭据");
      HttpURLConnection connection=(HttpURLConnection)url.openConnection();
      connection.setInstanceFollowRedirects(false);
      connection.setConnectTimeout(remaining(deadline,12000));
      connection.setReadTimeout(remaining(deadline,10000));
      connection.setRequestProperty("User-Agent",USER_AGENT);
      connection.setRequestProperty("Accept-Encoding","identity");
      for(Map.Entry<String,String> header:headers.entrySet()) connection.setRequestProperty(header.getKey(),header.getValue());
      boolean keep=false;
      try {
        int status=connection.getResponseCode();
        if(status>=300 && status<400) {
          String location=connection.getHeaderField("Location");
          if(location==null || location.trim().isEmpty()) throw new IOException("音乐源重定向缺少地址");
          url=new URL(url,location);continue;
        }
        if(status<200 || status>=300) throw new IOException("音乐源 HTTP "+status);
        keep=true;return connection;
      } finally { if(!keep)connection.disconnect(); }
    }
    throw new IOException("音乐源重定向过多");
  }
  static Response load(String address, boolean allowAudio, long deadline) throws IOException {
    return load(address,allowAudio,deadline,Collections.emptyMap());
  }
  static Response load(String address, boolean allowAudio, long deadline, Map<String,String> headers) throws IOException {
    HttpURLConnection connection=openFollowing(address,deadline,headers);
    try {
      String mime=connection.getContentType();mime=mime==null?"":mime.toLowerCase(Locale.ROOT).split(";",2)[0].trim();
      try(InputStream in=connection.getInputStream()) {
        byte[] prefix=new byte[32];int count=0;
        while(count<prefix.length) {
          connection.setReadTimeout(remaining(deadline,10000));
          int read=in.read(prefix,count,prefix.length-count);
          if(read<0)break;
          count+=read;
        }
        if(count==0) throw new IOException("音乐源返回空响应");
        boolean audio=TtpodSourcePolicy.audioHeader(prefix,count);
        if(audio) {
          if(!allowAudio) throw new IOException("音乐源返回音频流，当前操作需要文本响应");
          return new Response(connection.getURL().toString(),mime,"",true);
        }
        if(mime.startsWith("audio/")) throw new IOException("播放地址返回的内容不是有效音频");
        ByteArrayOutputStream out=new ByteArrayOutputStream();out.write(prefix,0,count);
        byte[] buffer=new byte[4096];int read;
        while(true) {
          connection.setReadTimeout(remaining(deadline,10000));
          read=in.read(buffer);
          if(read<0)break;
          if(out.size()+read>MAX_TEXT_BYTES) throw new IOException("歌词或接口文本超过 1 MB");
          out.write(buffer,0,read);
        }
        return new Response(connection.getURL().toString(),mime,new String(out.toByteArray(),StandardCharsets.UTF_8),false);
      }
    } finally { connection.disconnect(); }
  }
  /** Reference Meting contract: follow redirects or accept an audio proxy, never read the song as text. */
  static String metingAudio(String address, long deadline) throws IOException {
    HttpURLConnection connection=openFollowing(address,deadline,Collections.emptyMap());
    try {
      String finalUrl=connection.getURL().toString();
      String contentType=connection.getContentType();
      boolean stillOnMeting=finalUrl.contains("api.qijieya.cn/meting") || finalUrl.contains("type=url") || finalUrl.equals(address);
      if(!stillOnMeting || (contentType!=null && contentType.toLowerCase(Locale.ROOT).startsWith("audio/"))) return finalUrl;
      throw new IOException("Meting 端点未返回有效音频直链");
    } finally { connection.disconnect(); }
  }
  private TtpodHttp() {}
}
