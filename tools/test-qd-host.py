#!/usr/bin/env python3
"""Execute verbatim MainActivity QD methods with JVM UI/service boundaries.

The real QdShellView, HandsetModel, task state and catalogue revision policy are
compiled alongside the extracted methods. Native engines, services, page widgets
and Android lifecycle are boundary doubles: these are host regressions, not a
claim of Android/JNI rendering. --output also writes a body + real View composite.
"""
from pathlib import Path
import argparse
import hashlib
import importlib.util
import json
import os
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / 'app/src/main/java/com/nokia/ultra'
SOURCE = (JAVA / 'MainActivity.java').read_text(encoding='utf-8')

def block(signature):
    masked = re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'',
                    lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), SOURCE)
    assert masked.count(signature) == 1, 'Expected unique production method: ' + signature
    start = masked.index(signature)
    opening = masked.index('{', start)
    depth = 0
    for end in range(opening, len(masked)):
        depth += (masked[end] == '{') - (masked[end] == '}')
        if not depth:
            return SOURCE[start:end+1]
    raise AssertionError('Unterminated method: ' + signature)

SIGNATURES = (
    'private void handsetSettings()', 'private void applyHandsetOrientation()',
    'private void applyLcdGeometry()', 'private void restoreLcdGeometry()',
    'private int lcdContentWidth()', 'private int lcdContentHeight()',
    'private void setLcdRotation(int rotation)', 'private void discardTaskSessions()',
    'private void finishTask(String id)',
    'private void releaseContent()', 'private void releaseBackdrop()',
    'private void dismissOverlay()', 'private QdShellView createQdView(',
    'private void qdStandby()',
    'private void qdMainMenu()', 'private void qdOpen(', 'private void qdFolder(',
    'private void qdFolderOptions(', 'private void menu(', 'private void folder(',
    'private void openMainMenu()', 'private void home()', 'private void push(',
    'private void openGame(', 'private DeviceServices.Row selectedInstalledGame()',
    'private void foot(', 'private Bitmap folderIcon(',
)
METHODS = '\n\n'.join(block(signature) for signature in SIGNATURES)

def key_branch(marker):
    """Extract a complete unmodified branch inside the real physical-key method."""
    method = block('private void key(String key)')
    assert method.count(marker) == 1, 'Expected unique real key branch: ' + marker
    start = method.index(marker)
    masked = re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"',
                    lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), method)
    opening = masked.index('{', start)
    depth = 0
    for end in range(opening, len(masked)):
        depth += (masked[end] == '{') - (masked[end] == '}')
        if not depth:
            return method[start:end+1]
    raise AssertionError('Unterminated physical-key branch')

KEY_BLOCKS = '\n'.join(key_branch(marker) for marker in (
    'if (qdShell != null && !key.equals("END")', 'if (key.equals("MENU"))'))

_spec = importlib.util.spec_from_file_location('qd_view_host', ROOT/'tools/test-qd-ui.py')
base = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(base)
STUBS = dict(base.STUBS)
STUBS['android/view/View.java'] = STUBS['android/view/View.java'].replace(
    'public class View {', '''public class View {
 public static final int GONE=8,FOCUS_AFTER_DESCENDANTS=1;
 public interface OnClickListener{void onClick(View view);}
 public interface OnLongClickListener{boolean onLongClick(View view);}public void setOnLongClickListener(OnLongClickListener listener){}
 public void setVisibility(int visibility){}public Object getParent(){return null;}
 public boolean isAttachedToWindow(){return true;}public boolean isSelected(){return true;}
 public void requestFocusFromTouch(){}public void requestFocus(){}public void setOnClickListener(OnClickListener listener){}
 public void setBackground(Object value){}public void setBackgroundColor(int color){}
 public void setDescendantFocusability(int value){}public void post(Runnable action){action.run();}
 public void setLayoutParams(Object params){}public Object getLayoutParams(){return null;}
''')
STUBS['android/content/pm/ActivityInfo.java'] = 'package android.content.pm;public class ActivityInfo{public static final int SCREEN_ORIENTATION_SENSOR_LANDSCAPE=6,SCREEN_ORIENTATION_PORTRAIT=1;}'

HARNESS = r'''package com.nokia.ultra;
import java.util.*;import java.nio.file.*;import java.text.*;import android.content.*;import android.content.pm.ActivityInfo;import android.graphics.*;import android.view.*;
public final class MainActivity extends Context {
 static int checks,contracts;static String output;
 interface Contract{void run()throws Exception;}
 static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
 static void run(String name,Contract test)throws Exception{test.run();contracts++;java.lang.System.out.println("PASS "+name);}
 static final class DeviceServices{static final class Row{final String title,detail,key;Row(String t,String d,String k){title=t;detail=d;key=k;}}}
 interface RowAction{void accept(DeviceServices.Row row);}
 static final class EkaRuntime{enum Profile{NGAGE_QD,NOKIA_5320}final Profile profile;EkaRuntime(MainActivity host,Profile profile){this.profile=profile;host.trace.add("profile:"+profile);}}
 static final class InstalledGameFiles{static boolean isInstalledGame(String key){return key.startsWith("sis:")||key.startsWith("java:");}}
 static class Group extends View {
  static final int FOCUS_AFTER_DESCENDANTS=1;final List<View> children=new ArrayList<>();Group(){super(new Context());}Group(Context c){super(c);}
  void addView(View view){children.add(view);}void addView(View view,Object p){children.add(view);}void removeView(View v){children.remove(v);}
  void removeViewAt(int i){children.remove(i);}int getChildCount(){return children.size();}View getChildAt(int i){return children.get(i);}
  void requestLayout(){}void setClipToPadding(boolean b){}
 }
 static final class ViewGroup{static final int FOCUS_AFTER_DESCENDANTS=1;}
 static class FrameLayout extends Group{FrameLayout(){super();}FrameLayout(Context c){super(c);}static class LayoutParams{int width,height,leftMargin,rightMargin,topMargin,bottomMargin;LayoutParams(int w,int h){width=w;height=h;}}}
 static class LinearLayout extends Group{LinearLayout(){super();}LinearLayout(Context c){super(c);}static class LayoutParams{LayoutParams(int w,int h){}LayoutParams(int w,int h,int weight){}}}
 static final class ScrollView extends Group{ScrollView(Context c){super(c);}void setFillViewport(boolean b){}}
 static class TextView extends View {
  String text="";int visibility;Object parent;TextView(){super(new Context());}
  void setText(String t){text=t;}@Override public Object getParent(){return parent;}@Override public void setVisibility(int v){visibility=v;}
  void setPadding(int a,int b,int c,int d){}void setSingleLine(boolean b){}void setEllipsize(Object value){}void setMinHeight(int v){}
  void setCompoundDrawables(Object a,Object b,Object c,Object d){}void setCompoundDrawablePadding(int p){}
 }
 static final class TextUtils{static final class TruncateAt{static final Object END=new Object();}}
 static final class ThemeTypography{static Object load(Object c,Object name){return null;}}
 static final class HomeClockView extends View{HomeClockView(Object c,String s,int a,int b){super(new Context());}void setClockTypeface(Object o){}}
 final class Icon extends View{Icon(String title,boolean grid,Bitmap icon){super(MainActivity.this);s60v3Icons++;}}
 static final class BitmapDrawable{BitmapDrawable(Object r,Bitmap b){}void setBounds(int a,int b,int c,int d){}}
 static final class Handler{final Set<Runnable> pending=new HashSet<>();void post(Runnable r){pending.add(r);}void postDelayed(Runnable r,long d){pending.add(r);}void removeCallbacks(Runnable r){pending.remove(r);}}
 static class Gadget extends View{int destroyed,released,resumes;Gadget(){super(new Context());}void destroy(){destroyed++;}void release(){released++;}void close(){released++;}void onHostResume(){resumes++;}void onResume(){resumes++;}void onPause(){}boolean isVideoMode(){return false;}void detachForHostDestroy(){}void setDisplayRotation(int r){}boolean handleKey(String k,boolean d){return false;}}
 static final class BrowserPanel extends Gadget{void releaseInputForOverlay(){}void showMenu(){}}
 static final class Lcd extends FrameLayout{int contentRotation,contentLayouts;float rotation,sx,sy,tx,ty;void setContentRotation(int r){contentRotation=r;}void requestContentLayout(){contentLayouts++;}void setPivotX(float v){}void setPivotY(float v){}void setRotation(float v){rotation=v;}void setScaleX(float v){sx=v;}void setScaleY(float v){sy=v;}void setTranslationX(float v){tx=v;}void setTranslationY(float v){ty=v;}void invalidateOutline(){}}
 static final class FramelessView{void setEditing(boolean value){}}
  final class Shell extends Group{final FramelessLayout framelessLayout=new FramelessLayout();final FramelessView framelessView=new FramelessView();float scale=1,ox,oy;void resetFeedback(){trace.add("feedback-reset");}void cancelHold(){trace.add("cancel-hold");}}
 static final class InputOverlayFormState{void restore(){}}
 static final class Prefs{final Map<String,String> strings=new HashMap<>();String getString(String key,String def){return strings.getOrDefault(key,def);}boolean getBoolean(String key,boolean def){return true;}Prefs edit(){return this;}Prefs putString(String k,String v){strings.put(k,v);return this;}void apply(){}}
 // Resource objects are boundaries; real discardTaskSessions/finishTask own disposal.
 static final class ShellTaskSnapshot{int destroys;void destroy(){destroys++;}}
 final Map<String,ShellTaskSnapshot> retainedShellTasks=new HashMap<>();
 final List<String> trace=new ArrayList<>();final Handler handler=new Handler();final Prefs prefs=new Prefs();
 HandsetModel handset=HandsetModel.N5320;EkaRuntime eka=new EkaRuntime(this,EkaRuntime.Profile.NOKIA_5320);
 final Shell shell=new Shell();final Lcd lcd=new Lcd();Group page;FrameLayout body,overlay,guestServiceInputWindow,nativeInputOverlay;
 TextView title=new TextView(),left=new TextView(),right=new TextView();final FrameLayout footer=new FrameLayout();
 final Map<String,TaskSession> taskSessions=new LinkedHashMap<>();final Map<String,View> retainedTaskViews=new HashMap<>();final Map<String,Object> retainedTaskIcons=new HashMap<>(),retainedBrowserFullscreen=new HashMap<>();
 final ArrayDeque<Runnable> history=new ArrayDeque<>();final Map<String,String> folderSelections=new HashMap<>();
 final InstalledCatalogLoadPolicy installedCatalog=new InstalledCatalogLoadPolicy();
 Runnable installedCatalogPageRefresh,currentPage,acceptAction,optionAction,leftAction,rightAction,overlayCancel,overlaySubmit,overlayMenuBack;
 final Runnable qdClockTick=()->{};QdShellView qdShell;List<DeviceServices.Row> folderRows,cachedGames,selectionRows;
 Map<String,Bitmap> cachedGameIcons=Collections.emptyMap();String installedCatalogError;RowAction selectionAction;String[] sheetLabels;Runnable[] sheetActions;
 String activeTaskId="",lcdRotationMode="landscape-reverse",pageName="",backdropKey="",mediaHeld="",browserHeld="",mrpAppId="",themeFont="default";
 int lcdRotation=270,lcdSensorRotation=90,orientation,index,columns=1,pageEpoch,pageEpochSequence,s60v3Icons,refreshes,colors,nativeInputRequestId,homeShortcutIndex,fg,accent;
 boolean mediaWindowFullscreen;boolean runtimePackageBusy,resumed=true,powered=true,booting,nativeRunning,javaRunning,ttpodScreen;String dial="";
 View javaViewport,snakeView,maopaoCommunity,editing,keyboard,formSelection,overlayLastFocus,browserLastFocus;Object recorder,pinyin;
 Gadget flashPlayer,onlineMusicPage,mrpGame,brickGame,camera,mediaPanel,videoSurface,themeBackdrop;BrowserPanel browser;
 Runnable keyboardComplete;Object activeMediaTracks;final List<View> formFields=new ArrayList<>(),choices=new ArrayList<>();java.util.function.Consumer<String> pageDirection;
 InputOverlayFormState inputOverlayFormState;int[] shortcuts=new int[0];String[] mainItems={"信息","程序管理"};
 MainActivity(){left.parent=footer;right.parent=footer;}
 void setRequestedOrientation(int o){orientation=o;trace.add("orientation:"+o);}Prefs getPreferences(int n){return prefs;}
 void list(String name,List<DeviceServices.Row> rows,RowAction action,Runnable redraw){selectionRows=rows;selectionAction=action;trace.add("list:"+name);}
 void select(int i){index=i;}void accept(){if(acceptAction!=null)acceptAction.run();}
 void notice(String title,String text){trace.add("notice:"+title);}void applyColors(){colors++;trace.add("colors");}
 void stopRuntime(){trace.add("stop-runtime");nativeRunning=false;javaRunning=false;}void releaseRuntimeInput(){trace.add("release-runtime-input");}
 void resetMediaDisplay(){mediaWindowFullscreen=false;}void parkActiveTask(){}boolean hasLiveRuntimeTask(){return taskSessions.values().stream().anyMatch(t->t.isLive()&&t.isRuntime());}
 void releaseMrpInput(){}void releaseBrickInput(){}void stopRecording(){recorder=null;}boolean browserKey(String k,boolean d){return false;}void setBrowserImeEnabled(boolean b){}
 void setGuestEditorImeEnabled(boolean b){}void selectFormControl(View v){}void restoreRuntimePresentationAfterOverlay(){}
 void base(String name,Runnable redraw){releaseContent();dismissOverlay();body=new FrameLayout();page=new Group();title=new TextView();left=new TextView();right=new TextView();left.parent=footer;right.parent=footer;pageName=name;currentPage=redraw;choices.clear();folderRows=null;}
 void updateQdStatus(){if(qdShell!=null)qdShell.setStatus("8:28","2004-01-01 四","中国移动",5,6);}
 void requestInstalledAppsRefresh(){refreshes++;trace.add("refresh:"+eka.profile);}void watchInstalledCatalogPage(Runnable callback){installedCatalogPageRefresh=callback;}
 void back(){trace.add("back");if(!history.isEmpty())history.pop().run();else home();}
 void contacts(){trace.add("route:contacts");}void launch(String title){trace.add("route:launch:"+title);}void calendarPage(int n){trace.add("route:calendar:"+n);}void dialer(){trace.add("route:phone");}
 void webPage(String url){trace.add("route:web:"+url);}void runtimeManager(){trace.add("route:games");}void installationCenter(){trace.add("route:install");}
 void textPage(String text){trace.add("text:"+text);}void confirmUninstallGame(DeviceServices.Row row){trace.add("uninstall:"+row.key);}void invalidateInstalledApps(){installedCatalog.invalidate();trace.add("invalidate-catalog");}
 void sheet(String title,String[] labels,Runnable[] callbacks){sheetLabels=labels;sheetActions=callbacks;trace.add("sheet:"+title);}
 void startSymbian(int uid,String title){trace.add("route:sis:"+uid+":"+title);}void startJava(String path,String title){trace.add("route:java:"+path+":"+title);}void snakePage(){trace.add("route:snake");}
 void fitOverlayToLcd(){}final Map<String,Bitmap> bundledIcons=new HashMap<>();Bitmap iconBitmap(String name){return bundledIcons.get(name);}void addChoice(View v,Runnable r){choices.add(v);}TextView label(String s,int size,int color){TextView v=new TextView();v.text=s;return v;}
 LinearLayout vertical(){return new LinearLayout();}void folderOptions(boolean games){}void scrollToSelection(){}Object getResources(){return null;}
 void refreshCellularHeader(){}void showCellularDetails(){}void requestCellularAccess(){}void homeClockSettings(){}String lunarShort(Calendar now){return "";}String homeShortcutKey(int p){return "";}String homeShortcutTitle(int p){return "";}Bitmap homeShortcutIcon(String k,String t){return null;}void openHomeShortcut(int p){}void shortcutCategories(int p){}void help(){}String events(){return "";}
 // Extracted production methods, without rewriting their bodies:
 __METHODS__
 // Two exact branches from MainActivity.key(); preceding overlay/runtime guards
 // are separate boundaries and are not rewritten as part of QD dispatch.
 private void qdPhysicalKey(String key){__KEY_BLOCKS__}

 static void choose(MainActivity h,HandsetModel model){h.handsetSettings();RowAction action=h.selectionAction;DeviceServices.Row row=h.selectionRows.stream().filter(r->r.key.equals(model.id)).findFirst().orElseThrow();action.accept(row);}
 static void key(MainActivity h,String key){check(h.qdShell!=null,"QD View present");h.qdShell.handleKey(key,true);if(h.qdShell!=null)h.qdShell.handleKey(key,false);}
 static List<String> keys(MainActivity h){List<String> k=new ArrayList<>();for(DeviceServices.Row r:h.folderRows)k.add(r.key);return k;}
 static void seed(MainActivity h){h.history.push(()->{});h.folderSelections.put("主菜单","stale");h.taskSessions.put("sis:old",new TaskSession("sis:old",TaskSession.Kind.SYMBIAN,"旧S60v3"));h.retainedTaskViews.put("browser:old",new BrowserPanel());h.retainedTaskIcons.put("sis:old",new Object());h.retainedBrowserFullscreen.put("browser:old",true);h.activeTaskId="sis:old";h.browser=new BrowserPanel();h.javaViewport=new View(h);h.nativeRunning=true;h.javaRunning=true;h.overlay=new FrameLayout();h.lcd.addView(h.overlay);h.overlaySubmit=()->{};h.taskSwitcherOpen=true;h.themeBackdrop=new Gadget();h.cachedGames=Arrays.asList(new DeviceServices.Row("旧5320软件","","sis:123"));h.cachedGameIcons=new HashMap<>();h.cachedGameIcons.put("sis:123",null);h.installedCatalogError="old error";h.installedCatalogPageRefresh=()->{};}
 // Only referenced by the actual dismissOverlay method.
 boolean taskSwitcherOpen;
 public static void main(String[] args)throws Exception{
  output=args[0];
  run("unopened focus survives same-page refresh without crossing folder identity",()->{
   MainActivity h=new MainActivity();choose(h,HandsetModel.NGAGE_QD);h.qdMainMenu();
   int routesBefore=h.trace.size();h.qdPhysicalKey("RIGHT");
   check(h.qdShell.getSelectedKey().equals("calendar"),"direction alone moves from contacts to calendar");
   check(h.trace.size()==routesBefore&&!h.folderSelections.containsKey("功能表"),"focus movement does not open a route or invoke onOpen");
   QdShellView before=h.qdShell;Runnable refresh=h.installedCatalogPageRefresh;
   h.cachedGames=Arrays.asList(new DeviceServices.Row("新装真实SIS","","sis:31"));refresh.run();
   check(h.qdShell!=before&&keys(h).contains("sis:31"),"catalogue callback rebuilds production root with new records");
   check(h.qdShell.getSelectedKey().equals("calendar")&&h.folderSelections.get("功能表").equals("calendar"),"same-page redraw snapshots unopened focus before base releases old View");
   h.qdPhysicalKey("DOWN");check(h.qdShell.getSelectedKey().equals("web"),"unopened root focus differs from saved root key");
   List<DeviceServices.Row> shared=Arrays.asList(new DeviceServices.Row("联系人","","contacts"),new DeviceServices.Row("日历","","calendar"),new DeviceServices.Row("信息","","messages"),new DeviceServices.Row("网络","","web"));
   h.folderSelections.put("独立文件夹","contacts");
   h.qdFolder("独立文件夹",shared,Collections.emptyMap(),row->h.trace.add("fixture-open:"+row.key));
   check(h.qdShell.getSelectedKey().equals("contacts"),"different page restores its own focus even with overlapping previous key");
   check(h.folderSelections.get("功能表").equals("calendar")&&h.folderSelections.get("独立文件夹").equals("contacts"),"different folder does not save previous View focus under the wrong page");
   h.qdPhysicalKey("RIGHT");check(h.qdShell.getSelectedKey().equals("calendar"),"subfolder direction changes focus without opening");
   before=h.qdShell;h.currentPage.run();
   check(h.qdShell!=before&&h.qdShell.getSelectedKey().equals("calendar")&&h.folderSelections.get("独立文件夹").equals("calendar"),"same-page subfolder redraw preserves unopened key");
   h.qdPhysicalKey("RIGHT");check(h.qdShell.getSelectedKey().equals("messages"),"subfolder holds a key also present in root");h.qdMainMenu();
   check(h.qdShell.getSelectedKey().equals("calendar")&&h.folderSelections.get("功能表").equals("calendar"),"returning to root never imports previous folder's overlapping messages key");
   check(h.trace.stream().noneMatch(event->event.startsWith("fixture-open:")),"focus refresh checks avoid activation side effects");
  });
  run("QD selection closes old task state overlay history and profile catalogue",()->{
   MainActivity h=new MainActivity();seed(h);TaskSession task=h.taskSessions.get("sis:old");BrowserPanel old=h.browser,retained=(BrowserPanel)h.retainedTaskViews.get("browser:old");Gadget backdrop=h.themeBackdrop;
   long oldLoad=h.installedCatalog.request();choose(h,HandsetModel.NGAGE_QD);
   check(h.handset==HandsetModel.NGAGE_QD&&h.eka.profile==EkaRuntime.Profile.NGAGE_QD,"QD runtime profile");check(task.state()==TaskSession.State.EXITED&&task.inputGeneration()>0,"old task exited and input invalidated");
   check(h.taskSessions.isEmpty()&&h.retainedTaskViews.isEmpty()&&h.retainedTaskIcons.isEmpty()&&h.retainedBrowserFullscreen.isEmpty(),"no retained S60v3 task state");check(old.destroyed==1&&retained.destroyed==1,"both browser owners destroyed");check(!h.nativeRunning&&!h.javaRunning&&h.javaViewport==null,"runtime close boundary invoked");
   check(h.overlay==null&&!h.taskSwitcherOpen&&h.overlaySubmit==null,"overlay state closed");check(h.history.isEmpty()&&h.folderSelections.isEmpty(),"old trail and remembered folders cleared");check(h.themeBackdrop==null&&backdrop.destroyed==1,"S60v3 backdrop released");
   check(h.cachedGames==null&&h.cachedGameIcons.isEmpty()&&h.installedCatalogPageRefresh==null&&h.installedCatalogError==null,"old app catalogue state cleared");check(h.installedCatalog.finish(oldLoad,true)==InstalledCatalogLoadPolicy.Completion.STALE,"old profile load cannot publish after switch");
   check(h.orientation==ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE&&h.lcdRotation==0,"QD body landscape, LCD upright");check(h.lcd.contentRotation==0&&h.lcd.contentLayouts>0,"LCD layout restored");check(h.qdShell!=null&&!h.qdShell.isMenuVisible()&&h.s60v3Icons==0,"QD standby owns LCD");
   check(h.prefs.strings.get("handset-model").equals("ngage-qd")&&h.colors==1,"profile preference and palette updated");check(h.trace.contains("refresh:NGAGE_QD"),"refresh uses new runtime profile");
  });
  run("return 5320 restores saved LCD rotation and invalidates QD catalogue",()->{
   MainActivity h=new MainActivity();choose(h,HandsetModel.NGAGE_QD);h.cachedGames=Arrays.asList(new DeviceServices.Row("QD本地程序","","sis:77"));h.installedCatalogPageRefresh=()->{};long oldLoad=h.installedCatalog.request();
   choose(h,HandsetModel.N5320);check(h.handset==HandsetModel.N5320&&h.eka.profile==EkaRuntime.Profile.NOKIA_5320,"5320 runtime restored");check(h.orientation==ActivityInfo.SCREEN_ORIENTATION_PORTRAIT&&h.lcdRotation==270,"saved landscape-reverse content mode restored");check(h.lcdRotationMode.equals("landscape-reverse"),"QD does not overwrite user rotation preference");check(h.cachedGames==null&&h.installedCatalogPageRefresh==null,"QD catalogue and redraw callbacks invalidated");check(h.installedCatalog.finish(oldLoad,true)==InstalledCatalogLoadPolicy.Completion.STALE,"late QD load cannot publish for 5320");check(h.qdShell==null&&h.pageName.equals("待机"),"5320 home without retained QD screen");check(h.trace.contains("refresh:NOKIA_5320"),"return refresh selects 5320");
  });
  run("busy package guard is before every destructive or persistent switch effect",()->{
   MainActivity h=new MainActivity();seed(h);h.runtimePackageBusy=true;EkaRuntime eka=h.eka;Object overlay=h.overlay;choose(h,HandsetModel.NGAGE_QD);
   check(h.handset==HandsetModel.N5320&&h.eka==eka&&h.overlay==overlay,"busy preserves handset runtime overlay");check(h.nativeRunning&&h.javaRunning&&h.taskSessions.size()==1&&h.history.size()==1,"busy does not stop current work");check(h.cachedGames!=null&&h.folderSelections.size()==1,"busy preserves app and navigation state");check(h.prefs.strings.isEmpty()&&h.colors==0&&!h.trace.contains("feedback-reset"),"busy causes no preference palette feedback mutation");check(h.trace.contains("notice:软件包正在处理"),"busy reason shown");
  });
  run("same-family non-QD cosmetic change preserves runtime profile catalogue and trails",()->{
   MainActivity h=new MainActivity();seed(h);EkaRuntime eka=h.eka;List<DeviceServices.Row> games=h.cachedGames;choose(h,HandsetModel.N82);
   check(h.handset==HandsetModel.N82&&h.eka==eka&&h.cachedGames==games,"cosmetic body switch preserves runtime and catalogue");check(h.taskSessions.size()==1&&h.history.size()==1&&h.folderSelections.size()==1,"same family preserves state");check(h.orientation==ActivityInfo.SCREEN_ORIENTATION_PORTRAIT&&h.lcdRotation==270,"non-QD saved orientation retained");
  });
  run("QD root has eight ordered features plus only actual cached installed records",()->{
   MainActivity h=new MainActivity();choose(h,HandsetModel.NGAGE_QD);h.qdMainMenu();check(keys(h).equals(Arrays.asList("arena","contacts","calendar","phone","messages","web","extras","tools")),"exact eight empty-host features no FIFA");
   h.cachedGames=Arrays.asList(new DeviceServices.Row("内置贪吃蛇","","snake"),new DeviceServices.Row("真实QD本地SIS","","sis:19"),new DeviceServices.Row("安装入口","","files"),new DeviceServices.Row("真实Java","","java:/actual/game"));h.qdMainMenu();
   check(keys(h).equals(Arrays.asList("arena","contacts","calendar","phone","messages","web","extras","tools","sis:19","java:/actual/game")),"only cached SIS Java appended in source order");check(h.installedCatalogPageRefresh!=null&&h.currentPage!=null,"catalogue refresh watches QD root");check(h.s60v3Icons==0&&h.title.visibility==View.GONE,"S60v3 Icon/title not shown");
  });
  run("QD extras use bundled icons and installed icons take precedence",()->{
    MainActivity h=new MainActivity();choose(h,HandsetModel.NGAGE_QD);
    String[] names={"游戏","影音工具","冒泡社区","砖块模拟器","备忘录","计算器","闹钟"};
    int[] pixels=new int[32*16];Arrays.fill(pixels,0xff39c057);
    for(String name:names)h.bundledIcons.put(name,Bitmap.createBitmap(pixels,32,16,Bitmap.Config.ARGB_8888));
    h.qdOpen("extras","附加功能");
    java.lang.reflect.Field field=QdShellView.class.getDeclaredField("entries");field.setAccessible(true);
    QdShellView.Entry[] entries=(QdShellView.Entry[])field.get(h.qdShell);
    check(entries.length==names.length,"all extras entries present");
    for(int i=0;i<names.length;i++)check(entries[i].icon==h.bundledIcons.get(names[i]),"bundled icon reaches actual QD entry: "+names[i]);
    Bitmap installed=Bitmap.createBitmap(pixels,32,16,Bitmap.Config.ARGB_8888);
    Map<String,Bitmap> icons=new HashMap<>();icons.put("sis:19",installed);
    h.qdFolder("实装图标",Arrays.asList(new DeviceServices.Row("真实游戏","","sis:19")),icons,row->{});
    entries=(QdShellView.Entry[])field.get(h.qdShell);
    check(entries[0].icon==installed,"installed application icon preserved before bundled fallback");
   });
   run("QD routes real features and real package identities",()->{
   MainActivity h=new MainActivity();choose(h,HandsetModel.NGAGE_QD);h.qdMainMenu();
   String[] keys={"contacts","calendar","phone","messages","web"};String[] routes={"route:contacts","route:calendar:0","route:phone","route:launch:信息","route:web:"};
   for(int i=0;i<keys.length;i++){h.qdOpen(keys[i],keys[i]);check(h.trace.contains(routes[i]),"correct feature route "+keys[i]);}
   h.qdOpen("sis:19","实际SIS");h.qdOpen("java:/actual/game","实际Java");check(h.trace.contains("route:sis:19:实际SIS")&&h.trace.contains("route:java:/actual/game:实际Java"),"actual host game identifiers preserved");
   h.qdOpen("extras","附加功能");check(h.qdShell!=null&&h.qdShell.isMenuVisible()&&h.pageName.equals("附加功能")&&h.s60v3Icons==0,"extras is independent QD folder");h.qdOpen("tools","工具");check(h.pageName.equals("工具")&&h.s60v3Icons==0,"tools uses QD folder not S60v3 Icon grid");
  });
  run("folder focus stable key callbacks root back options and uninstall selection",()->{
   MainActivity h=new MainActivity();choose(h,HandsetModel.NGAGE_QD);h.cachedGames=Arrays.asList(new DeviceServices.Row("实际SIS","","sis:19"));h.qdMainMenu();h.qdShell.selectKey("sis:19");check(h.selectedInstalledGame().key.equals("sis:19"),"CLEAR targets QD focused installed game");
   key(h,"CENTER");check(h.folderSelections.get("功能表").equals("sis:19")&&h.trace.contains("route:sis:19:实际SIS"),"View onOpen maps exact row and stores focus");h.qdMainMenu();check(h.qdShell.getSelectedKey().equals("sis:19"),"root refresh restores remembered key");
   key(h,"SOFT_LEFT");check(Arrays.asList(h.sheetLabels).contains("卸载 实际SIS"),"actual installed selection exposes uninstall options");
   key(h,"SOFT_RIGHT");check(h.qdShell!=null&&!h.qdShell.isMenuVisible(),"root exit routes host standby");key(h,"MENU");check(h.qdShell.isMenuVisible(),"standby menu key opens menu");
   h.qdOpen("tools","工具");key(h,"SOFT_RIGHT");check(h.trace.contains("back"),"subfolder exit uses host back");
  });
  run("actual physical standby CENTER MENU and digit dispatch builds the real root",()->{
   MainActivity h=new MainActivity();choose(h,HandsetModel.NGAGE_QD);h.qdPhysicalKey("OK");
   check(h.qdShell.isMenuVisible()&&h.folderRows!=null&&h.folderRows.size()==8,"standby OK must call Main root population instead of opening an empty private View menu");
   check(h.installedCatalogPageRefresh!=null&&h.currentPage!=null,"standby OK root subscribes to catalogue refresh");
   h.home();h.qdPhysicalKey("MENU");check(h.qdShell.isMenuVisible()&&h.folderRows.size()==8,"physical MENU opens actual root");
   h.home();h.qdPhysicalKey("5");check(h.dial.equals("5")&&h.trace.contains("route:phone"),"standby number begins real host dialer");
  });
  run("profile discard disposes retained shell snapshots once and navigation finishes restored shell",()->{
    MainActivity h=new MainActivity();ShellTaskSnapshot snapshot=new ShellTaskSnapshot();h.retainedShellTasks.put("shell:old",snapshot);
    TaskSession task=new TaskSession("shell:old",TaskSession.Kind.SHELL,"旧页面");h.taskSessions.put(task.id,task);h.activeTaskId=task.id;
    choose(h,HandsetModel.NGAGE_QD);check(snapshot.destroys==1&&h.retainedShellTasks.isEmpty()&&!task.isLive(),"profile switch destroys retained built-in resource");
    h.discardTaskSessions();check(snapshot.destroys==1,"repeated discard cannot destroy detached resource again");
    MainActivity restored=new MainActivity();TaskSession live=new TaskSession("shell:restored",TaskSession.Kind.SHELL,"恢复页面");restored.taskSessions.put(live.id,live);restored.activeTaskId=live.id;
    restored.pageEpochSequence=20;restored.releaseContent();check(!live.isLive()&&restored.activeTaskId.isEmpty()&&restored.pageEpoch==21,"ordinary navigation finishes restored shell with fresh epoch");
    restored.releaseContent();check(restored.pageEpoch==22,"epochs remain monotonic across navigation");
   });
   run("QD rejects auto LCD rotation and geometry maps actual body coordinates",()->{
   MainActivity h=new MainActivity();choose(h,HandsetModel.NGAGE_QD);h.setLcdRotation(90);check(h.lcdRotation==0,"QD ignores sensor content rotation");h.applyLcdGeometry();
   check(h.lcd.rotation==0,"QD native content upright");
   String geometry=String.format(Locale.ROOT,"{\"body\":[%d,%d],\"lcd\":[%d,%d,%d,%d],\"content\":[%.6f,%.6f,%.6f,%.6f],\"scale\":[%.8f,%.8f]}",h.handset.width,h.handset.height,h.handset.lcdLeft,h.handset.lcdTop,h.handset.lcdWidth,h.handset.lcdHeight,h.lcd.tx,h.lcd.ty,352*h.lcd.sx,416*h.lcd.sy,h.lcd.sx,h.lcd.sy);
   Files.writeString(Paths.get(output,"qd-host-geometry.json"),geometry);
   check(h.lcd.tx>=h.handset.lcdLeft-.01&&h.lcd.ty>=h.handset.lcdTop-.01,"LCD content inside real body opening");
   check(Math.abs(h.lcd.sx-h.lcd.sy)<.001,"QD final geometry must preserve exact 176:208 logical ratio instead of stretching to photo opening");
  });
  java.lang.System.out.println("QD host: "+contracts+" extracted production-method contracts; "+checks+" checks passed. UI/service/engine boundaries are doubles; no Gradle/JNI/device claim.");
 }
}
'''

def composite(output, view_output):
    geometry_path = output/'qd-host-geometry.json'
    if not geometry_path.exists():
        return
    geometry = json.loads(geometry_path.read_text())
    body_path = ROOT/'app/src/main/assets/images/nokia-ngage-qd-body.png'
    x,y,width,height = geometry['content']
    lcd_x,lcd_y,lcd_w,lcd_h = geometry['lcd']
    # AWT is already required by the production-View harness; no Python imaging
    # package or extra runtime dependency is needed for the evidence composite.
    renderer = r'''import java.awt.*;import java.awt.image.*;import java.nio.file.*;import javax.imageio.ImageIO;
public class QdComposite {
 public static void main(String[] a)throws Exception {
  BufferedImage body=ImageIO.read(Paths.get(a[0]).toFile());
  int x=Math.round(Float.parseFloat(a[3])),y=Math.round(Float.parseFloat(a[4])),w=Math.round(Float.parseFloat(a[5])),h=Math.round(Float.parseFloat(a[6]));
  for(String name:new String[]{"standby","menu"}) {
   BufferedImage lcd=ImageIO.read(Paths.get(a[1],"qd-"+name+"-352x416.png").toFile());
   if(lcd.getWidth()!=352||lcd.getHeight()!=416)throw new AssertionError("production View dimensions");
   BufferedImage result=new BufferedImage(body.getWidth(),body.getHeight()+60,BufferedImage.TYPE_INT_RGB);Graphics2D g=result.createGraphics();
   g.setColor(new Color(0x141318));g.fillRect(0,0,result.getWidth(),result.getHeight());g.drawImage(body,0,0,null);
   g.setColor(new Color(0x19131e));g.fillRect(Integer.parseInt(a[7]),Integer.parseInt(a[8]),Integer.parseInt(a[9]),Integer.parseInt(a[10]));
   g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);g.drawImage(lcd,x,y,w,h,null);
   g.setColor(new Color(0xe7e2ef));g.setFont(new Font("SansSerif",Font.PLAIN,22));
   g.drawString("HOST PREVIEW / AWT production QdShellView + actual QD body / "+name+" / LCD logical 176x208",24,body.getHeight()+37);g.dispose();
   ImageIO.write(result,"png",Paths.get(a[2],"qd-handset-"+name+"-host-preview.png").toFile());
  }
 }
}'''
    home=Path(os.environ.get('NOKIA_TEST_JAVA_HOME',os.environ.get('JAVA_HOME','/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64')))
    java=str(home/'bin/java') if (home/'bin/java').is_file() else shutil.which('java')
    with tempfile.TemporaryDirectory(prefix='qd-composite-') as folder:
        source=Path(folder)/'QdComposite.java'
        source.write_text(renderer)
        subprocess.run([java,'-Djava.awt.headless=true',str(source),str(body_path),str(view_output),str(output),
                        *map(str,(x,y,width,height,lcd_x,lcd_y,lcd_w,lcd_h))],check=True)
    (output/'qd-host-preview-metadata.json').write_text(json.dumps({
        'evidence':'Host composite, not Android or physical device screenshot',
        'main_sha256':hashlib.sha256(SOURCE.encode()).hexdigest(),
        'body_asset':'app/src/main/assets/images/nokia-ngage-qd-body.png',
        'geometry':geometry,
        'lcd_source':'Production QdShellView rendered by tools/test-qd-ui.py with AWT Android doubles',
        'resampling':'nearest neighbour',
    },ensure_ascii=False,indent=2)+'\n')

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output',type=Path,default=Path('/tmp/nokia-qd-host-preview'))
    args=parser.parse_args()
    args.output.mkdir(parents=True,exist_ok=True)
    home=Path(os.environ.get('NOKIA_TEST_JAVA_HOME',os.environ.get('JAVA_HOME','/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64')))
    javac=str(home/'bin/javac') if (home/'bin/javac').is_file() else shutil.which('javac')
    java=str(home/'bin/java') if (home/'bin/java').is_file() else shutil.which('java')
    assert javac and java,'JDK required'
    print('MainActivity SHA256:',hashlib.sha256(SOURCE.encode()).hexdigest(),flush=True)
    with tempfile.TemporaryDirectory(prefix='qd-host-') as directory:
        temp=Path(directory)
        for name,text in STUBS.items():
            path=temp/name
            path.parent.mkdir(parents=True,exist_ok=True)
            path.write_text(text)
        harness=temp/'com/nokia/ultra/MainActivity.java'
        harness.write_text(HARNESS.replace('__METHODS__',METHODS).replace('__KEY_BLOCKS__',KEY_BLOCKS))
        production=[JAVA/name for name in ('FramelessLayout.java','QdShellView.java','QdShellPolicy.java','HandsetModel.java','KeyMap.java','LcdDisplayPolicy.java','TaskSession.java','InstalledCatalogLoadPolicy.java')]
        subprocess.run([javac,'-encoding','UTF-8','-d',str(temp/'classes'),*map(str,temp.rglob('*.java')),*map(str,production)],check=True)
        result=subprocess.run([java,'-Djava.awt.headless=true','-Dmaopao.assets='+os.pathsep.join(map(str,base._base.ASSET_ROOTS)),'-cp',str(temp/'classes'),'com.nokia.ultra.MainActivity',str(args.output)])
    if (args.output/'qd-host-geometry.json').exists():
        view_output=args.output/'lcd'
        env=dict(os.environ,QD_PREVIEW_DIR=str(view_output))
        subprocess.run([shutil.which('python3'),str(ROOT/'tools/test-qd-ui.py')],check=True,env=env)
        composite(args.output,view_output)
        print('Host previews:',args.output)
    raise SystemExit(result.returncode)

if __name__=='__main__':
    main()
