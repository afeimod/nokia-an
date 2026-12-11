#!/usr/bin/env python3
"""Exercise the real Java resolution menu/editor callbacks with host UI spies.

Production menu/editor, profile launch/live-update and Canvas geometry methods are
extracted verbatim. Android views, profile storage, events and drawing are spies;
this does not render Android layouts or validate a real GPU.
"""
from pathlib import Path
import os
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / 'app/src/main/java/com/nokia/ultra'
source = (APP / 'MainActivity.java').read_text()


def block(text, signature):
    pattern = r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\''
    clean = re.sub(pattern, lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), text)
    positions = [m.start() for m in re.finditer(re.escape(signature), clean)]
    if len(positions) != 1:
        raise AssertionError(f'Expected unique production declaration: {signature}; found {positions}')
    start = positions[0]
    opening = clean.index('{', start)
    depth = 0
    for end in range(opening, len(clean)):
        depth += (clean[end] == '{') - (clean[end] == '}')
        if depth == 0:
            return text[start:end + 1]
    raise AssertionError(f'Unclosed production method: {signature}')


methods = '\n'.join(block(source, signature) for signature in [
    'private void javaResolutionOptions()',
    'private void javaResolutionEditor()',
    'private void javaResolutionInputError(',
    'private void saveJavaResolution(',
    'private void foot(',
    'private void push(',
    'private void back()',
])
sources = {
    'android/content/SharedPreferences.java': '''package android.content;
public interface SharedPreferences {
  String getString(String key,String fallback);int getInt(String key,int fallback);
  boolean getBoolean(String key,boolean fallback);Editor edit();
  interface Editor {Editor putString(String k,String v);Editor putInt(String k,int v);
    Editor putBoolean(String k,boolean v);void apply();}
}''',
    'android/content/Context.java': '''package android.content;
public class Context {
  public static final int MODE_PRIVATE=0;
  public final java.util.Map<String,Object> saved=new java.util.HashMap<>();
  public int writes,edits;
  public Context getApplicationContext(){return this;}
  public SharedPreferences getSharedPreferences(String name,int mode){
    if(!name.equals("game_graphics"))throw new AssertionError("unexpected preferences "+name);
    return new SharedPreferences(){
      public String getString(String k,String d){Object v=saved.get(k);return v==null?d:(String)v;}
      public int getInt(String k,int d){Object v=saved.get(k);return v==null?d:(Integer)v;}
      public boolean getBoolean(String k,boolean d){Object v=saved.get(k);return v==null?d:(Boolean)v;}
      public Editor edit(){edits++;return new Editor(){
        final java.util.Map<String,Object> pending=new java.util.HashMap<>();
        public Editor putString(String k,String v){pending.put(k,v);return this;}
        public Editor putInt(String k,int v){pending.put(k,v);return this;}
        public Editor putBoolean(String k,boolean v){pending.put(k,v);return this;}
        public void apply(){saved.putAll(pending);writes++;}
      };}
    };
  }
}''',
    'android/text/InputType.java': '''package android.text;
public class InputType {public static final int TYPE_CLASS_NUMBER=2;}''',
    'javax/microedition/lcdui/Canvas.java': '''package javax.microedition.lcdui;
public class Canvas {
  public static void setPresentationGraphicsOverride(String f,int s){}
  public static void setPresentationStretch(boolean s){}
}''',
    'com/nokia/ultra/MainActivity.java': '''package com.nokia.ultra;
import java.util.*;
class DeviceServices {
  static class Row {final String title,detail,key;Row(String t,String d,String k){title=t;detail=d;key=k;}}
}
class NokiaSoundEffects {enum Effect {ERROR,BACK}}
public class MainActivity extends android.content.Context {
  interface RowAction {void accept(DeviceServices.Row row);}
  static class TextView {
    String text="";void setText(String t){text=t;}String getText(){return text;}
  }
  static class EditText extends TextView {
    final MainActivity host;final boolean numeric;int inputType;boolean selectAllOnFocus,allSelected;
    EditText(MainActivity h,boolean n){host=h;numeric=n;}
    void setInputType(int type){inputType=type;}
    void setSelectAllOnFocus(boolean v){selectAllOnFocus=v;}
    void selectAll(){allSelected=true;}
    void requestFocus(){host.editing=this;host.formSelection=this;}
  }
  static class LinearLayout {
    final List<Object> children=new ArrayList<>();
    LinearLayout(){}LinearLayout(MainActivity h){}
    static class LayoutParams {LayoutParams(int w,int h){}LayoutParams(int w,int h,int weight){}}
    void addView(Object child,LayoutParams p){children.add(child);}
  }
  static class OtherPanel {
    void back(){}boolean onBackPressed(){return false;}boolean handleKey(String s){return false;}
    boolean isVideoMode(){return false;}boolean isFullscreen(){return false;}
    boolean dismissSettings(){return false;}boolean exitFullscreenForBack(){return false;}
  }
  static class Community {boolean back(){return false;}}
  final Deque<Runnable> history=new ArrayDeque<>();
  final Map<String,Boolean> retainedBrowserFullscreen=new HashMap<>();
  final List<EditText> fields=new ArrayList<>();
  final List<TextView> labels=new ArrayList<>();
  final List<int[]> notifications=new ArrayList<>();
  OtherPanel portableGames,mrpGame,camera,mediaPanel,onlineMusicPage,flashPlayer,browser;
  Community maopaoCommunity;
  Object overlay;Runnable overlayMenuBack;
  int browserPreviousLcdRotation=-1;
  boolean powered=true,booting,mediaWindowFullscreen,javaRunning,liveResult=true;
  TextView left=new TextView(),right=new TextView();
  EditText editing,keyboardFocus,formSelection;
  Runnable leftAction,rightAction,keyboardComplete,currentPage,refresh;
  List<DeviceServices.Row> rows;RowAction rowAction;
  String title,noticeTitle,noticeText;int selected=-1,bases,errors,fg;
  int notificationWidth,notificationHeight,notificationWrites;
  void base(String name,Runnable redraw){
    title=name;currentPage=redraw;fields.clear();labels.clear();rows=null;
    editing=null;keyboardComplete=null;formSelection=null;selected=-1;bases++;
  }
  void list(String name,List<DeviceServices.Row> r,RowAction a,Runnable redraw){
    base(name,redraw);rows=r;rowAction=a;refresh=redraw;
  }
  LinearLayout form(){return new LinearLayout();}LinearLayout vertical(){return new LinearLayout();}
  EditText field(LinearLayout parent,String hint,String initial,boolean numeric,int height){
    EditText e=new EditText(this,numeric);e.setText(initial);fields.add(e);return e;
  }
  TextView label(String text,int size,int color){TextView v=new TextView();v.setText(text);labels.add(v);return v;}
  void innerKeyboard(LinearLayout parent,EditText e,boolean calc){keyboardFocus=e;e.requestFocus();}
  void selectFormControl(EditText e){formSelection=e;}
  void select(int n){selected=n;}void accept(){}
  void notice(String name,String text){noticeTitle=name;noticeText=text;}
  void playEffect(NokiaSoundEffects.Effect effect){if(effect==NokiaSoundEffects.Effect.ERROR)errors++;}
  boolean setInlineCanvasResolution(int w,int h){
    notifications.add(new int[]{w,h});notificationWidth=graphics().getJavaInternalWidth();
    notificationHeight=graphics().getJavaInternalHeight();notificationWrites=writes;return liveResult;
  }
  boolean isRuntimeForeground(){return false;}void tapRuntime(String k){}
  void mrpCommand(String k){}void setMediaFullscreen(boolean v){mediaWindowFullscreen=v;}
  void resetMediaDisplay(){}void home(){base("home",this::home);}void dismissOverlay(){overlay=null;}
  GameGraphicsSettings graphics(){return new GameGraphicsSettings(this);}
  /*METHODS*/
  void choose(String key){
    for(DeviceServices.Row r:rows)if(r.key.equals(key)){RowAction action=rowAction;action.accept(r);return;}
    throw new AssertionError("Missing row "+key+" at "+title);
  }
  void input(String w,String h){fields.get(0).setText(w);fields.get(1).setText(h);}
  static int checks,contracts;
  static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
  static void contract(String name,Runnable test){test.run();contracts++;System.out.println("PASS "+name);}
  public static void main(String[] args){
    contract("preset and custom selection reads saved dimensions without writing",()->{
      MainActivity h=new MainActivity();h.javaResolutionOptions();
      check(h.rows.size()==10&&h.selected==4,"default 240x320 preset selection");
      check(h.saved.isEmpty()&&h.writes==0,"opening preserves missing preferences");
      int[][] sizes=JavaResolutionPolicy.presets();
      for(int n=0;n<sizes.length;n++){
        h.saved.put("java_internal_width",sizes[n][0]);h.saved.put("java_internal_height",sizes[n][1]);
        h.javaResolutionOptions();check(h.selected==n,"select preset "+n);
      }
      h.saved.put("java_internal_width",240);h.saved.put("java_internal_height",208);
      h.javaResolutionOptions();check(h.selected==9,"both dimensions must match a preset");
      check(h.rows.get(9).detail.contains("240×208"),"custom summary shows saved dimensions");
      check(h.writes==0&&h.notifications.isEmpty(),"selection lookup does not save or notify");
      h.refresh.run();check(h.selected==9,"refresh keeps custom selected");
    });
    contract("custom entry prefills numeric fields and saves both dimensions through footer",()->{
      MainActivity h=new MainActivity();h.saved.put("java_internal_width",333);h.saved.put("java_internal_height",777);
      h.saved.put("java_upscale",4);h.saved.put("sis_internal_width",176);
      h.javaResolutionOptions();h.choose("custom");
      check(h.history.size()==1&&h.title.equals("自定义 Java 分辨率"),"custom push opens editor");
      check(h.fields.size()==2&&h.fields.get(0).getText().equals("333")&&h.fields.get(1).getText().equals("777"),"both saved values prefilled");
      for(EditText field:h.fields)check(field.numeric&&field.inputType==2&&field.selectAllOnFocus,"numeric field usable for replacement");
      check(h.keyboardFocus==h.fields.get(0)&&h.editing==h.fields.get(0)&&h.fields.get(0).allSelected,"keyboard starts on width");
      check(h.left.getText().equals("保存")&&h.right.getText().equals("取消"),"save and cancel footer");
      h.input("321","567");h.leftAction.run();
      check(h.graphics().getJavaInternalWidth()==321&&h.graphics().getJavaInternalHeight()==567,"custom dimensions persisted");
      check(h.writes==1&&h.edits==1,"both dimensions saved in one apply");
      check(h.title.equals("Java 内部逻辑分辨率")&&h.history.isEmpty()&&h.selected==9,"save returns to menu and selects custom");
      check(h.noticeText.contains("321×567")&&h.noticeText.contains("下次启动 Java"),"saved dimensions and startup feedback");
      check(h.notifications.isEmpty()&&!h.javaRunning,"offline save must not start a game");
      check(h.saved.get("java_upscale").equals(4)&&h.saved.get("sis_internal_width").equals(176),"other settings retained");
      h.choose("custom");check(h.fields.get(0).getText().equals("321")&&h.fields.get(1).getText().equals("567"),"reopen restores custom size");
      h.input("176","220");h.keyboardComplete.run();
      check(h.selected==3&&h.writes==2&&h.history.isEmpty(),"keyboard completion saves and selects matching preset");
    });
    contract("invalid width or height keeps the real editor and all input for correction",()->{
      MainActivity h=new MainActivity();h.javaResolutionOptions();h.choose("custom");
      EditText width=h.fields.get(0),height=h.fields.get(1);Runnable redraw=h.currentPage;
      int bases=h.bases;Map<String,Object> before=new HashMap<>(h.saved);
      for(boolean badWidth:new boolean[]{true,false})for(String bad:new String[]{"","63","1281","abc","+240","2147483648"}){
        h.input(badWidth?bad:"1234",badWidth?"567":bad);Runnable save=h.leftAction;save.run();
        check(h.saved.equals(before)&&h.writes==0&&h.edits==0,"invalid input must not persist "+bad);
        check(h.bases==bases&&h.currentPage==redraw&&h.history.size()==1,"validation stays on the editor");
        check(h.fields.get(0)==width&&h.fields.get(1)==height,"same input fields retained");
        check(width.getText().equals(badWidth?bad:"1234")&&height.getText().equals(badWidth?"567":bad),"invalid draft retained");
        check(h.editing==(badWidth?width:height)&&h.formSelection==h.editing&&h.editing.allSelected,"offending field focused for correction");
        check(h.labels.get(2).getText().contains(badWidth?"宽度":"高度")&&h.labels.get(2).getText().contains("64..1280"),"visible field-specific range error");
        check(h.leftAction==save&&h.keyboardComplete==save&&h.notifications.isEmpty(),"save callback remains available without runtime change");
      }
      h.input("64","1280");h.leftAction.run();
      check(h.writes==1&&h.graphics().getJavaInternalWidth()==64&&h.graphics().getJavaInternalHeight()==1280,"corrected boundary values save");
      check(h.history.isEmpty()&&h.selected==9,"corrected save returns normally");
    });
    contract("cancel and back discard edits without modifying saved dimensions",()->{
      MainActivity h=new MainActivity();h.saved.put("java_internal_width",321);h.saved.put("java_internal_height",567);
      Map<String,Object> before=new HashMap<>(h.saved);h.javaResolutionOptions();h.choose("custom");h.input("999","888");
      h.rightAction.run();
      check(h.saved.equals(before)&&h.writes==0&&h.notifications.isEmpty(),"cancel never saves or notifies");
      check(h.history.isEmpty()&&h.title.equals("Java 内部逻辑分辨率")&&h.selected==9,"cancel pops back to selected custom");
      h.choose("custom");check(h.fields.get(0).getText().equals("321")&&h.fields.get(1).getText().equals("567"),"cancelled draft not restored");
      h.back();check(h.history.isEmpty()&&h.writes==0,"hardware back also leaves without saving");
    });
    contract("running Java receives exact saved dimensions and keeps restart guidance",()->{
      MainActivity h=new MainActivity();h.javaRunning=true;h.javaResolutionOptions();h.choose("custom");h.input("1234","567");
      h.leftAction.run();
      check(h.notifications.size()==1&&Arrays.equals(h.notifications.get(0),new int[]{1234,567}),"custom save notifies once with both dimensions");
      check(h.notificationWidth==1234&&h.notificationHeight==567&&h.notificationWrites==1,"both dimensions saved before live update");
      check(h.javaRunning&&h.noticeText.contains("已通知当前游戏尺寸改变")&&h.noticeText.contains("需重新启动"),"live game retained with restart guidance");
      h.choose("320x240");check(h.selected==5&&h.notifications.size()==2,"preset save refreshes selection and notifies");
      check(Arrays.equals(h.notifications.get(1),new int[]{320,240})&&h.writes==2,"preset dimensions use the same save path");
      h.liveResult=false;h.choose("custom");h.input("1280","64");h.leftAction.run();
      check(h.notifications.size()==3&&h.noticeText.contains("尚未确认尺寸更新")
          &&h.noticeText.contains("请重新启动 Java 游戏")&&!h.noticeText.contains("已通知当前游戏"),"unconfirmed live update explicitly requires restart");
      check(h.javaRunning&&h.writes==3&&h.graphics().getJavaInternalWidth()==1280
          &&h.graphics().getJavaInternalHeight()==64,"unconfirmed live update retains saved dimensions and running game");
    });
    contract("settings setter rejects invalid pairs before opening a preference editor",()->{
      MainActivity h=new MainActivity();h.graphics().setJavaInternalSize(321,567);
      Map<String,Object> before=new HashMap<>(h.saved);
      for(int[] invalid:new int[][]{{63,320},{240,63},{1281,320},{240,1281}}){
        try{h.graphics().setJavaInternalSize(invalid[0],invalid[1]);throw new AssertionError("invalid pair accepted");}
        catch(IllegalArgumentException expected){}
        check(h.saved.equals(before)&&h.edits==1&&h.writes==1,"invalid pair must not partially save or default");
      }
    });
    System.out.println("Java resolution UI: "+checks+" checks across "+contracts+" production callback contracts passed");
  }
}'''.replace('/*METHODS*/', methods),
}
runtime = ROOT / 'runtime/jlmod/src/java'
activity = (runtime / 'javax/microedition/shell/MicroActivity.java').read_text()
canvas = (runtime / 'javax/microedition/lcdui/Canvas.java').read_text()
activity_methods = '\n'.join(block(activity, signature) for signature in [
    'public final void launchInlineMidlet(',
    'public final void setInlineDefaultCanvasResolution(',
    'public final boolean setInlineCanvasResolution(',
])
canvas_methods = '\n'.join(block(canvas, signature) for signature in [
    'public static void setHostLogicalResolution(',
    'public void updateSize()',
])
sources.update({
    'ru/playsoftware/j2meloader/config/ProfileModel.java': '''package ru.playsoftware.j2meloader.config;
import java.io.File;
public class ProfileModel {
  public final File dir;public int screenWidth=240,screenHeight=320,graphicsMode,screenPadding,
      screenScaleRatio=100,screenScaleType=2,screenGravity=2;
  public boolean showKeyboard,forceFullscreen;public String unrelated="preserved";
  public ProfileModel(File dir){this.dir=dir;}
  public ProfileModel copy(){ProfileModel p=new ProfileModel(dir);p.screenWidth=screenWidth;p.screenHeight=screenHeight;
    p.graphicsMode=graphicsMode;p.showKeyboard=showKeyboard;p.forceFullscreen=forceFullscreen;p.unrelated=unrelated;return p;}
}''',
    'ru/playsoftware/j2meloader/config/ProfilesManager.java': '''package ru.playsoftware.j2meloader.config;
import java.io.*;import java.nio.file.*;import java.util.*;
public class ProfilesManager {
  public static final Map<String,ProfileModel> saved=new HashMap<>();public static boolean fail;public static int writes;
  public static boolean saveConfig(ProfileModel p){
    writes++;if(fail)return false;
    try{Files.createDirectories(p.dir.toPath());Files.writeString(p.dir.toPath().resolve("profile.json"),"profile");}
    catch(IOException e){throw new AssertionError(e);}
    saved.put(p.dir.getAbsolutePath(),p.copy());return true;
  }
}''',
    'javax/microedition/lcdui/Displayable.java': '''package javax.microedition.lcdui;
public class Displayable {public static int width=240,height=320,updates;
  public static void setVirtualSize(int w,int h){width=w;height=h;updates++;}}
''',
    'javax/microedition/lcdui/Canvas.java': '''package javax.microedition.lcdui;
import java.util.*;import javax.microedition.lcdui.graphics.PresentationPolicy;
import ru.playsoftware.j2meloader.config.ProfileModel;
public class Canvas {
  public static final List<Canvas> liveCanvases=new ArrayList<>();
  public static class Handler {final ArrayDeque<Runnable> pending=new ArrayDeque<>();
    public void post(Runnable r){pending.add(r);}public void drain(){while(!pending.isEmpty())pending.remove().run();}}
  public static class CanvasEvent {public static final int SIZE_CHANGED=1;public final Canvas canvas;public final int width,height;
    CanvasEvent(Canvas c,int w,int h){canvas=c;width=w;height=h;}
    public static CanvasEvent getInstance(Canvas c,int kind,int w,int h){return new CanvasEvent(c,w,h);}}
  public static class Display {public static final List<CanvasEvent> events=new ArrayList<>();
    public static void postEvent(CanvasEvent e){events.add(e);}}
  static class Rect {float left,top,right,bottom;void set(float l,float t,float r,float b){left=l;top=t;right=r;bottom=b;}
    float width(){return right-left;}float height(){return bottom-top;}}
  static class SkinLayer {static SkinLayer getInstance(){return null;}boolean hasDisplayFrame(){return false;}
    void resize(Rect r,int x,int y,int w,int h){}}
  static class VirtualKeyboard {boolean isPhone(){return false;}float getPhoneKeyboardHeight(int w,int h){return 0;}}
  static class ContextHolder {static VirtualKeyboard getVk(){return null;}}
  static class Image {int width,height;static Image createImage(int w,int h){Image i=new Image();i.setSize(w,h);return i;}
    int getWidth(){return width;}int getHeight(){return height;}void setSize(int w,int h){width=w;height=h;}}
  static class Renderer {void updateSize(float l,float t,float r,float b,float h,float w){}}
  static class SoftBar {final Rect bounds=new Rect();float textScale=1,barHeight;void resize(){bounds.set(0,0,0,barHeight);}}
  public final Handler presentationHandler=new Handler();final Object bufferLock=new Object();
  final ProfileModel settings=new ProfileModel(null);final Rect virtualScreen=new Rect();final SoftBar softBar=new SoftBar();
  Renderer renderer=new Renderer();Image offscreenCopy;Object presentationGraphics=new Object();
  public boolean hostViewportOverride=true,visible;static boolean presentationStretch;
  public int hostLogicalWidth=240,hostLogicalHeight=320,hostLogicalContentHeight,width,height,maxHeight,
      displayWidth=800,displayHeight=400,onWidth,onHeight,onX,onY,logicalLayoutHeight,cancels,flushes;
  float logicalSoftBarTextScale=1;static float[] hostPresentationPixelScale={1,1};
  public Canvas(float barHeight,boolean hosted){softBar.barHeight=barHeight;hostViewportOverride=hosted;
    updateSize();liveCanvases.add(this);}
  public void cancelPointerInput(){cancels++;}public void flushToScreen(){flushes++;}
  void refreshControlLayout(){}void repaintInternal(){}float[] textureLimits(Image i){return new float[]{1,1};}
  public int backingWidth(){return offscreenCopy.width;}public int backingHeight(){return offscreenCopy.height;}
  public static void drain(){for(Canvas c:liveCanvases)c.presentationHandler.drain();}
  public static void reset(){liveCanvases.clear();Display.events.clear();}
  public static void setPresentationGraphicsOverride(String f,int s){}
  public static void setPresentationStretch(boolean s){presentationStretch=s;}
''' + canvas_methods + '\n}',
    'javax/microedition/shell/MicroActivity.java': '''package javax.microedition.shell;
import java.io.*;import ru.playsoftware.j2meloader.config.*;import javax.microedition.lcdui.*;
public class MicroActivity {
  public static class FrameLayout {public static class LayoutParams {LayoutParams(int w,int h){}}
    void removeAllViews(){}void addView(Object o,LayoutParams p){}}
  static class Config {static File workDir;static final String MIDLET_CONFIGS_DIR="profiles/",MIDLET_CONFIG_FILE="profile.json";
    static void initializeInlineWorkDir(File d){workDir=d;}}
  static class ContextHolder {static void setAppContext(Object c){}static void setCurrentActivity(Object c){}static void setVk(Object c){}}
  static class MidletThread {static void destroyApp(){}}
  static class OverlayView {OverlayView(Object c,Object a){}}
  public static class MicroLoader {public ProfileModel params;final String path;public int configurations;
    MicroLoader(String p){path=p;}boolean init(){params=ProfilesManager.saved.get(new File(Config.workDir,
      Config.MIDLET_CONFIGS_DIR+new File(path).getName()).getAbsolutePath()).copy();return true;}
    void applyConfiguration(){configurations++;Displayable.setVirtualSize(params.screenWidth,params.screenHeight);}
    int getMenuKeyCode(){return 0;}}
  public boolean inlineHost=true,inlineActive;public MicroLoader microLoader;public Throwable error;
  int inlineDefaultCanvasWidth,inlineDefaultCanvasHeight,menuKey;String pendingInlinePath,pendingInlineTitle,
      inlineAppPath,inlineAppName,appPath,appName;FrameLayout inlineContainer,pendingInlineContainer;Object inlineOverlay;
  Object getApplicationContext(){return this;}void onInlineControlsReady(Object o){}void loadInlineMIDlet(){}
  void clearInlineViews(){}void onInlineRuntimeError(String message,Throwable failure){error=failure;}
''' + activity_methods + '\n}',
    'com/nokia/mid/payment/IAPClientPaymentManager.java': '''package com.nokia.mid.payment;
public class IAPClientPaymentManager {public static void resetRuntime(){}}''',
    'com/nokia/ultra/RuntimeResolutionHarness.java': '''package com.nokia.ultra;
import java.nio.file.*;import javax.microedition.shell.MicroActivity;import javax.microedition.lcdui.*;
import ru.playsoftware.j2meloader.config.*;
public class RuntimeResolutionHarness {
  static int checks,contracts;
  static void check(boolean v,String message){checks++;if(!v)throw new AssertionError(message);}
  static void contract(String name,Runnable test){test.run();contracts++;System.out.println("PASS "+name);}
  public static void main(String[] args)throws Exception {
    Path work=Path.of(args[0]);Path app=Files.createDirectories(work.resolve("converted/game"));
    contract("saved custom size reaches new and existing MIDlet profiles at launch",()->{
      MainActivity settings=new MainActivity();settings.graphics().setJavaInternalSize(321,567);
      MicroActivity h=new MicroActivity();h.setInlineDefaultCanvasResolution(settings.graphics().getJavaInternalWidth(),
          settings.graphics().getJavaInternalHeight());h.launchInlineMidlet(app.toString(),"game",new MicroActivity.FrameLayout());
      check(h.error==null&&h.inlineActive,"new profile starts normally");
      check(h.microLoader.params.screenWidth==321&&h.microLoader.params.screenHeight==567,"launch reads both saved dimensions");
      check(Displayable.width==321&&Displayable.height==567,"configuration applies saved size before MIDlet starts");
      ProfileModel profile=h.microLoader.params;profile.screenWidth=176;profile.screenHeight=208;
      profile.unrelated="existing-profile";ProfilesManager.saveConfig(profile);
      settings.graphics().setJavaInternalSize(64,1280);h=new MicroActivity();
      h.setInlineDefaultCanvasResolution(settings.graphics().getJavaInternalWidth(),settings.graphics().getJavaInternalHeight());
      h.launchInlineMidlet(app.toString(),"game",new MicroActivity.FrameLayout());
      check(h.error==null&&h.microLoader.params.screenWidth==64&&h.microLoader.params.screenHeight==1280,"explicit saved size overrides existing profile");
      ProfileModel saved=ProfilesManager.saved.get(profile.dir.getAbsolutePath());
      check(saved.screenWidth==64&&saved.screenHeight==1280&&saved.unrelated.equals("existing-profile"),"profile persists exact new size and retains unrelated settings");
    });
    contract("live profile save failure and inactive runtime leave all geometry unchanged",()->{
      MicroActivity h=new MicroActivity();h.launchInlineMidlet(app.toString(),"game",new MicroActivity.FrameLayout());
      Canvas.reset();Canvas c=new Canvas(0,true);int updates=Displayable.updates,writes=ProfilesManager.writes;
      ProfilesManager.fail=true;check(!h.setInlineCanvasResolution(1234,567),"failed profile save is reported");ProfilesManager.fail=false;
      check(h.microLoader.params.screenWidth==64&&h.microLoader.params.screenHeight==1280,"failed save rolls back both profile dimensions");
      check(Displayable.updates==updates&&c.presentationHandler!=null&&c.cancels==0,"failed save never updates Canvas or Displayable");
      Canvas.drain();check(c.width==240&&c.height==320&&Canvas.Display.events.isEmpty(),"failed save queues no geometry update");
      check(ProfilesManager.writes==writes+1,"one profile write attempted");
      h.inlineActive=false;check(!h.setInlineCanvasResolution(321,567),"inactive game rejects update");h.inlineActive=true;
      check(!h.setInlineCanvasResolution(63,567)&&!h.setInlineCanvasResolution(321,1281),"invalid dimensions rejected by runtime boundary");
      check(ProfilesManager.writes==writes+1&&Displayable.updates==updates,"invalid or inactive update cannot save or notify");
    });
    contract("live update resizes hidden fullscreen and softbar Canvases using real geometry",()->{
      MicroActivity h=new MicroActivity();h.launchInlineMidlet(app.toString(),"game",new MicroActivity.FrameLayout());
      Canvas.reset();Canvas full=new Canvas(0,true),bar=new Canvas(40,true),external=new Canvas(0,false);
      int oldBarHeight=bar.height;
      check(h.setInlineCanvasResolution(320,240),"valid runtime update is acknowledged");
      check(Displayable.width==320&&Displayable.height==240,"logical Displayable size changes immediately");
      check(full.width==240&&full.height==320,"Canvas updates remain on presentation handler");Canvas.drain();
      check(full.width==320&&full.height==240&&full.backingWidth()==320&&full.backingHeight()==240,"hidden fullscreen Canvas and copy resize");
      check(bar.width==320&&bar.height==216&&bar.backingHeight()==216,"softbar Canvas recomputes content height after logical resize; old="+oldBarHeight+", actual="+bar.height);
      check(full.displayWidth==800&&full.displayHeight==400&&bar.displayWidth==800&&bar.displayHeight==400,"LCD viewport remains unchanged");
      check(external.width==240&&external.height==320&&external.cancels==0,"unhosted Canvas is untouched");
      check(full.cancels==1&&bar.cancels==1&&full.flushes==1&&bar.flushes==1,"hidden hosted Canvases cancel stale pointers and refresh");
      check(Canvas.Display.events.size()==2&&Canvas.Display.events.get(0).width==320
          &&Canvas.Display.events.get(1).height==216,"one exact sizeChanged notification per changed Canvas");
      h.setInlineCanvasResolution(320,240);Canvas.drain();check(Canvas.Display.events.size()==2,"same size does not send duplicate sizeChanged");
    });
    System.out.println("Java resolution runtime: "+checks+" checks across "+contracts+" production boundary contracts passed");
  }
}''',
})
for name in ['GameGraphicsSettings', 'GameGraphicsPolicy', 'JavaResolutionPolicy']:
    sources[f'com/nokia/ultra/{name}.java'] = (APP / f'{name}.java').read_text()
sources['javax/microedition/lcdui/graphics/PresentationPolicy.java'] = (ROOT / 'runtime/jlmod/src/java/javax/microedition/lcdui/graphics/PresentationPolicy.java').read_text()
java_home = os.environ.get('JAVA_HOME')
if not java_home:
    candidate = Path('/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64')
    if candidate.exists():
        java_home = str(candidate)
javac = str(Path(java_home) / 'bin/javac') if java_home else shutil.which('javac')
java = str(Path(java_home) / 'bin/java') if java_home else shutil.which('java')
if not javac or not java:
    raise SystemExit('A JDK is required')
with tempfile.TemporaryDirectory(prefix='java-resolution-ui-') as temporary:
    root = Path(temporary)
    for relative, content in sources.items():
        path = root / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)
    subprocess.run([javac, '-encoding', 'UTF-8', '-d', str(root / 'classes'),
                    *[str(root / relative) for relative in sources]], check=True)
    subprocess.run([java, '-cp', str(root / 'classes'), 'com.nokia.ultra.MainActivity'], check=True)
    subprocess.run([java, '-cp', str(root / 'classes'), 'com.nokia.ultra.RuntimeResolutionHarness',
                    str(root / 'midlet-work')], check=True)
