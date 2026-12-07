#!/usr/bin/env python3
"""Exercise the production QD View/Policy with AWT Android doubles, not an Android renderer.

Only original vector/procedural artwork and the existing Chinese bitmap font are
used. The user reference photographs are never inputs to rendering or this test.
Run directly with python3; no Gradle task or device is required.
"""
from pathlib import Path
import hashlib
import importlib.util
import os
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'app/src/main/java/com/nokia/ultra'
_spec = importlib.util.spec_from_file_location('maopao_host_doubles', ROOT / 'tools/test-maopao-ui.py')
_base = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(_base)
STUBS = dict(_base.STUBS)
STUBS['android/view/View.java'] = STUBS['android/view/View.java'].replace(
    'protected void onDetachedFromWindow(){}',
    'public boolean onKeyDown(int code,KeyEvent event){return false;}public boolean onKeyUp(int code,KeyEvent event){return false;}protected void onDetachedFromWindow(){}')
STUBS['android/view/KeyEvent.java'] = STUBS['android/view/KeyEvent.java'].replace(
    'public class KeyEvent {', 'public class KeyEvent { public static final int KEYCODE_MENU=82;')
# Run the normal JUnit-style policy tests as well as the real View contracts,
# without introducing an external host dependency on Gradle or JUnit jars.
STUBS['org/junit/Test.java'] = 'package org.junit;import java.lang.annotation.*;@Retention(RetentionPolicy.RUNTIME)public @interface Test{}'
STUBS['org/junit/Assert.java'] = '''package org.junit;public class Assert{public static void assertTrue(boolean v){if(!v)throw new AssertionError("expected true");}public static void assertFalse(boolean v){assertTrue(!v);}public static void assertEquals(int a,int b){if(a!=b)throw new AssertionError(a+" != "+b);}}'''
HARNESS = r'''package com.nokia.ultra;
import android.content.*;import android.graphics.*;import android.view.*;import java.util.*;import java.nio.file.*;import java.lang.reflect.*;import javax.imageio.ImageIO;
public final class QdUiHostTest {
 static int checks,contracts;
 interface Contract {void run()throws Exception;}
 static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
 static void run(String name,Contract test)throws Exception{test.run();contracts++;System.out.println("PASS "+name);}
 static final class Sink implements QdShellView.Listener {
  final List<String> calls=new ArrayList<>(); public void onOpen(String key){calls.add("open:"+key);}
  public void onOptions(String key){calls.add("options:"+key);}public void onExit(){calls.add("exit");}
 }
 static Object field(Object object,String name)throws Exception{Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}
 static List<QdShellView.Entry> entries(int games){
  List<QdShellView.Entry> result=new ArrayList<>();String[] keys={"arena","contacts","calendar","phone","messages","web","extras","tools"};
  String[] titles={"Arena","名片夹","日历","电话","信息","网络","附加功能","工具"};
  for(int i=0;i<8;i++)result.add(new QdShellView.Entry(titles[i],keys[i],null));
  for(int i=0;i<games;i++)result.add(new QdShellView.Entry("实装游戏"+(i+1),"installed-game:"+i,null));
  return result;
 }
 static QdShellView fresh(Sink sink){QdShellView v=new QdShellView(new Context(),sink);v.layout(0,0,176,208);v.setEntries(entries(0));v.setStatus("8:28","2004-01-01 四","中国移动",5,6);return v;}
 static void key(QdShellView v,String k){check(v.handleKey(k,true),"down handled "+k);check(v.handleKey(k,false),"up handled "+k);}
 static Canvas draw(QdShellView v){Canvas c=new Canvas(v.getWidth(),v.getHeight());v.onDraw(c);return c;}
 static void preview(QdShellView v,String folder,String name)throws Exception{ImageIO.write(draw(v).image,"png",Paths.get(folder,name).toFile());}
 static float sx(QdShellView v,float x){float s=Math.min(v.getWidth()/176f,v.getHeight()/208f);return x*s+(v.getWidth()-176*s)/2;}
 static float sy(QdShellView v,float y){float s=Math.min(v.getWidth()/176f,v.getHeight()/208f);return y*s+(v.getHeight()-208*s)/2;}
 static void touch(QdShellView v,float x,float y){check(v.onTouchEvent(new MotionEvent(0,sx(v,x),sy(v,y))),"touch down "+x+","+y);check(v.onTouchEvent(new MotionEvent(1,sx(v,x),sy(v,y))),"touch up");}
 public static void main(String[] args)throws Exception{
  run("pure policy JUnit contracts",()->{QdShellPolicyTest t=new QdShellPolicyTest();for(Method m:t.getClass().getDeclaredMethods())if(m.isAnnotationPresent(org.junit.Test.class)){m.invoke(t);checks++;}});
  run("constructor signatures and default standby honest catalogue",()->{
   Sink sink=new Sink();QdShellView v=fresh(sink);check(!v.isMenuVisible(),"standby default");check(v.getSelectedKey().equals("contacts"),"reference initial focus contacts");
   check(((Object[])field(v,"entries")).length==8,"only eight supplied entries, no fabricated FIFA");
   Canvas c=draw(v);check(c.glyphDraws>5&&c.texts.isEmpty(),"existing Chinese pixel font drawn");
   check(((byte[])field(v,"font")).length==2097152,"complete existing font");check(sink.calls.isEmpty(),"rendering has no navigation side effects");
   preview(v,args[0],"qd-standby-176x208.png");v.layout(0,0,352,416);preview(v,args[0],"qd-standby-352x416.png");
   QdShellView empty=new QdShellView(new Context(),sink);empty.layout(0,0,176,208);check(empty.getSelectedKey()==null,"empty host no invented system or games");empty.showMenu();key(empty,"CENTER");check(sink.calls.isEmpty(),"empty confirm safe");key(empty,"SOFT_LEFT");check(sink.calls.equals(Arrays.asList("options:null")),"empty options explicit null");preview(empty,args[0],"qd-menu-empty.png");
  });
  run("standby softkeys center and host options exit routing",()->{
   Sink sink=new Sink();QdShellView v=fresh(sink);key(v,"SOFT_LEFT");key(v,"SOFT_RIGHT");check(sink.calls.equals(Arrays.asList("open:contacts","open:messages")),"real standby callbacks");
   key(v,"CENTER");check(v.isMenuVisible(),"center opens root menu");key(v,"CENTER");key(v,"SOFT_LEFT");check(sink.calls.contains("open:contacts")&&sink.calls.contains("options:contacts"),"menu confirm and options differ");
   key(v,"SOFT_RIGHT");check(v.isMenuVisible(),"exit leaves navigation to Main");check(sink.calls.get(sink.calls.size()-1).equals("exit"),"exit callback");
   v.showStandby();key(v,"MENU");check(v.isMenuVisible(),"menu from standby");key(v,"MENU");check(v.isMenuVisible()&&sink.calls.get(sink.calls.size()-1).equals("exit"),"menu back requests host navigation");
  });
  run("eight original order and each actual menu selection",()->{
   Sink sink=new Sink();QdShellView v=fresh(sink);v.showMenu();String[] keys={"arena","contacts","calendar","phone","messages","web","extras","tools"};
   for(int i=0;i<keys.length;i++){check(v.selectKey(keys[i]),"host key exists");key(v,"CENTER");check(sink.calls.get(i).equals("open:"+keys[i]),"stable original order/route "+i);}
   check(!v.selectKey("FIFA"),"missing game not selectable");check(!v.handleKey("UNKNOWN",true),"unknown down bubbles");check(!v.handleKey(null,false),"null up bubbles");
   v.selectKey("contacts");preview(v,args[0],"qd-menu-176x208.png");v.layout(0,0,352,416);preview(v,args[0],"qd-menu-352x416.png");
  });
  run("installed host game icon and long grid scroll",()->{
   Sink sink=new Sink();QdShellView v=fresh(sink);List<QdShellView.Entry> list=entries(15);
   int[] pixels=new int[32*16];Arrays.fill(pixels,0xff39c057);Bitmap icon=Bitmap.createBitmap(pixels,32,16,Bitmap.Config.ARGB_8888);
   list.set(8,new QdShellView.Entry("真实安装","actual-game",icon));v.setEntries(list);v.showMenu();v.selectKey("actual-game");key(v,"CENTER");check(sink.calls.equals(Arrays.asList("open:actual-game")),"installed actual stable key");
   check(draw(v).image.getRGB(143,160)==0xff39c057,"host bitmap used, aspect preserved");preview(v,args[0],"qd-menu-installed-icon.png");
   v.selectKey("installed-game:14");check(v.getFirstVisibleRow()==5,"last entry reveals last three rows");check(v.getSelectedIndex()==22,"23 real entries");preview(v,args[0],"qd-menu-scrolled.png");
   key(v,"DOWN");check(v.getSelectedIndex()==1&&v.getFirstVisibleRow()==0,"down wraps real rows to original column");
  });
  run("extras use every host supplied bitmap without cartridge substitution",()->{
    Sink sink=new Sink();QdShellView v=fresh(sink);String[] names={"游戏","影音工具","冒泡社区","砖块模拟器","备忘录","计算器","闹钟"};
    List<QdShellView.Entry> list=new ArrayList<>();List<Bitmap> icons=new ArrayList<>();
    for(int i=0;i<names.length;i++){int width=i%2==0?32:16,height=i%2==0?16:32;int[] pixels=new int[width*height];Arrays.fill(pixels,0xff110000+i*0x001a1809);Bitmap icon=Bitmap.createBitmap(pixels,width,height,Bitmap.Config.ARGB_8888);icons.add(icon);list.add(new QdShellView.Entry(names[i],names[i],icon));}
    v.setEntries(list);v.showFolder("附加功能");Canvas c=draw(v);
    for(int i=0;i<names.length;i++){int x=(int)(i%3*(172f/3)+29),y=44+i/3*49+19;check(c.image.getRGB(x,y)==0xff110000+i*0x001a1809,"supplied extra icon drawn "+names[i]);check(list.get(i).icon==icons.get(i),"borrowed bitmap retained "+names[i]);}
    v.selectKey("冒泡社区");key(v,"CENTER");v.selectKey("砖块模拟器");key(v,"CENTER");check(sink.calls.equals(Arrays.asList("open:冒泡社区","open:砖块模拟器")),"icons preserve exact routes");preview(v,args[0],"qd-extras-host-icons.png");
   });
   run("snapshot deduplication replacement stable focus removal and input invalidation",()->{
   Sink sink=new Sink();QdShellView v=fresh(sink);v.showMenu();v.selectKey("messages");
   List<QdShellView.Entry> list=new ArrayList<>(entries(0));list.add(null);list.add(new QdShellView.Entry("duplicate","messages",null));list.add(new QdShellView.Entry("invalid"," ",null));
   v.setEntries(list);list.clear();check(((Object[])field(v,"entries")).length==8,"snapshot independent and deduplicated");check(v.getSelectedKey().equals("messages"),"stable selection refresh");
   List<QdShellView.Entry> reordered=entries(0);Collections.reverse(reordered);v.setEntries(reordered);check(v.getSelectedKey().equals("messages")&&v.getSelectedIndex()==3,"reorder keeps stable key");
   v.onTouchEvent(new MotionEvent(0,20,60));v.setEntries(entries(0));v.onTouchEvent(new MotionEvent(1,20,60));check(sink.calls.isEmpty(),"catalogue refresh cancels pending touch");
   v.setEntries(Collections.singletonList(new QdShellView.Entry("工具","tools",null)));check(v.getSelectedIndex()==0,"shrink clamps");v.setEntries(null);check(v.getSelectedIndex()==-1&&v.getSelectedKey()==null,"empty clears selection");key(v,"CENTER");check(sink.calls.isEmpty(),"empty activation safe");
  });
  run("held keys deduplicate actions and focus movement",()->{
   Sink sink=new Sink();QdShellView v=fresh(sink);v.showMenu();v.handleKey("RIGHT",true);v.handleKey("RIGHT",true);check(v.getSelectedKey().equals("calendar"),"held move once");v.handleKey("RIGHT",false);
   v.handleKey("CENTER",true);v.handleKey("CENTER",true);check(sink.calls.equals(Arrays.asList("open:calendar")),"held confirm once");v.handleKey("CENTER",false);key(v,"CENTER");check(sink.calls.size()==2,"new confirmation after up");
   v.handleKey("SOFT_RIGHT",true);v.handleKey("SOFT_RIGHT",true);check(sink.calls.size()==3,"held exit once");v.cancelInput();key(v,"SOFT_RIGHT");check(sink.calls.size()==4,"ownership input reset");
  });
  run("touch focus feedback tap cancel keyboard takeover and scaled aspect",()->{
   Sink sink=new Sink();QdShellView v=fresh(sink);v.showMenu();v.layout(0,0,500,416);
   check(!v.onTouchEvent(new MotionEvent(0,0,100)),"letterbox margin excluded");touch(v,140,70);check(v.getSelectedKey().equals("calendar")&&sink.calls.equals(Arrays.asList("open:calendar")),"letterboxed touch uses uniform scale");
   v.onTouchEvent(new MotionEvent(0,sx(v,20),sy(v,70)));check(v.getSelectedKey().equals("arena"),"down focuses before release");preview(v,args[0],"qd-menu-touch-letterboxed.png");v.onTouchEvent(new MotionEvent(3,sx(v,20),sy(v,70)));check(sink.calls.size()==1,"cancel no open");
   v.onTouchEvent(new MotionEvent(0,sx(v,80),sy(v,70)));key(v,"RIGHT");v.onTouchEvent(new MotionEvent(1,sx(v,80),sy(v,70)));check(sink.calls.size()==1,"key cancels pending touch");
   touch(v,20,200);check(sink.calls.get(sink.calls.size()-1).startsWith("options:"),"scaled footer options");touch(v,150,200);check(sink.calls.get(sink.calls.size()-1).equals("exit"),"scaled footer exit");
  });
  run("touch scrolling and bottom indicator never activate a stale cell",()->{
   Sink sink=new Sink();QdShellView v=fresh(sink);v.setEntries(entries(15));v.showMenu();
   v.onTouchEvent(new MotionEvent(0,80,170));v.onTouchEvent(new MotionEvent(2,80,120));v.onTouchEvent(new MotionEvent(2,80,70));v.onTouchEvent(new MotionEvent(1,80,70));
   check(v.getFirstVisibleRow()>0&&sink.calls.isEmpty(),"vertical drag scrolls without opening");
   v.selectKey("contacts");touch(v,88,201);check(v.getSelectedIndex()==4&&sink.calls.isEmpty(),"down indicator scrolls one row without activation");
   v.selectKey("installed-game:14");touch(v,88,201);check(v.getSelectedIndex()==19&&sink.calls.isEmpty(),"last-window up indicator scrolls without activation");
  });
  run("subfolder title shared chrome status and empty unknown bars",()->{
   Sink sink=new Sink();QdShellView v=fresh(sink);v.showFolder("工具");
   v.setStatus(null,null,null,-1,-1);check((Integer)field(v,"signalBars")==-1&&(Integer)field(v,"batteryBars")==-1,"unknown remains unknown");
   v.setStatus("23:59","2026-12-07 一","运营商",99,99);check((Integer)field(v,"signalBars")==7&&(Integer)field(v,"batteryBars")==7,"bars clamp seven");
   v.setEntries(Arrays.asList(new QdShellView.Entry("设置","settings",null),new QdShellView.Entry("文件管理","files",null)));preview(v,args[0],"qd-folder-tools.png");
   Field f=QdShellView.class.getDeclaredField("font");f.setAccessible(true);Object font=f.get(v);f.set(v,null);Canvas c=draw(v);check(c.texts.contains("工具")&&c.texts.contains("选项")&&c.texts.contains("退出"),"folder chrome has requested title and softkeys");f.set(v,font);
   Canvas feature=new Canvas(176,208);v.drawChrome(feature,"名片夹","选项","返回");check(feature.image.getRGB(80,80)==0xffcdc7e0,"content area reserved for independent feature");ImageIO.write(feature.image,"png",Paths.get(args[0],"qd-shared-chrome.png").toFile());
  });
  System.out.println("QD UI: "+contracts+" production View/policy contracts; "+checks+" checks passed. AWT previews are host approximations, not Android screenshots.");
 }
}
'''

def main():
    output = Path(os.environ.get('QD_PREVIEW_DIR', '/tmp/nokia-qd-ui-preview'))
    output.mkdir(parents=True, exist_ok=True)
    home = Path(os.environ.get('NOKIA_TEST_JAVA_HOME', os.environ.get('JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64')))
    javac = str(home / 'bin/javac') if (home / 'bin/javac').is_file() else shutil.which('javac')
    java = str(home / 'bin/java') if (home / 'bin/java').is_file() else shutil.which('java')
    assert javac and java, 'JDK required'
    print('QD View SHA256:', hashlib.sha256((SOURCE / 'QdShellView.java').read_bytes()).hexdigest(), flush=True)
    with tempfile.TemporaryDirectory(prefix='qd-ui-') as folder:
        temp = Path(folder)
        for name, text in STUBS.items():
            path = temp / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding='utf-8')
        harness = temp / 'com/nokia/ultra/QdUiHostTest.java'
        harness.parent.mkdir(parents=True, exist_ok=True)
        harness.write_text(HARNESS, encoding='utf-8')
        production = [SOURCE / 'QdShellPolicy.java', SOURCE / 'QdShellView.java', ROOT / 'app/src/test/java/com/nokia/ultra/QdShellPolicyTest.java']
        subprocess.run([javac, '-encoding', 'UTF-8', '-d', str(temp / 'classes'), *map(str,temp.rglob('*.java')), *map(str,production)], check=True)
        subprocess.run([java, '-Djava.awt.headless=true', '-Dmaopao.assets=' + os.pathsep.join(map(str,_base.ASSET_ROOTS)), '-cp', str(temp/'classes'), 'com.nokia.ultra.QdUiHostTest', str(output)], check=True)
    print('Previews:', output)

if __name__ == '__main__':
    main()
