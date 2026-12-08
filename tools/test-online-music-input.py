#!/usr/bin/env python3
"""Run the complete online page with observable widget/text/async boundaries.

This checks model values, editor geometry and stale callbacks, not Android rendering.
The real page source is compiled unchanged; only Android and network boundaries are doubles.
"""
from pathlib import Path
import os, re, subprocess, tempfile
ROOT=Path(__file__).resolve().parents[1]
def block(source, signature):
    masked=re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"', lambda m: ''.join('\n' if c=='\n' else ' ' for c in m[0]),source)
    start=masked.index(signature);opening=masked.index('{',start);depth=0
    for end in range(opening,len(masked)):
        depth+=(masked[end]=='{')-(masked[end]=='}')
        if not depth:return source[start:end+1]
    raise AssertionError(signature)
main=(ROOT/'app/src/main/java/com/nokia/ultra/MainActivity.java').read_text()
online_host=block(main,'private void onlineMusic()')
host_binding=online_host[online_host.index('TtpodOnlinePage owner = onlineMusicPage;'):online_host.index('acceptAction = owner::submitSearch;')]
files={
'android/content/Context.java':'package android.content;public class Context {}',
'android/graphics/Color.java':'package android.graphics;public class Color{public static final int WHITE=-1,TRANSPARENT=0;}',
'android/util/TypedValue.java':'package android.util;public class TypedValue{public static final int COMPLEX_UNIT_PX=0;}',
'android/view/Gravity.java':'package android.view;public class Gravity{public static final int LEFT=3,CENTER_VERTICAL=16,CENTER=17;}',
'android/os/Looper.java':'package android.os;public class Looper{public static Looper getMainLooper(){return new Looper();}}',
'android/os/Handler.java':'''package android.os;import java.util.concurrent.*;public class Handler{public static final BlockingQueue<Runnable> queue=new LinkedBlockingQueue<>();public Handler(Looper l){}public void post(Runnable r){queue.add(r);}public void removeCallbacksAndMessages(Object t){queue.clear();}public static void next()throws Exception{Runnable r=queue.poll(3,TimeUnit.SECONDS);if(r==null)throw new AssertionError("missing UI callback");r.run();}}''',
'android/os/Build.java':'package android.os;public class Build{public static class VERSION{public static int SDK_INT=35;}}',
'android/graphics/drawable/GradientDrawable.java':'package android.graphics.drawable;public class GradientDrawable{public int color;public void setColor(int c){color=c;}public void setStroke(int w,int c){}public void setSize(int w,int h){}}',
'android/view/View.java':'''package android.view;import android.content.Context;import java.util.*;public class View{
 public static final int VISIBLE=0,FOCUS_FORWARD=2;public interface Click{void run(View v);}public interface Focus{void run(View v,boolean f);}
 public final Context context;public Object tag,background,params;public int leftPad,topPad,rightPad,bottomPad;public boolean focused,enabled=true,visible=true;public Click click;public Focus focus;public View parent;
 public View(Context c){context=c;}public Context getContext(){return context;}public void setPadding(int l,int t,int r,int b){leftPad=l;topPad=t;rightPad=r;bottomPad=b;}public void setBackgroundColor(int c){background=c;}public void setBackground(Object d){background=d;}
 public void setTag(Object t){tag=t;}public void setOnClickListener(Click c){click=c;}public void setOnFocusChangeListener(Focus f){focus=f;}public void setFocusable(boolean b){}public void setFocusableInTouchMode(boolean b){}
 public void requestFocus(){focused=true;if(focus!=null)focus.run(this,true);}public View findFocus(){if(focused)return this;return null;}public void performClick(){if(click!=null)click.run(this);}public boolean isEnabled(){return enabled;}public int getVisibility(){return visible?VISIBLE:8;}public boolean isClickable(){return click!=null;}public boolean isAttachedToWindow(){return parent!=null;}
 public <T extends View>T findViewWithTag(Object t){return Objects.equals(t,tag)?(T)this:null;}public ArrayList<View> getFocusables(int d){return new ArrayList<>();}public void requestRectangleOnScreen(Object r){}public int getWidth(){return 240;}public int getHeight(){return 40;}
}''',
'android/graphics/Rect.java':'package android.graphics;public class Rect{public Rect(int a,int b,int c,int d){}}',
'android/widget/TextView.java':'''package android.widget;import android.content.Context;import android.view.View;public class TextView extends View{public String text="",hint="";public int color,gravity,minHeight=96,minimumHeight=96;public float textSize;public boolean fontPadding=true;public TextView(Context c){super(c);}public void setText(CharSequence s){text=s==null?"":s.toString();}public CharSequence getText(){return text;}public void setTextColor(int c){color=c;}public void setHintTextColor(int c){}public void setTextSize(int unit,float n){textSize=n;}public void setGravity(int g){gravity=g;}public void setIncludeFontPadding(boolean b){fontPadding=b;}public void setMaxLines(int n){}public void setSingleLine(boolean b){}public void setHint(String h){hint=h;}public void setMinHeight(int n){minHeight=n;}public void setMinimumHeight(int n){minimumHeight=n;}}''',
'android/widget/EditText.java':'''package android.widget;import android.content.Context;public class EditText extends TextView{public int selection;public boolean selectAll;public EditText(Context c){super(c);setPadding(12,24,12,24);}public void setHighlightColor(int c){}public void setBackgroundTintList(Object o){}public void setTextCursorDrawable(Object o){}public void setSelectAllOnFocus(boolean b){selectAll=b;}public void setShowSoftInputOnFocus(boolean b){}public void setSelection(int n){if(n<0||n>text.length())throw new AssertionError("bad selection");selection=n;}public int length(){return text.length();}public void replaceSelection(String s){text=text.substring(0,selection)+s+text.substring(selection);selection+=s.length();}}''',
'android/widget/LinearLayout.java':'''package android.widget;import android.content.Context;import android.view.View;import java.util.*;public class LinearLayout extends View{public static final int VERTICAL=1;public final ArrayList<View> children=new ArrayList<>();public LinearLayout(Context c){super(c);}public void setOrientation(int i){}public void addView(View v){addView(v,null);}public void addView(View v,Object p){children.add(v);v.parent=this;v.params=p;}public void removeAllViews(){for(View v:children)v.parent=null;children.clear();}public int getChildCount(){return children.size();}public View getChildAt(int i){return children.get(i);}public <T extends View>T findViewWithTag(Object tag){T found=super.findViewWithTag(tag);if(found!=null)return found;for(View v:children){found=v.findViewWithTag(tag);if(found!=null)return found;}return null;}public static class LayoutParams{public int width,height;public float weight;public LayoutParams(int w,int h){this(w,h,0);}public LayoutParams(int w,int h,float f){width=w;height=h;weight=f;}}}''',
'android/widget/ScrollView.java':'package android.widget;import android.content.Context;public class ScrollView extends LinearLayout{public ScrollView(Context c){super(c);}public void setFillViewport(boolean b){}}',
'com/nokia/ultra/TtpodPreferences.java':'''package com.nokia.ultra;import android.content.Context;class TtpodPreferences{static String source="kuwo",endpoint="https://music.example.test/meting/";static int size=14;static boolean lyrics;TtpodPreferences(Context c){}String source(){return source;}void source(String s){source=s;}String endpoint(){return endpoint;}void endpoint(String s){endpoint=s;}int fontSize(){return size;}void fontSize(int i){size=i;}boolean showLyrics(){return lyrics;}void showLyrics(boolean b){lyrics=b;}}''',
'com/nokia/ultra/MediaPlayerPanel.java':'package com.nokia.ultra;class MediaPlayerPanel{static class Track{}}',
'com/nokia/ultra/TtpodMusicApi.java':'''package com.nokia.ultra;import java.util.*;import java.util.concurrent.*;class TtpodMusicApi{static class Song{String title="song",artist="artist";}static final BlockingQueue<String> searches=new LinkedBlockingQueue<>();static volatile CountDownLatch entered,release;TtpodMusicApi(TtpodPreferences p){}List<Song> search(String q,String s)throws Exception{searches.add(q+"|"+s);if(entered!=null)entered.countDown();if(release!=null){while(true)try{release.await();break;}catch(InterruptedException ignored){}}return Collections.emptyList();}MediaPlayerPanel.Track resolve(Song s){return new MediaPlayerPanel.Track();}static String message(Exception e){return e.toString();}}''',
}
files['com/nokia/ultra/OnlineMusicInputTest.java']=r'''package com.nokia.ultra;
import android.content.Context;import android.view.*;import android.widget.*;import android.os.Handler;import java.util.concurrent.*;
public class OnlineMusicInputTest {
 static int checks;static void check(boolean b,String s){checks++;if(!b)throw new AssertionError(s);}
 static String searched()throws Exception{String s=TtpodMusicApi.searches.poll(3,TimeUnit.SECONDS);if(s==null)throw new AssertionError("no search");return s;}
 static class Host implements TtpodOnlinePage.Host{int backs,plays,edits;EditText target;Runnable complete;public void onPlay(MediaPlayerPanel.Track t){plays++;}public void onBack(){backs++;}public void onUserOperation(){}public void onEditText(EditText e,Runnable done){edits++;target=e;complete=done;}}
 static class Shell {
  int pageEpoch=7;String onlineMusicQueryDraft="";TtpodOnlinePage onlineMusicPage;String initial;java.util.function.Function<String,Boolean> save;Runnable cancel;
  void inputOverlay(String heading,String value,java.util.function.Function<String,Boolean> action,Runnable cancelled){initial=value;save=action;cancel=cancelled;}
  void bind(){final int epoch=pageEpoch;__HOST_BINDING__}
 }
 static void actualHostCompletion()throws Exception {
  Shell shell=new Shell();TtpodOnlinePage p=new TtpodOnlinePage(new Context(),new Host());shell.onlineMusicPage=p;
  try{shell.bind();p.setQueryText("initial 中文");p.getQueryField().performClick();check(shell.initial.equals("initial 中文"),"actual Main click snapshots current visible query into overlay");
   String overlayDraft="confirmed 周杰伦";check(p.getQueryText().equals("initial 中文"),"separate overlay draft does not mutate query before confirm");shell.save.apply(overlayDraft);check(p.getQueryText().equals(overlayDraft),"actual Main completion returns draft into same page editor");check(searched().equals(overlayDraft+"|kuwo"),"actual Main completion dispatches search with returned value");Handler.next();
   p.getQueryField().performClick();shell.cancel.run();check(p.getQueryText().equals(overlayDraft)&&TtpodMusicApi.searches.isEmpty(),"actual Main cancel preserves query and does not submit");
   p.getQueryField().performClick();shell.pageEpoch++;shell.save.apply("expired epoch");check(p.getQueryText().equals(overlayDraft)&&TtpodMusicApi.searches.isEmpty(),"actual Main rejects delayed completion after navigation epoch");
   shell.bind();p.getQueryField().performClick();TtpodOnlinePage replacement=new TtpodOnlinePage(new Context(),new Host());shell.onlineMusicPage=replacement;try{shell.save.apply("expired owner");check(p.getQueryText().equals(overlayDraft)&&replacement.getQueryText().isEmpty()&&TtpodMusicApi.searches.isEmpty(),"actual Main rejects stale owner without editing replacement");}finally{replacement.destroy();}
  }finally{p.destroy();}
 }
 static TextView find(View v,String name){if(v instanceof TextView&&((TextView)v).getText().toString().equals(name))return (TextView)v;if(v instanceof LinearLayout)for(View child:((LinearLayout)v).children){TextView t=find(child,name);if(t!=null)return t;}return null;}
 static void textAndSearch()throws Exception{
  Host h=new Host();TtpodOnlinePage p=new TtpodOnlinePage(new Context(),h);try{EditText q=p.getQueryField();
   check(p.getQueryText().isEmpty(),"initial model empty");check(q==p.getQueryField(),"one stable query editor");
   LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)q.params;check(lp.height==40,"fixed LCD search height");
   check(q.topPad==2&&q.bottomPad==2&&lp.height-q.topPad-q.bottomPad>=q.textSize,"explicit glyph area survives inherited 24px theme padding");
   check(!q.fontPadding&&q.minHeight==0&&q.minimumHeight==0,"platform font/minimum height does not consume LCD text area");check(q.gravity==(Gravity.LEFT|Gravity.CENTER_VERTICAL),"single line aligned vertically in visible box");
   p.setQueryText("周杰伦 晴天");check(q.getText().toString().equals("周杰伦 晴天")&&p.getQueryText().equals(q.getText().toString()),"host completion writes visible editor model");check(q.selection==q.length(),"host completion leaves cursor at visible end");
   q.replaceSelection(" live");check(p.getQueryText().equals("周杰伦 晴天 live"),"direct keyboard edit and searched model share same value");p.submitSearch();check(searched().equals("周杰伦 晴天 live|kuwo"),"search consumes edited real widget text");Handler.next();check(p.getQueryText().equals("周杰伦 晴天 live"),"async empty response leaves entered text intact");
   p.setQueryText("");p.submitSearch();check(find(p,"请输入歌曲或歌手名称")!=null,"clear remains empty and requests input");check(TtpodMusicApi.searches.isEmpty(),"blank value does not dispatch request");
   p.setQueryText("  Adele Hello  ");p.submitSearch();check(searched().equals("Adele Hello|kuwo"),"search trims request without mutating visible draft");Handler.next();check(p.getQueryText().equals("  Adele Hello  "),"request normalization does not clear draft");
   p.handleKey("MENU");check(p.getQueryText().equals("  Adele Hello  "),"opening settings preserves query");EditText endpoint=p.findViewWithTag("ttpod-source-endpoint");check(endpoint!=null,"real settings endpoint created");endpoint.performClick();check(h.edits==1&&h.target==endpoint,"settings editor callback uses actual endpoint not query");
   h.target.setText("https://new.example.test/meting/");h.complete.run();check(endpoint.getText().toString().equals("https://new.example.test/meting/"),"settings host completion retains actual endpoint text");check(p.dismissSettings()&&p.getQueryText().equals("  Adele Hello  "),"closing settings retains query identity and value");
   String draft=p.getQueryText();p.destroy();p.setQueryText("stale");p.submitSearch();check(p.getQueryText().equals(draft)&&TtpodMusicApi.searches.isEmpty(),"destroyed owner ignores delayed completion/search");
   TtpodOnlinePage replacement=new TtpodOnlinePage(new Context(),new Host());try{replacement.setQueryText(draft);check(replacement.getQueryText().equals(draft)&&replacement.getQueryField()!=q,"new owner restores draft into its own live editor");}finally{replacement.destroy();}
  }finally{p.destroy();}
 }
 static void staleResult()throws Exception{
  TtpodMusicApi.entered=new CountDownLatch(1);TtpodMusicApi.release=new CountDownLatch(1);TtpodOnlinePage p=new TtpodOnlinePage(new Context(),new Host());try{
   p.setQueryText("old request");p.submitSearch();check(searched().equals("old request|kuwo"),"request captures submitted draft");check(TtpodMusicApi.entered.await(3,TimeUnit.SECONDS),"old request running");
   p.setQueryText("new draft while loading");p.handleKey("MENU");TtpodMusicApi.release.countDown();Handler.next();check(p.getQueryText().equals("new draft while loading"),"stale response cannot reset newer editor value");check(p.findViewWithTag("ttpod-source-endpoint")!=null,"stale response cannot remove active settings page");
  }finally{TtpodMusicApi.release.countDown();p.destroy();TtpodMusicApi.entered=null;TtpodMusicApi.release=null;}
 }
 public static void main(String[] args)throws Exception{textAndSearch();actualHostCompletion();staleResult();System.out.println("online music input: "+checks+" production page model/geometry/lifecycle checks passed; no device rendering claim");}
}
'''.replace('__HOST_BINDING__',host_binding)
for name in ['TtpodOnlinePage','TtpodSettings']:
 files['com/nokia/ultra/'+name+'.java']=(ROOT/'app/src/main/java/com/nokia/ultra'/f'{name}.java').read_text()
jdk=Path(os.environ.get('NOKIA_TEST_JAVA_HOME') or os.environ.get('JAVA_HOME','/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
with tempfile.TemporaryDirectory(prefix='nokia-online-input-') as tmp:
 base=Path(tmp)
 for name,content in files.items():
  p=base/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(content)
 subprocess.run([str(jdk/'bin/javac'),'-d',tmp,*map(str,base.rglob('*.java'))],check=True)
 subprocess.run([str(jdk/'bin/java'),'-cp',tmp,'com.nokia.ultra.OnlineMusicInputTest'],check=True,timeout=20)
