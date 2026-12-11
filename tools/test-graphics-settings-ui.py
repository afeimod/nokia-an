#!/usr/bin/env python3
"""Run real MainActivity graphics menus/callbacks with host UI/runtime spies.

Compiles production preference/policy sources and verbatim extracted menu methods.
The harness executes list and floating-sheet callbacks; it does not render Android UI.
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


signatures = [
    'private static String gameFrameRateLabel(',
    'private void gameSettings()',
    'private void gameTypeSettings(',
    'private void javaAspectOptions()',
    'private void gameFilterOptions(',
    'private void gameUpscaleOptions(',
    'private String applyLiveGameGraphics(',
    'private void showMrpGraphicsChoices(',
    'private String mrpFilterSummary(',
    'private void mrpGraphicsOptions(',
    'private void mrpFilterOptions(',
    'private void mrpUpscaleOptions(',
    'private void mrpAspectOptions(',
    'private String applyLiveMrpGraphics()',
]
methods = '\n'.join(block(source, signature) for signature in signatures)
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
  public int writes;
  public Context getApplicationContext(){return this;}
  public SharedPreferences getSharedPreferences(String name,int mode){
    if(!name.equals("game_graphics"))throw new AssertionError("unexpected preferences "+name);
    return new SharedPreferences(){
      public String getString(String k,String d){Object v=saved.get(k);return v==null?d:(String)v;}
      public int getInt(String k,int d){Object v=saved.get(k);return v==null?d:(Integer)v;}
      public boolean getBoolean(String k,boolean d){Object v=saved.get(k);return v==null?d:(Boolean)v;}
      public Editor edit(){return new Editor(){
        public Editor putString(String k,String v){saved.put(k,v);return this;}
        public Editor putInt(String k,int v){saved.put(k,v);return this;}
        public Editor putBoolean(String k,boolean v){saved.put(k,v);return this;}
        public void apply(){writes++;}
      };}
    };
  }
}''',
    'javax/microedition/lcdui/Canvas.java': '''package javax.microedition.lcdui;
public class Canvas {
  public static String filter;public static int scale,updates,stretchUpdates;public static boolean stretch;
  public static void setPresentationGraphicsOverride(String f,int s){filter=f;scale=s;updates++;}
  public static void setPresentationStretch(boolean s){stretch=s;stretchUpdates++;}
  public static String getRenderScaleStatus(){return "actual Java raster";}
  public static String getPresentationStatus(){return "actual Java filter";}
}''',
    'com/nokia/ultra/MainActivity.java': '''package com.nokia.ultra;
import java.util.*;
class DeviceServices {
  static class Row {final String title,detail,key;Row(String t,String d,String k){title=t;detail=d;key=k;}}
}
class GameFrameRateSettings {
  GameFrameRateSettings(android.content.Context c){}
  String getJavaMode(){return "native";}String getSisMode(){return "native";}
}
public class MainActivity extends android.content.Context {
  interface RowAction {void accept(DeviceServices.Row row);}
  static class Mrp {
    int updates,stretches;boolean stretch;String filter;int scale;
    void setStretchToFill(boolean v){stretch=v;stretches++;}
    void updateGraphics(String f,int s){filter=f;scale=s;updates++;}
    String getGraphicsStatus(){return "actual MRP: "+filter+"/"+scale+"/"+stretch;}
  }
  static class NativePresentation {
    int updates;String getGraphicsStatus(){return "actual SIS";}
    void updateGraphics(String f,int s){updates++;}
  }
  static class Eka {int updates;boolean setRenderScale(int s){updates++;return true;}}
  Mrp mrpGame;NativePresentation nativePresentation;final Eka eka=new Eka();
  boolean javaRunning,nativeRunning,nativeLaunchReady,nativeAttached;
  List<DeviceServices.Row> rows;RowAction rowAction;Runnable refresh,overlayMenuBack;
  String title,noticeTitle,noticeText,sheetText;String[] labels;Runnable[] callbacks;
  int selected=-1,lists,sheets,pushes,nativeBuffers,otherMenus;
  boolean floating;
  void list(String t,List<DeviceServices.Row> r,RowAction a,Runnable f){
    title=t;rows=r;rowAction=a;refresh=f;selected=-1;lists++;floating=false;
  }
  void sheetContent(String t,String text,String[] ls,Runnable[] cs){
    title=t;sheetText=text;labels=ls;callbacks=cs;rows=null;selected=-1;sheets++;floating=true;
  }
  void foot(String a,Runnable ar,String b,Runnable br){}
  void select(int n){selected=n;}
  void notice(String t,String text){noticeTitle=t;noticeText=text;}
  void push(Runnable r){pushes++;r.run();}
  void accept(){}void back(){}void mrpOptions(){otherMenus++;}
  void gameFrameRateOptions(boolean j){otherMenus++;}
  void javaResolutionOptions(){otherMenus++;}
  void gameCompositePresets(boolean j){otherMenus++;}
  void mrpCompositeOptions(boolean f){otherMenus++;}
  void updateNativeRenderBuffer(){nativeBuffers++;}
   void applyEffectiveLcdScreenFilter(){}
  /*METHODS*/
  DeviceServices.Row row(String key){
    if(rows!=null)for(DeviceServices.Row r:rows)if(r.key.equals(key))return r;
    throw new AssertionError("Missing row "+key+" at "+title);
  }
  boolean hasRow(String key){return rows!=null&&rows.stream().anyMatch(r->r.key.equals(key));}
  void choose(String key){DeviceServices.Row r=row(key);RowAction a=rowAction;a.accept(r);}
  void chooseSheet(String text){
    for(int i=0;i<labels.length;i++)if(labels[i].equals(text)||labels[i].startsWith(text+"\\n")){
      Runnable action=callbacks[i];action.run();return;
    }
    throw new AssertionError("Missing sheet choice "+text+" at "+title);
  }
  GameGraphicsSettings graphics(){return new GameGraphicsSettings(this);}
  static int checks,contracts;
  static void check(boolean v,String message){checks++;if(!v)throw new AssertionError(message);}
  static void contract(String name,Runnable test){test.run();contracts++;System.out.println("PASS "+name);}
  public static void main(String[] args){
    contract("default summaries and Java-only aspect navigation",()->{
      MainActivity h=new MainActivity();h.gameSettings();
      for(String key:new String[]{"java","sis","mrp"}){
        check(h.row(key).detail.contains("原始像素"),key+" nearest summary");
        check(h.row(key).detail.contains("2×"),key+" two-times summary");
      }
      check(h.saved.isEmpty()&&h.writes==0,"opening menus must not persist defaults");
      h.choose("java");check(h.hasRow("aspect")&&h.row("aspect").detail.equals("保持比例"),"Java fit row");
      int pushes=h.pushes;h.choose("aspect");check(h.title.equals("Java 画面比例")&&h.pushes==pushes+1,"Java aspect callback push");
      check(h.selected==0&&h.rows.size()==2,"Java initial fit selection");
      h.gameTypeSettings(false);check(!h.hasRow("aspect")&&h.rows.size()==6,"SIS must not add aspect row");
      h.gameSettings();h.choose("mrp");check(h.title.equals("冒泡 / MRP 画面设置")&&h.hasRow("aspect"),"MRP root navigation");
    });
    contract("Java aspect saves selection, redraws menu and applies without starting runtime",()->{
      MainActivity h=new MainActivity();h.saved.put("sis_stretch",false);h.saved.put("mrp_stretch",true);
      int updates=javax.microedition.lcdui.Canvas.updates;
      h.javaAspectOptions();h.choose("stretch");
      check(h.graphics().isStretch(true)&&h.selected==1,"Java saved stretch and highlighted selection");
      check(javax.microedition.lcdui.Canvas.stretch&&javax.microedition.lcdui.Canvas.scale==2
          &&"nearest".equals(javax.microedition.lcdui.Canvas.filter),"Java actual apply settings");
      check(javax.microedition.lcdui.Canvas.updates==updates+1,"one Java graphics apply");
      check(h.noticeText.contains("拉伸全屏")&&h.noticeText.contains("新启动"),"inactive Java saved feedback");
      check(!h.javaRunning&&h.mrpGame==null&&!h.nativeRunning,"selection must not launch a runtime");
      check(!h.graphics().isStretch(false)&&h.graphics().isMrpStretch(),"engine aspect choices stay independent");
      h.gameTypeSettings(true);check(h.row("aspect").detail.equals("拉伸全屏"),"Java parent shows saved choice");
      h.javaRunning=true;h.javaAspectOptions();h.choose("fit");
      check(!h.graphics().isStretch(true)&&h.selected==0&&!javax.microedition.lcdui.Canvas.stretch,"Java return to fit");
      check(h.noticeText.contains("下一帧")&&h.javaRunning,"running Java feedback retains runtime");
    });
    contract("saved legacy values survive opening and selecting ordinary MRP menus",()->{
      MainActivity h=new MainActivity();h.saved.put("java_filter","linear");h.saved.put("java_upscale",1);
      h.saved.put("sis_filter","crt");h.saved.put("sis_upscale",4);
      h.saved.put("mrp_filter","sharp");h.saved.put("mrp_upscale",3);h.saved.put("mrp_stretch",true);
      Map<String,Object> before=new HashMap<>(h.saved);h.gameSettings();
      check(h.row("java").detail.contains("平滑")&&h.row("java").detail.contains("1×"),"saved Java linear/1 visible");
      h.mrpGraphicsOptions(false);check(h.row("aspect").detail.equals("拉伸全屏"),"saved MRP aspect feedback");
      check(h.row("filter").detail.equals(GameGraphicsPolicy.filterLabel("sharp"))&&h.row("scale").detail.contains("3×"),"saved MRP image summary");
      check(before.equals(h.saved)&&h.writes==0,"menu read must not migrate saved choices");
      h.choose("aspect");check(!h.floating&&h.title.equals("MRP 画面比例"),"ordinary aspect route");
      h.choose("fit");check(!h.graphics().isMrpStretch()&&h.noticeText.contains("新启动 MRP"),"inactive MRP saves fit");
      check(h.mrpGame==null&&!h.nativeRunning&&!h.javaRunning,"inactive MRP must remain stopped");
      check(h.graphics().getFilter(true).equals("linear")&&h.graphics().getUpscale(true)==1
          &&h.graphics().getFilter(false).equals("crt")&&h.graphics().getUpscale(false)==4,"MRP must not overwrite other engines");
      h.mrpGraphicsOptions(false);h.choose("filter");h.choose("hq2x");
      check(h.graphics().getMrpFilter().equals("hq2x")&&h.noticeText.contains("新启动 MRP"),"ordinary filter saves offline");
      h.mrpGraphicsOptions(false);h.choose("scale");h.choose("4");
      check(h.graphics().getMrpUpscale()==4&&h.noticeText.contains("4×"),"ordinary multiplier saves feedback");
    });
    contract("ordinary MRP callbacks apply to exact running object",()->{
      MainActivity h=new MainActivity();Mrp game=h.mrpGame=new Mrp();
      h.mrpGraphicsOptions(false);h.choose("aspect");h.choose("stretch");
      check(h.mrpGame==game&&game.stretch&&game.updates==1&&game.stretches==1,"live aspect retains running object");
      check(game.filter.equals("nearest")&&game.scale==2&&h.noticeText.contains("无需重新启动"),"live defaults and feedback");
      h.mrpGraphicsOptions(false);h.choose("filter");h.choose("crt");
      h.mrpGraphicsOptions(false);h.choose("scale");h.choose("3");
      check(game.updates==3&&game.stretches==3&&game.filter.equals("crt")&&game.scale==3&&game.stretch,"all live graphics choices");
      h.mrpGraphicsOptions(false);check(h.row("aspect").detail.equals("拉伸全屏")&&h.row("scale").detail.contains("3×"),"ordinary root saved feedback");
      h.choose("status");check(h.noticeText.equals(game.getGraphicsStatus()),"runtime status is current object's actual status");
    });
    contract("floating MRP routes use sheet callbacks and never push ordinary screens",()->{
      MainActivity h=new MainActivity();h.mrpGraphicsOptions(true);
      check(h.sheets==0&&h.rows==null,"floating menu requires running MRP");
      Mrp game=h.mrpGame=new Mrp();h.mrpGraphicsOptions(true);
      check(h.floating&&h.sheets==1&&h.sheetText.contains("进度保留"),"floating graphics root sheet");
      h.chooseSheet("画面比例");check(h.title.equals("MRP 画面比例")&&h.floating,"floating aspect route");
      h.chooseSheet("拉伸全屏");check(h.graphics().isMrpStretch()&&game.stretch&&game.updates==1,"floating aspect callback persists and applies");
      check(h.noticeText.contains("拉伸全屏")&&h.noticeText.contains("无需重新启动"),"floating saved feedback");
      h.overlayMenuBack.run();check(h.title.equals("冒泡 / MRP 画面设置")&&h.labels[3].contains("拉伸全屏"),"floating back shows saved aspect");
      h.chooseSheet("画面滤镜");h.chooseSheet("清晰锐化");
      check(game.filter.equals("sharp")&&h.graphics().getMrpFilter().equals("sharp"),"floating filter callback");
      h.overlayMenuBack.run();h.overlayMenuBack.run();h.chooseSheet("呈现缓冲倍率");h.chooseSheet("4× 呈现倍率");
      check(game.scale==4&&h.graphics().getMrpUpscale()==4,"floating multiplier callback");
      h.overlayMenuBack.run();h.chooseSheet("画面比例");h.chooseSheet("保持比例");
      check(!game.stretch&&!h.graphics().isMrpStretch()&&h.mrpGame==game,"floating fit restores without replacing runtime");
      check(h.lists==0&&h.pushes==0&&h.sheets>=8,"floating path stays in sheets");
      h.overlayMenuBack.run();h.overlayMenuBack.run();check(h.otherMenus>=1,"floating root back uses MRP options");
    });
    contract("live MRP apply is isolated and no-runtime apply is save-only",()->{
      MainActivity h=new MainActivity();h.nativePresentation=new NativePresentation();
      h.graphics().setMrpFilter("xbr3x+sharp+crt");h.graphics().setMrpUpscale(4);h.graphics().setMrpStretch(true);
      check(h.applyLiveMrpGraphics().contains("新启动")&&h.mrpGame==null,"no active MRP never creates one");
      Mrp game=h.mrpGame=new Mrp();check(h.applyLiveMrpGraphics().contains("无需重新启动"),"live apply feedback");
      check(game.updates==1&&game.stretches==1&&game.stretch&&game.scale==4
          &&game.filter.equals("xbr3x+sharp+crt"),"live helper reads all saved MRP values");
      check(h.nativePresentation.updates==0&&h.eka.updates==0&&h.nativeBuffers==0&&!h.javaRunning,"MRP apply does not touch SIS or Java");
      h.mrpGame=null;check(h.applyLiveMrpGraphics().contains("新启动")&&game.updates==1,"detached runtime is never restarted or updated");
    });
    System.out.println("Main graphics menus: "+checks+" checks across "+contracts+" production callback contracts passed");
  }
}'''.replace('/*METHODS*/', methods),
}
for name in ['GameGraphicsSettings', 'GameGraphicsPolicy', 'JavaResolutionPolicy']:
    sources[f'com/nokia/ultra/{name}.java'] = (APP / f'{name}.java').read_text()
sources['javax/microedition/lcdui/graphics/PresentationPolicy.java'] = (ROOT / 'runtime/jlmod/src/java/javax/microedition/lcdui/graphics/PresentationPolicy.java').read_text()
java_home = os.environ.get('JAVA_HOME')
if not java_home:
    candidate = Path('/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64')
    if candidate.exists(): java_home = str(candidate)
javac = str(Path(java_home) / 'bin/javac') if java_home else shutil.which('javac')
java = str(Path(java_home) / 'bin/java') if java_home else shutil.which('java')
if not javac or not java: raise SystemExit('A JDK is required')
with tempfile.TemporaryDirectory(prefix='graphics-settings-ui-') as temporary:
    root = Path(temporary)
    for relative, content in sources.items():
        path = root / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)
    subprocess.run([javac, '-encoding', 'UTF-8', '-d', str(root / 'classes'),
                    *[str(root / relative) for relative in sources]], check=True)
    subprocess.run([java, '-cp', str(root / 'classes'), 'com.nokia.ultra.MainActivity'], check=True)
