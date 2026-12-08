package com.nokia.ultra;

import android.content.Context;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Independent LCD-sized online music page. Host must play the returned Track's URI directly. */
public final class TtpodOnlinePage extends LinearLayout {
  public interface Host {
    void onPlay(MediaPlayerPanel.Track track);
    void onBack();
    void onUserOperation();
    default void onEditText(EditText field, Runnable onDone) {}
  }
  private final Host host;
  private final TtpodPreferences prefs;
  private final TtpodMusicApi api;
  private final ExecutorService worker=Executors.newSingleThreadExecutor();
  private final Handler main=new Handler(Looper.getMainLooper());
  private final EditText query;
  private final TextView state;
  private final LinearLayout results;
  private final TextView sourceButton;
  private Future<?> pending;
  private int generation;
  private boolean closed;
  private String source;

  public TtpodOnlinePage(Context context, Host host) {
    super(context); this.host=host; prefs=new TtpodPreferences(context); api=new TtpodMusicApi(prefs); source=prefs.source();
    setOrientation(VERTICAL);setPadding(7,4,7,4);setBackgroundColor(0xff132735);
    addView(label("天天动听 · 在线音乐",18));
    LinearLayout search=new LinearLayout(context);
    query=new EditText(context);
    query.setSingleLine(true);
    query.setTextSize(TypedValue.COMPLEX_UNIT_PX,14);
    query.setHint("歌曲 / 歌手");
    query.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
    query.setIncludeFontPadding(false);
    query.setMinHeight(0);
    query.setMinimumHeight(0);
    query.setPadding(6,2,6,2);
    query.setSelectAllOnFocus(false);
    TtpodSettings.styleInput(query);
    search.addView(query,new LinearLayout.LayoutParams(0,40,1));
    TextView button=button("搜索",this::search);search.addView(button,new LinearLayout.LayoutParams(58,40));addView(search);
    state=label("输入关键词搜索；服务不可用时可切换音源或重试。",13);
    results=new LinearLayout(context);results.setOrientation(VERTICAL);
    sourceButton=button("音源："+sourceLabel(),()->{source="kuwo".equals(source)?"meting":"kuwo";prefs.source(source);sourceButtonText();cancelPending();generation++;results.removeAllViews();state.setText("已切换音源，请重新搜索");});
    addView(sourceButton,new LinearLayout.LayoutParams(-1,30));
    state.setMaxLines(3);addView(state);
    ScrollView scroll=new ScrollView(context);scroll.addView(results);addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
    LinearLayout footer=new LinearLayout(context);footer.addView(button("重试",this::search),new LinearLayout.LayoutParams(0,30,1));footer.addView(button("设置",()->showSettings()),new LinearLayout.LayoutParams(0,30,1));footer.addView(button("返回",host::onBack),new LinearLayout.LayoutParams(0,30,1));addView(footer);
  }
  private boolean settingsVisible;
  private void showSettings() {
    cancelPending();generation++; settingsVisible=true; results.removeAllViews();
    android.view.View settings=TtpodSettings.createView(getContext(), () -> { settingsVisible=false; results.removeAllViews(); state.setText("请搜索歌曲"); });
    EditText endpoint=settings.findViewWithTag("ttpod-source-endpoint");
    if(endpoint!=null)endpoint.setOnClickListener(v->host.onEditText(endpoint,()->{}));
    results.addView(settings);
  }
  public boolean dismissSettings() { if(!settingsVisible)return false;settingsVisible=false;results.removeAllViews();state.setText("请搜索歌曲");return true; }
  public EditText getQueryField() { return query; }
  public String getQueryText() { return query.getText().toString(); }
  /** Keep the visible editor and the searched value identical after host keyboard completion. */
  public void setQueryText(String value) {
    if(closed)return;
    query.setText(value==null?"":value);
    query.setSelection(query.length());
  }
  public void submitSearch() { if(!closed)search(); }
  private void sourceButtonText(){sourceButton.setText("音源："+sourceLabel());}
  private String sourceLabel(){return "kuwo".equals(source)?"酷我":"聚合 (网易云→酷狗)";}
  private void search() {
    host.onUserOperation();String value=query.getText().toString().trim();if(value.isEmpty()){state.setText("请输入歌曲或歌手名称");return;}
    settingsVisible=false;cancelPending();int token=++generation;String selected=source;state.setText("正在搜索 "+sourceLabel()+"…");results.removeAllViews();
    pending=worker.submit(()->{try{List<TtpodMusicApi.Song> songs=api.search(value,selected);main.post(()->{if(closed||token!=generation)return;state.setText(songs.isEmpty()?"没有找到歌曲。该音源可能暂时不可用，可切源重试。":"找到 "+songs.size()+" 首，点歌曲播放");for(TtpodMusicApi.Song song:songs){TextView row=button(song.title+"\n"+song.artist,()->play(song));row.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);row.setMaxLines(2);row.setPadding(8,3,8,3);results.addView(row,new LinearLayout.LayoutParams(-1,48));}});}catch(Exception error){main.post(()->{if(!closed&&token==generation)state.setText("搜索失败："+TtpodMusicApi.message(error)+"。可重试或切换音源。");});}});
  }
  private void play(TtpodMusicApi.Song song) {
    host.onUserOperation();cancelPending();int token=++generation;state.setText("正在解析播放地址："+song.title);
    pending=worker.submit(()->{try{MediaPlayerPanel.Track track=api.resolve(song);main.post(()->{if(!closed&&token==generation){state.setText("已取得音频地址");host.onPlay(track);}});}catch(Exception error){main.post(()->{if(!closed&&token==generation)state.setText("播放失败："+TtpodMusicApi.message(error)+"。可点歌曲重试或切源。");});}});
  }
  public boolean handleKey(String key){if("BACK".equals(key)||"ESC".equals(key)||"CLEAR".equals(key)){if(settingsVisible){settingsVisible=false;results.removeAllViews();state.setText("请搜索歌曲");}else host.onBack();return true;}if("MENU".equals(key)||"OPTIONS".equals(key)){showSettings();return true;}return false;}
  private void cancelPending(){if(pending!=null){pending.cancel(true);pending=null;}}
  public void destroy(){closed=true;generation++;cancelPending();worker.shutdownNow();main.removeCallbacksAndMessages(null);}
  private TextView label(String text,int size){TextView view=new TextView(getContext());view.setText(text);view.setTextColor(Color.WHITE);view.setTextSize(TypedValue.COMPLEX_UNIT_PX,size);view.setIncludeFontPadding(false);view.setPadding(4,4,4,4);return view;}
  private TextView button(String text,Runnable action){TextView view=label(text,14);view.setGravity(Gravity.CENTER);view.setBackgroundColor(0xff234557);view.setFocusable(true);view.setOnClickListener(v->action.run());return view;}
}
