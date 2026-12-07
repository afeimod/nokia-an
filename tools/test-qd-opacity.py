#!/usr/bin/env python3
"""Regress QD fog through verbatim MainActivity page construction and the real QD View.

Android lifecycle/widgets/animator scheduling are boundary doubles. AWT composites
actual QdShellView output using the production parent's alpha and background; PNGs
are host evidence, not physical-device or Android GPU screenshots. The legacy
mutation restores the old unconditional 20% entry animation and must be rejected.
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


def block(source, signature):
    masked = re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'',
                    lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), source)
    assert masked.count(signature) == 1, 'Expected unique production method: ' + signature
    start = masked.index(signature)
    opening = masked.index('{', start)
    depth = 0
    for end in range(opening, len(masked)):
        depth += (masked[end] == '{') - (masked[end] == '}')
        if not depth:
            return source[start:end + 1]
    raise AssertionError('Unterminated method: ' + signature)


BASE = block(SOURCE, 'private void base(String name, Runnable redraw)')
METHODS = '\n\n'.join(block(SOURCE, signature) for signature in (
    'private QdShellView createQdView(', 'private Drawable themeBackground()',
    'private GradientDrawable gradient(int first, int last)', 'private LinearLayout vertical()',
))
_spec = importlib.util.spec_from_file_location('qd_opacity_doubles', ROOT / 'tools/test-qd-ui.py')
qd = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(qd)
STUBS = dict(qd.STUBS)
STUBS['android/view/View.java'] = STUBS['android/view/View.java'].replace(
    'public class View {', '''public class View {
 public static final int GONE=8;
 public interface OnClickListener{void onClick(View view);}
 public Object parent,background;public int visibility;public float alpha=1f;
 public final Animator animator=new Animator(this);
 public static final class Animator{
  final View view;public int starts,cancels;public long duration;public Float target;
  Animator(View view){this.view=view;}public Animator alpha(float value){target=value;return this;}
  public Animator setDuration(long value){duration=value;return this;}
  public void start(){starts++;}public void cancel(){cancels++;target=null;}
  public void finish(){if(target!=null){view.setAlpha(target);target=null;}}
 }
 public void setAlpha(float value){alpha=value;}public float getAlpha(){return alpha;}
 public Animator animate(){return animator;}public void setVisibility(int value){visibility=value;}
 public Object getParent(){return parent;}public void setBackground(Object value){background=value;}
 public void setBackgroundColor(int value){background=value;}public void setOnClickListener(OnClickListener listener){}
''')
# Match Android Paint semantics for shader alpha as well as bitmap alpha. Keep
# this local: importing the existing QD harness must not alter another suite.
STUBS['android/graphics/Canvas.java'] = STUBS['android/graphics/Canvas.java'].replace(
    'g.setComposite(AlphaComposite.SrcOver);g.setStroke',
    'g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,p.shader==null?1f:p.alpha/255f));g.setStroke').replace(
    'new Color(p.color,true)', 'new Color((p.color&0xffffff)|(p.alpha<<24),true)')
STUBS['android/graphics/drawable/Drawable.java'] = 'package android.graphics.drawable;public class Drawable{}'
STUBS['android/graphics/drawable/GradientDrawable.java'] = '''package android.graphics.drawable;
public class GradientDrawable extends Drawable{public enum Orientation{TOP_BOTTOM}public final int[] colors;public GradientDrawable(Orientation o,int[] colors){this.colors=colors;}}'''

HARNESS = r'''package com.nokia.ultra;
import android.content.*;import android.graphics.*;import android.graphics.drawable.*;import android.view.*;
import java.util.*;import java.nio.file.Paths;import java.nio.file.Path;import java.lang.reflect.*;import java.io.*;import javax.imageio.ImageIO;
public final class QdOpacityHostTest extends Context {
 static int checks,contracts;
 static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
 interface Contract{void run()throws Exception;}
 static void run(String name,Contract test)throws Exception{test.run();contracts++;System.out.println("PASS "+name);}
 static class Group extends View{
  final List<View> children=new ArrayList<>();Group(Context c){super(c);}
  void addView(View child){addView(child,null);}void addView(View child,Object params){children.add(child);child.parent=this;}
  int getChildCount(){return children.size();}View getChildAt(int n){return children.get(n);}
  void removeViewAt(int n){children.remove(n).parent=null;}
 }
 static final class FrameLayout extends Group{FrameLayout(Context c){super(c);}static final class LayoutParams{LayoutParams(int w,int h){}}}
 static final class LinearLayout extends Group{
  static final int VERTICAL=1;LinearLayout(Context c){super(c);}void setOrientation(int value){}
  static final class LayoutParams{LayoutParams(int w,int h){}LayoutParams(int w,int h,int weight){}}
 }
 static class TextView extends View{
  String text;TextView(Context c){super(c);}void setText(String value){text=value;}
  void setTypeface(Object face,int style){}void setPadding(int a,int b,int c,int d){}void setGravity(int value){}
 }
 final class StatusTitle extends TextView{StatusTitle(){super(QdOpacityHostTest.this);}}
 static final class ThemeTypography{static Object load(Context c,String name){return null;}}
 static final class ShellThemes{
  static final int LEGACY_COUNT=10;static String backgroundAsset(int theme){return "";}
 }
 static final class BitmapDrawable extends Drawable{BitmapDrawable(Object resources,Bitmap bitmap){}void setGravity(int value){}}
 static final class Gravity{static final int RIGHT=1,CENTER_VERTICAL=2,FILL=3;}
 static final class Color{static final int TRANSPARENT=0;}
 static final class Handler{void removeCallbacks(Runnable action){}void postDelayed(Runnable action,long delay){}}
 final FrameLayout lcd=new FrameLayout(this);final View shell=new View(this);
 final Handler handler=new Handler();final Runnable qdClockTick=()->{};
 final List<Object> choices=new ArrayList<>(),actions=new ArrayList<>();
 final Map<String,Bitmap> assets=new HashMap<>();
 HandsetModel handset=HandsetModel.NGAGE_QD;
 LcdScreenFilter lcdScreenFilter=LcdScreenFilter.preset("stn").withControl(LcdScreenFilter.Control.FROST,73);
 QdShellView qdShell;LinearLayout page;FrameLayout body;TextView title,left,right;View themeBackdrop;
 Object folderRows,calendarMonth,calendarLunarLabel,mediaMenuRoot,pendingMediaMenuParent;
 Runnable acceptAction,optionAction,currentPage,leftAction,rightAction;
 String pageName,themeFont="default";int index,columns,mediaMenuRootIndex,theme;
 int accent=0xffe8e4f6,bottom=0xffc8c2df,top=0xffdcd8ef,ink=0xff30263e;
 boolean ttpodScreen,resumed=true;
 void releaseContent(){qdShell=null;}void dismissOverlay(){}void ensureThemeBackdrop(){themeBackdrop=null;}
 void updateBackdropPlayback(){}void refreshCellularHeader(){}void tapView(View v){}void accept(){}void back(){}
 TextView label(String text,int size,int color){TextView v=new TextView(this);v.setText(text);return v;}
 Object getResources(){return null;}void updateQdStatus(){qdShell.setStatus("8:28","2004-01-01 四","中国移动",5,6);}
 __BASE__
 __METHODS__
 static final QdShellView.Listener SINK=new QdShellView.Listener(){public void onOpen(String k){}public void onOptions(String k){}public void onExit(){}};
 static List<QdShellView.Entry> entries(){
  String[] keys={"arena","contacts","calendar","phone","messages","web","extras","tools"};
  String[] titles={"Arena","名片夹","日历","电话","信息","网络","附加功能","工具"};
  List<QdShellView.Entry> entries=new ArrayList<>();for(int i=0;i<keys.length;i++)entries.add(new QdShellView.Entry(titles[i],keys[i],null));return entries;
 }
 static QdShellView build(QdOpacityHostTest h,String name){
  h.base(name,()->{});QdShellView v=h.createQdView(SINK);v.layout(0,0,352,416);v.setEntries(entries());
  if(!name.equals("QD 待机"))v.showFolder(name);return v;
 }
 static Canvas render(QdShellView v){Canvas c=new Canvas(v.getWidth(),v.getHeight());v.onDraw(c);return c;}
 static java.awt.image.BufferedImage composite(QdOpacityHostTest h,Canvas source){
  GradientDrawable background=(GradientDrawable)h.page.background;
  java.awt.image.BufferedImage image=new java.awt.image.BufferedImage(source.image.getWidth(),source.image.getHeight(),java.awt.image.BufferedImage.TYPE_INT_ARGB);
  java.awt.Graphics2D g=image.createGraphics();
  g.setPaint(new java.awt.GradientPaint(0,0,new java.awt.Color(background.colors[0],true),0,image.getHeight(),new java.awt.Color(background.colors[1],true)));
  g.fillRect(0,0,image.getWidth(),image.getHeight());
  g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER,h.body.getAlpha()));
  g.drawImage(source.image,0,0,null);g.dispose();return image;
 }
 static Object field(Object target,String name)throws Exception{Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);}
 static int[] pixels(java.awt.image.BufferedImage image){return image.getRGB(0,0,image.getWidth(),image.getHeight(),null,0,image.getWidth());}
 static void paintClean(QdShellView v)throws Exception{
  Object paint=field(v,"paint");check(((Integer)field(paint,"alpha"))==255,"QD Paint alpha restored to opaque");
  check(field(paint,"shader")==null,"gradient shader never leaks");check(field(paint,"colorFilter")==null,"glyph tint never leaks to icons/wallpaper");
  check(field(paint,"style")==Paint.Style.FILL,"stroke style restored to fill");
 }
 static void write(java.awt.image.BufferedImage image,Path output,String name)throws Exception{ImageIO.write(image,"png",output.resolve(name).toFile());}
 public static void main(String[] args)throws Exception{
  Path output=Paths.get(args[0]);String prefix=args[1];
  run("QD full-screen parent opacity first frame and repeated page transitions",()->{
   QdOpacityHostTest h=new QdOpacityHostTest();LcdScreenFilter chosen=h.lcdScreenFilter;
   for(String name:new String[]{"功能表","QD 待机","附加功能","工具","功能表"}){
    QdShellView v=build(h,name);Canvas direct=render(v);java.awt.image.BufferedImage parent=composite(h,direct);
    if(name.equals("功能表")){write(direct.image,output,prefix+"-qd-direct.png");write(parent,output,prefix+"-qd-parent.png");}
    check(h.body.getAlpha()==1f,"QD parent must be opaque on the first frame: "+name+" alpha="+h.body.getAlpha());
    check(h.body.animator.target==null&&h.body.animator.starts==0,"QD must not schedule a later whole-LCD fade");
    check(Arrays.equals(pixels(direct.image),pixels(parent)),"opaque QD content hides the actual pale QD page background");
    check(Arrays.stream(pixels(direct.image)).allMatch(pixel->(pixel>>>24)==255),"QD direct draw has no translucent holes");
    check(h.title.visibility==View.GONE&&((View)h.left.getParent()).visibility==View.GONE,"QD owns header/footer");
    check(h.lcdScreenFilter==chosen&&h.lcdScreenFilter.enabled,"user-selected STN and custom frost preserved");
    check(h.lcdScreenFilter.frost==73&&h.lcdScreenFilter.alpha(LcdScreenFilter.Control.BACKLIGHT)>0,"intentional optical effect values retained");
    paintClean(v);
   }
  });
  run("non-QD retains the existing 150ms body animation",()->{
   QdOpacityHostTest h=new QdOpacityHostTest();h.handset=HandsetModel.N5320;h.base("待机",()->{});
   check(h.body.getAlpha()==.2f,"non-QD retains 20% start");check(h.body.animator.starts==1&&h.body.animator.duration==150,"non-QD 150ms entry animation");
   check(h.body.animator.target!=null&&h.body.animator.target==1f,"non-QD still animates to full opacity");
   h.body.animator.finish();check(h.body.getAlpha()==1f,"non-QD animation can complete");
  });
  run("QD Paint and bitmap composition are stable across menu standby feature and fallback text",()->{
   QdOpacityHostTest h=new QdOpacityHostTest();QdShellView v=build(h,"功能表");int[] menu=pixels(render(v).image);paintClean(v);
   v.showStandby();int[] standby=pixels(render(v).image);paintClean(v);
   v.showMenu();check(Arrays.equals(menu,pixels(render(v).image)),"standby shader/text state does not change next menu");
   Canvas feature=new Canvas(352,416);feature.scale(2,2);v.drawChrome(feature,"名片夹","选项","返回");paintClean(v);
   check(feature.image.getRGB(160,160)==0xffcdc7e0,"shared feature content background is opaque BODY");
   int[] iconPixels=new int[512];Arrays.fill(iconPixels,0xff15b45c);
   v.setEntries(Arrays.asList(new QdShellView.Entry("实装图标","installed",Bitmap.createBitmap(iconPixels,32,16,Bitmap.Config.ARGB_8888))));
   check(render(v).image.getRGB(58,126)==0xff15b45c,"host bitmap is neither tinted nor alpha reduced after glyph chrome");paintClean(v);
   v.setEntries(entries());v.selectKey("contacts");v.showStandby();check(Arrays.equals(standby,pixels(render(v).image)),"icons and glyph filters never tint later wallpaper");
   Field font=QdShellView.class.getDeclaredField("font");font.setAccessible(true);Object value=font.get(v);font.set(v,null);v.showMenu();render(v);paintClean(v);
   font.set(v,value);check(Arrays.equals(menu,pixels(render(v).image)),"fallback text cannot contaminate subsequent bitmap font frames");
  });
  System.out.println("QD opacity: "+contracts+" production-method/render contracts; "+checks+" checks; AWT and widget/animator doubles, no Android/device claim.");
 }
}
'''


def legacy_base():
    """Replace only the production base's final entry-animation decision."""
    marker = '    shell.invalidate();'
    assert BASE.count(marker) == 1
    # Everything before opacity setup stays verbatim, including parent background
    # and body hierarchy. The legacy branch is the exact pre-fix two-line behavior.
    position = BASE.index('    body.animate().cancel();') if '    body.animate().cancel();' in BASE else -1
    if position == -1:
        position = BASE.index('    if (handset.isQd())', BASE.index('    right.setOnClickListener(')) if 'if (handset.isQd())' in BASE[BASE.index('    right.setOnClickListener('):] else BASE.index('    body.setAlpha(.2f);')
    return (BASE[:position] + '    body.setAlpha(.2f);\n'
            '    body.animate().alpha(1).setDuration(150).start();\n' + BASE[BASE.index(marker):])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, default=Path('/tmp/nokia-qd-opacity-preview'))
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    home = Path(os.environ.get('NOKIA_TEST_JAVA_HOME', os.environ.get('JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64')))
    javac = str(home / 'bin/javac') if (home / 'bin/javac').is_file() else shutil.which('javac')
    java = str(home / 'bin/java') if (home / 'bin/java').is_file() else shutil.which('java')
    assert javac and java, 'JDK required'
    with tempfile.TemporaryDirectory(prefix='qd-opacity-') as folder:
        temp = Path(folder)
        for name, text in STUBS.items():
            path = temp / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding='utf-8')
        harness = temp / 'com/nokia/ultra/QdOpacityHostTest.java'
        production = [JAVA / name for name in ('QdShellView.java', 'QdShellPolicy.java', 'HandsetModel.java', 'KeyMap.java', 'LcdScreenFilter.java', 'LcdContentColor.java')]
        for prefix, base in [('before', legacy_base()), ('after', BASE)]:
            harness.write_text(HARNESS.replace('__BASE__', base).replace('__METHODS__', METHODS), encoding='utf-8')
            subprocess.run([javac, '-encoding', 'UTF-8', '-d', str(temp / 'classes'), *map(str, temp.rglob('*.java')), *map(str, production)], check=True)
            result = subprocess.run([java, '-Djava.awt.headless=true', '-Dmaopao.assets=' + os.pathsep.join(map(str, qd._base.ASSET_ROOTS)), '-cp', str(temp / 'classes'), 'com.nokia.ultra.QdOpacityHostTest', str(args.output), prefix], capture_output=True, text=True)
            if prefix == 'before':
                assert result.returncode != 0 and 'QD parent must be opaque on the first frame' in result.stderr, result.stdout + result.stderr
                print('PASS legacy 20% opacity mutation rejected by production-parent first-frame regression', flush=True)
            else:
                print(result.stdout, end='', flush=True)
                if result.returncode:
                    print(result.stderr, end='')
                    raise SystemExit(result.returncode)
    (args.output / 'qd-opacity-evidence.json').write_text(json.dumps({
        'evidence': 'Host AWT composition of real QdShellView, verbatim MainActivity base/createQdView/themeBackground; widget and animation scheduling doubles',
        'main_sha256': hashlib.sha256(SOURCE.encode()).hexdigest(),
        'qd_sha256': hashlib.sha256((JAVA / 'QdShellView.java').read_bytes()).hexdigest(),
        'legacy_mutation': 'Only final body opacity branch restored to former unconditional .2f -> 1 / 150ms; first-frame assertion rejects it',
        'filter_boundary': 'User-selected immutable STN + custom frost remains unchanged; optical renderer and Android GPU not emulated',
        'device_verified': False,
    }, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print('Host before/after evidence:', args.output)


if __name__ == '__main__':
    main()
