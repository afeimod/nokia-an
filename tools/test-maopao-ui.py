#!/usr/bin/env python3
"""Compile the real community View with Android doubles and original image/font assets.

AWT images approximate host drawing; they are not Android rendering evidence.
The contract exercises real View/Policy navigation, input and host callbacks.
"""
from pathlib import Path
import hashlib
import os
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SOURCES = ROOT / 'app/src/main/java/com/nokia/ultra'
ASSET_ROOTS = [ROOT / 'app/src/main/assets', ROOT / 'runtime/mrp/src/main/assets']
STUBS = {
# The unchanged View resolves unqualified System.nanoTime in its own package.
# Freeze only its monotonic animation clock so host scheduling cannot skip phases.
'com/nokia/ultra/System.java': '''package com.nokia.ultra; public final class System {public static final java.io.PrintStream out=java.lang.System.out;public static long nanoTime(){return 10000000000L;}}''',
'android/content/Context.java': '''package android.content;
public class Context { final android.content.res.AssetManager assets=new android.content.res.AssetManager(); public android.content.res.AssetManager getAssets(){return assets;} }''',
'android/content/res/AssetManager.java': '''package android.content.res;
import java.io.*;import java.nio.file.*;import java.util.*;
public class AssetManager {
 public static final List<String> opened=new ArrayList<>();
 public static class TaggedStream extends FilterInputStream {public final String name; TaggedStream(InputStream in,String name){super(in);this.name=name;}}
 public InputStream open(String name)throws IOException {for(String value:System.getProperty("maopao.assets").split(java.util.regex.Pattern.quote(File.pathSeparator))){Path root=Paths.get(value).toAbsolutePath().normalize();Path file=root.resolve(name).normalize();if(!file.startsWith(root))throw new IOException("Asset escape");if(Files.isRegularFile(file)){InputStream stream=Files.newInputStream(file);opened.add(name);return new TaggedStream(stream,name);}}throw new FileNotFoundException(name);}
}''',
'android/util/SparseBooleanArray.java': '''package android.util; import java.util.*; public class SparseBooleanArray { final Set<Integer> v=new HashSet<>(); public boolean get(int k){return v.contains(k);} public void put(int k,boolean b){if(b)v.add(k);else v.remove(k);} public void delete(int k){v.remove(k);} public void clear(){v.clear();} }''',
'android/graphics/Shader.java': 'package android.graphics; public class Shader { public enum TileMode {CLAMP} }',
'android/graphics/LinearGradient.java': '''package android.graphics; public class LinearGradient extends Shader { final float x,y,a,b; final int[] c; public LinearGradient(float x,float y,float a,float b,int f,int t,TileMode m){this(x,y,a,b,new int[]{f,t},null,m);} public LinearGradient(float x,float y,float a,float b,int[] c,float[] p,TileMode m){this.x=x;this.y=y;this.a=a;this.b=b;this.c=c;} }''',
'android/graphics/Typeface.java': '''package android.graphics; public class Typeface { public static final int NORMAL=0,BOLD=1; final int style; Typeface(int s){style=s;} public static Typeface create(String n,int s){return new Typeface(s);} }''',
'android/graphics/RectF.java': '''package android.graphics; public class RectF { public float left,top,right,bottom;float l,t,r,b;public RectF(){}public RectF(float l,float t,float r,float b){set(l,t,r,b);} public void set(float l,float t,float r,float b){this.l=left=l;this.t=top=t;this.r=right=r;this.b=bottom=b;}public float width(){return right-left;}public float height(){return bottom-top;} }''',
'android/graphics/Rect.java': '''package android.graphics; public class Rect {public int left,top,right,bottom; public Rect(){} public Rect(int l,int t,int r,int b){set(l,t,r,b);}public void set(int l,int t,int r,int b){left=l;top=t;right=r;bottom=b;}public int width(){return right-left;}public int height(){return bottom-top;} }''',
'android/graphics/Bitmap.java': '''package android.graphics;
import java.awt.image.BufferedImage;
public class Bitmap { public enum Config {ARGB_8888} public final BufferedImage image;public final String name;Bitmap(BufferedImage image,String name){this.image=image;this.name=name;}public int getWidth(){return image.getWidth();}public int getHeight(){return image.getHeight();}public static Bitmap createBitmap(int[] colors,int width,int height,Config c){BufferedImage image=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);image.setRGB(0,0,width,height,colors,0,width);return new Bitmap(image,"glyph");} }''',
'android/graphics/BitmapFactory.java': '''package android.graphics;
import java.io.*;import javax.imageio.ImageIO;import android.content.res.AssetManager;
public class BitmapFactory {public static Bitmap decodeStream(InputStream stream){try{java.awt.image.BufferedImage image=ImageIO.read(stream);if(image==null)return null;String name=stream instanceof AssetManager.TaggedStream?((AssetManager.TaggedStream)stream).name:"decoded";return new Bitmap(image,name);}catch(IOException e){return null;}} }''',
'android/graphics/Path.java': '''package android.graphics; public class Path { final java.awt.geom.Path2D.Float p=new java.awt.geom.Path2D.Float(); public void reset(){p.reset();} public void moveTo(float x,float y){p.moveTo(x,y);} public void lineTo(float x,float y){p.lineTo(x,y);} public void close(){p.closePath();} }''',
'android/graphics/PorterDuff.java': '''package android.graphics; public final class PorterDuff {public enum Mode {SRC_IN}}''',
'android/graphics/PorterDuffColorFilter.java': '''package android.graphics; public final class PorterDuffColorFilter {final int color; final PorterDuff.Mode mode;public PorterDuffColorFilter(int color,PorterDuff.Mode mode){this.color=color;this.mode=mode;}}''',
'android/graphics/Paint.java': '''package android.graphics;
public class Paint { public static final int ANTI_ALIAS_FLAG=1,FILTER_BITMAP_FLAG=2; public enum Style{FILL,STROKE} public enum Align{LEFT,CENTER,RIGHT}
 int color=0xff000000,alpha=255; float size=12,stroke=1; Style style=Style.FILL; Align align=Align.LEFT; Typeface face=Typeface.create("",0); Shader shader;PorterDuffColorFilter colorFilter;boolean antiAlias,filterBitmap;
 static final java.awt.Font base=font(); static java.awt.Font font(){try{return java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT,new java.io.File("/usr/share/fonts/truetype/wqy/wqy-microhei.ttc"));}catch(Exception e){return new java.awt.Font("SansSerif",0,12);}}
 public Paint(){}public Paint(int flags){antiAlias=(flags&1)!=0;filterBitmap=(flags&2)!=0;}public void setAntiAlias(boolean value){antiAlias=value;}public void setFilterBitmap(boolean value){filterBitmap=value;}public void setAlpha(int value){alpha=value;}
 public void setColor(int v){color=v;alpha=(v>>>24)&255;} public void setStyle(Style v){style=v;} public void setStrokeWidth(float v){stroke=v;} public void setTextSize(float v){size=v;} public void setTextAlign(Align v){align=v;} public void setTypeface(Typeface v){face=v;} public void setShader(Shader v){shader=v;}public void setColorFilter(PorterDuffColorFilter v){colorFilter=v;}
 java.awt.Font f(){return base.deriveFont(face.style,size);} public float measureText(String s){return (float)f().getStringBounds(s,new java.awt.font.FontRenderContext(null,true,true)).getWidth();} public int breakText(String s,boolean f,float w,float[] measured){int i=0;while(i<s.length()&&measureText(s.substring(0,i+1))<=w)i++;return i;}
}''',
'android/graphics/Canvas.java': '''package android.graphics;
import java.awt.*;import java.awt.geom.*;import java.awt.image.*;import java.util.*;
public class Canvas { public final BufferedImage image; Graphics2D g; final ArrayList<Graphics2D> stack=new ArrayList<>(); public final ArrayList<String> texts=new ArrayList<>(),bitmaps=new ArrayList<>();public int glyphDraws;public final ArrayList<String> bitmapBounds=new ArrayList<>();
 public Canvas(int w,int h){image=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);g=image.createGraphics();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);}
 public int save(){stack.add(g);g=(Graphics2D)g.create();return stack.size();}public void restoreToCount(int n){while(stack.size()>=n){g.dispose();g=stack.remove(stack.size()-1);}} public void scale(float x,float y){g.scale(x,y);}public void translate(float x,float y){g.translate(x,y);}public void drawColor(int c){g.setColor(new Color(c,true));g.fillRect(0,0,image.getWidth(),image.getHeight());}
 void apply(Paint p){g.setComposite(AlphaComposite.SrcOver);g.setStroke(new BasicStroke(p.stroke));g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,p.antiAlias?RenderingHints.VALUE_ANTIALIAS_ON:RenderingHints.VALUE_ANTIALIAS_OFF);if(p.shader instanceof LinearGradient){LinearGradient l=(LinearGradient)p.shader;float[] a=new float[l.c.length];Color[] c=new Color[l.c.length];for(int i=0;i<c.length;i++){a[i]=i/(float)(c.length-1);c[i]=new Color(l.c[i],true);}g.setPaint(new java.awt.LinearGradientPaint(l.x,l.y,l.a,l.b,a,c));}else g.setColor(new Color(p.color,true));}
 void shape(java.awt.Shape s,Paint p){apply(p);if(p.style==Paint.Style.FILL)g.fill(s);else g.draw(s);}public void drawRect(float l,float t,float r,float b,Paint p){shape(new Rectangle2D.Float(l,t,r-l,b-t),p);}public void drawRect(RectF r,Paint p){drawRect(r.left,r.top,r.right,r.bottom,p);}public void drawRoundRect(RectF r,float x,float y,Paint p){shape(new RoundRectangle2D.Float(r.left,r.top,r.width(),r.height(),x*2,y*2),p);}public void drawCircle(float x,float y,float r,Paint p){shape(new Ellipse2D.Float(x-r,y-r,r*2,r*2),p);}public void drawLine(float x,float y,float a,float b,Paint p){apply(p);g.draw(new Line2D.Float(x,y,a,b));}public void drawPath(Path v,Paint p){shape(v.p,p);}public void drawText(String s,float x,float y,Paint p){texts.add(s);apply(p);g.setFont(p.f());float w=p.measureText(s);g.drawString(s,x-(p.align==Paint.Align.CENTER?w/2:p.align==Paint.Align.RIGHT?w:0),y);}
 public void drawBitmap(Bitmap bitmap,Rect source,RectF destination,Paint paint){if(bitmap==null)throw new AssertionError("null bitmap");Rect src=source==null?new Rect(0,0,bitmap.getWidth(),bitmap.getHeight()):source;if(src.left<0||src.top<0||src.right>bitmap.getWidth()||src.bottom>bitmap.getHeight())throw new AssertionError("bitmap source out of bounds");if(destination.width()<=0||destination.height()<=0)throw new AssertionError("empty bitmap destination");bitmaps.add(bitmap.name);if("glyph".equals(bitmap.name))glyphDraws++;g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,(paint==null?255:paint.alpha)/255f));g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,paint!=null&&paint.filterBitmap?RenderingHints.VALUE_INTERPOLATION_BILINEAR:RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);AffineTransform a=new AffineTransform();a.translate(destination.left,destination.top);a.scale(destination.width()/src.width(),destination.height()/src.height());BufferedImage image=bitmap.image.getSubimage(src.left,src.top,src.width(),src.height());if(paint!=null&&paint.colorFilter!=null){if(paint.colorFilter.mode!=PorterDuff.Mode.SRC_IN)throw new AssertionError("unsupported color filter");BufferedImage tinted=new BufferedImage(src.width(),src.height(),BufferedImage.TYPE_INT_ARGB);for(int y=0;y<src.height();y++)for(int x=0;x<src.width();x++){int alpha=((image.getRGB(x,y)>>>24)*(paint.colorFilter.color>>>24)+127)/255;tinted.setRGB(x,y,(alpha<<24)|(paint.colorFilter.color&0xffffff));}image=tinted;}bitmapBounds.add(bitmap.name+":"+destination.left+","+destination.top+","+destination.right+","+destination.bottom);g.drawImage(image,a,null);g.setComposite(AlphaComposite.SrcOver);}
 public void drawBitmap(Bitmap bitmap,float x,float y,Paint paint){drawBitmap(bitmap,null,new RectF(x,y,x+bitmap.getWidth(),y+bitmap.getHeight()),paint);}
}''',
'android/view/View.java': '''package android.view; import android.content.Context;import android.graphics.Canvas; public class View {int w=240,h=320;final Context context;public int scheduledInvalidations;public long nextInvalidation,postedDelay;public Runnable delayed;public boolean postDelayed(Runnable action,long delay){delayed=action;postedDelay=delay;return true;}public void dispatchDelayed(){Runnable action=delayed;delayed=null;if(action!=null)action.run();}public View(Context c){context=c;}public Context getContext(){return context;} public void setFocusable(boolean v){}public void setFocusableInTouchMode(boolean v){}public void setContentDescription(String s){}public void invalidate(){}public void postInvalidateDelayed(long delay){if(delay<=0)throw new AssertionError("nonpositive redraw interval");scheduledInvalidations++;nextInvalidation=delay;}protected void onDraw(Canvas c){}public boolean onTouchEvent(MotionEvent e){return false;}public boolean performClick(){return true;} protected void onDetachedFromWindow(){}public int getWidth(){return w;}public int getHeight(){return h;}public void layout(int l,int t,int r,int b){w=r-l;h=b-t;} }''',
'android/view/MotionEvent.java': '''package android.view; public class MotionEvent {public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3;final int a;final float x,y;public MotionEvent(int a,float x,float y){this.a=a;this.x=x;this.y=y;}public int getActionMasked(){return a;}public float getX(){return x;}public float getY(){return y;}}''',
'android/view/KeyEvent.java': 'package android.view; public class KeyEvent {' + ''.join('public static final int '+name+'='+str(i+1)+';' for i,name in enumerate(['KEYCODE_DPAD_UP','KEYCODE_2','KEYCODE_DPAD_DOWN','KEYCODE_8','KEYCODE_DPAD_LEFT','KEYCODE_4','KEYCODE_DPAD_RIGHT','KEYCODE_6','KEYCODE_DPAD_CENTER','KEYCODE_ENTER','KEYCODE_NUMPAD_ENTER','KEYCODE_5','KEYCODE_SOFT_LEFT','KEYCODE_SOFT_RIGHT','KEYCODE_BACK','KEYCODE_DEL'])) + '}',
}
HARNESS = r'''package com.nokia.ultra;
import android.content.Context;import android.content.res.AssetManager;import android.graphics.Canvas;import android.view.*;import java.util.*;import java.nio.file.*;import java.lang.reflect.*;import javax.imageio.ImageIO;
public final class MaopaoUiHostTest {
 static int checks,contracts;
 static void check(boolean v,String message){checks++;if(!v)throw new AssertionError(message);}
 interface Test {void run()throws Exception;}
 static void run(String name,Test test)throws Exception{test.run();contracts++;System.out.println("PASS "+name);}
 static final class Sink implements MaopaoCommunityView.Listener {final List<String> calls=new ArrayList<>();public void onImport(){calls.add("import");}public void onRun(String id){calls.add("run:"+id);}public void onRemove(String id){calls.add("remove:"+id);}public void onExit(){calls.add("exit");}public void onHelp(){calls.add("help");}public void onGraphicsSettings(){calls.add("graphics");}}
 static Object field(Object target,String name)throws Exception{Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);}
 static MaopaoCommunityPolicy nav(MaopaoCommunityView v)throws Exception{return (MaopaoCommunityPolicy)field(v,"navigation");}
 static void key(MaopaoCommunityView v,int k){check(v.keyDown(k),"down handled");check(v.keyUp(k),"up handled");}
 static void touch(MaopaoCommunityView v,float x,float y){check(v.onTouchEvent(new MotionEvent(0,x*v.getWidth()/240f,y*v.getHeight()/320f)),"touch down "+x+","+y);check(v.onTouchEvent(new MotionEvent(1,x*v.getWidth()/240f,y*v.getHeight()/320f)),"touch up");}
 static void home(MaopaoCommunityView v,int index){touch(v,45+(index%3)*70,74+(index/3)*82);}
 static void reset(MaopaoCommunityView v){while(v.back()){} }
 static Canvas draw(MaopaoCommunityView v){Canvas c=new Canvas(v.getWidth(),v.getHeight());v.onDraw(c);return c;}
 static void preview(MaopaoCommunityView v,String folder,String name)throws Exception{ImageIO.write(draw(v).image,"png",Paths.get(folder,name).toFile());}
 static MaopaoCommunityView fresh(Sink sink){MaopaoCommunityView v=new MaopaoCommunityView(new Context(),sink);key(v,KeyEvent.KEYCODE_5);return v;}
 static List<MaopaoCommunityView.Entry> sampleEntries(int count){List<MaopaoCommunityView.Entry> entries=new ArrayList<>();for(int i=0;i<count;i++)entries.add(new MaopaoCommunityView.Entry("id"+i,"本地示例应用 "+(i+1),"测试注入 MRP",true,i==2));return entries;}
 static List<MaopaoCommunityView.Entry> entries(){return Arrays.asList(new MaopaoCommunityView.Entry("a","真实游戏A","156 KB",true,false),null,new MaopaoCommunityView.Entry("a","duplicate",""),new MaopaoCommunityView.Entry("b","本地运行B","MRP",true,true),new MaopaoCommunityView.Entry("","invalid",""));}
 public static void main(String[] args)throws Exception{
  run("policy defaults grid wrapping and eight visible rows",()->{
   MaopaoCommunityPolicy p=new MaopaoCommunityPolicy();check(!p.back(),"home has no parent");check(p.homeIndex==4,"QQ is initial selection");check(p.VISIBLE_ROWS==8,"eight logical rows");
   for(int i=0;i<40;i++){p.homeMove(-1,0);check(p.homeIndex>=0&&p.homeIndex<9,"horizontal bounds");p.homeMove(0,1);check(p.homeIndex>=0&&p.homeIndex<9,"vertical bounds");}
   p.open(p.INSTALLED);for(int i=0;i<100;i++){p.moveRow(1,19);check(p.row>=p.firstRow&&p.row<p.firstRow+8,"scroll reveals row");}
   p.selectRow(15,19);p.detail();p.confirmRemove();check(p.back()&&p.page==p.DETAIL,"remove back detail");check(p.back()&&p.page==p.INSTALLED&&p.row==15,"list selection restored");p.clamp(1);check(p.row==0&&p.firstRow==0,"catalog shrink");p.selectTab(-1);check(p.tab==3,"tabs wrap");
  });
  run("original splash artwork timer touch and key repeats",()->{
   Sink sink=new Sink();MaopaoCommunityView v=new MaopaoCommunityView(new Context(),sink);check((Boolean)field(v,"splash"),"splash initially visible");check(v.postedDelay==1500&&v.delayed!=null,"one bounded splash timer");Canvas splash=draw(v);check(splash.bitmaps.contains("maopao/splash-mark.png"),"original splash drawn");check(splash.texts.isEmpty()&&splash.glyphDraws>0,"splash uses pixel font");check(v.nextInvalidation==120,"splash redraw interval");preview(v,args[0],"maopao-splash.png");Field started=MaopaoCommunityView.class.getDeclaredField("splashStarted");started.setAccessible(true);for(int phase=0;phase<4;phase++){started.setLong(v,System.nanoTime()-(phase*180000000L+90000000L));Canvas frame=draw(v);for(int dot=0;dot<3;dot++)check(frame.image.getRGB(170+dot*5,293)==(dot<phase?0xffffffff:0xff000000),"actual splash animation phase "+phase+" dot "+dot);ImageIO.write(frame.image,"png",Paths.get(args[0],"maopao-splash-"+phase+".png").toFile());}v.dispatchDelayed();check(!(Boolean)field(v,"splash")&&nav(v).page==0&&sink.calls.isEmpty(),"timer dismisses without activation");
   MaopaoCommunityView touched=new MaopaoCommunityView(new Context(),sink);touch(touched,115,155);check(!(Boolean)field(touched,"splash")&&nav(touched).page==0&&sink.calls.isEmpty(),"first touch only dismisses splash");
   MaopaoCommunityView keyed=new MaopaoCommunityView(new Context(),sink);check(keyed.keyDown(KeyEvent.KEYCODE_5),"first key consumed");check(keyed.keyDown(KeyEvent.KEYCODE_5),"held key consumed");check(!(Boolean)field(keyed,"splash")&&nav(keyed).page==0&&sink.calls.isEmpty(),"held dismiss key does not activate");keyed.keyUp(KeyEvent.KEYCODE_5);key(keyed,KeyEvent.KEYCODE_5);check(nav(keyed).page==8,"fresh key after release activates QQ shortcut");
  });
  run("real original bitmaps and pixel font load and draw",()->{
   Sink sink=new Sink();MaopaoCommunityView v=fresh(sink);check(v.scheduledInvalidations==0,"no redraw scheduled before draw");Canvas canvas=draw(v);
   String[] icons={"appbox","pvz","kart","netgame","qq","gamepad","book","hunt","landlord","package","splash-mark","header-logo","title","selection","tab-star","tab-new","tab-category","tab-mine","tab-active","list-frame","scroll-up","scroll-down","clock","list-package","row-active","plus","minus"};
   for(String icon:icons)check(AssetManager.opened.contains("maopao/"+icon+".png"),"original asset loaded "+icon);
   for(String icon:Arrays.asList("appbox","pvz","kart","netgame","qq","gamepad","book","hunt","landlord","selection"))check(canvas.bitmaps.contains("maopao/"+icon+".png"),"original home bitmap drawn "+icon);
   check(AssetManager.opened.stream().anyMatch(s->s.endsWith("gb16.uc2")),"real UC2 pixel font loaded");check(((byte[])field(v,"font")).length==2097152,"complete 2 MiB UC2 font");check(canvas.texts.isEmpty(),"no system text fallback");check(canvas.glyphDraws>10,"pixel glyph bitmap rendering");check(v.scheduledInvalidations>0&&v.nextInvalidation>=500,"clock redraw only scheduled from drawing");preview(v,args[0],"maopao-home.png");v.layout(0,0,352,416);preview(v,args[0],"maopao-home-scaled.png");
  });
  run("original home labels have offline destinations",()->{
   Sink sink=new Sink();MaopaoCommunityView v=fresh(sink);check(!v.back(),"view home back");
   Field labels=MaopaoCommunityView.class.getDeclaredField("HOME_LABELS");labels.setAccessible(true);String[] names=(String[])labels.get(null);check(Arrays.equals(names,new String[]{"我的应用","植物僵尸","跑跑卡丁","冒泡网游","QQ","游戏中心","冒泡书城","狩猎传说","斗地主"}),"nine original home labels retained");
   for(int icon:new int[]{1,2,3,4,6,7,8}){reset(v);home(v,icon);check(nav(v).page==8,"uninstalled original tile has honest offline page "+icon);if(icon==4)preview(v,args[0],"maopao-missing-qq.png");int count=sink.calls.size();key(v,KeyEvent.KEYCODE_5);check(sink.calls.size()==count+1&&sink.calls.get(count).equals("import"),"offline page imports real package");}
   reset(v);home(v,0);check(nav(v).page==MaopaoCommunityPolicy.INSTALLED,"application box opens installed list");reset(v);home(v,5);check(nav(v).page==MaopaoCommunityPolicy.CENTER,"gamepad opens center");
  });
  run("empty center tabs and installed list import real packages",()->{
   Sink sink=new Sink();MaopaoCommunityView v=fresh(sink);home(v,0);check(((Object[])field(v,"visible")).length==0,"empty host has no invented entries");preview(v,args[0],"maopao-list-empty.png");key(v,KeyEvent.KEYCODE_SOFT_LEFT);check(sink.calls.equals(Arrays.asList("import")),"empty installed imports");
   for(int tab:new int[]{0,1,3}){reset(v);home(v,5);touch(v,30+60*tab,44);check(nav(v).tab==tab,"tab touch");int count=sink.calls.size();key(v,KeyEvent.KEYCODE_5);check(sink.calls.size()==count+1&&sink.calls.get(count).equals("import"),"empty tab imports "+tab);}
   reset(v);home(v,5);touch(v,150,44);check(nav(v).tab==2,"category tab");preview(v,args[0],"maopao-categories.png");
  });
  run("home left softkey opens real six action menu",()->{
   Sink sink=new Sink();MaopaoCommunityView v=fresh(sink);key(v,KeyEvent.KEYCODE_SOFT_LEFT);check(nav(v).page==9,"home left opens menu");key(v,KeyEvent.KEYCODE_5);check(sink.calls.equals(Arrays.asList("import")),"menu import action");
   reset(v);key(v,KeyEvent.KEYCODE_SOFT_LEFT);key(v,KeyEvent.KEYCODE_8);key(v,KeyEvent.KEYCODE_5);check(nav(v).page==MaopaoCommunityPolicy.INSTALLED,"menu installed action");
   reset(v);key(v,KeyEvent.KEYCODE_SOFT_LEFT);for(int i=0;i<2;i++)key(v,KeyEvent.KEYCODE_8);key(v,KeyEvent.KEYCODE_5);check(nav(v).page==MaopaoCommunityPolicy.CENTER,"menu center action");
   reset(v);key(v,KeyEvent.KEYCODE_SOFT_LEFT);for(int i=0;i<3;i++)key(v,KeyEvent.KEYCODE_8);key(v,KeyEvent.KEYCODE_5);check(nav(v).page==MaopaoCommunityPolicy.DOWNLOADS,"menu download action");Canvas emptyDownloads=draw(v);for(String icon:Arrays.asList("row-active","plus","minus"))check(emptyDownloads.bitmaps.contains("maopao/"+icon+".png"),"original download artwork "+icon);v.setEntries(sampleEntries(8));Canvas installedDownloads=draw(v);check(Arrays.equals(emptyDownloads.image.getRGB(0,150,240,27,null,0,240),installedDownloads.image.getRGB(0,150,240,27,null,0,240)),"installed catalogue does not invent downloaded count");preview(v,args[0],"maopao-downloads.png");int count=sink.calls.size();touch(v,120,240);check(sink.calls.size()==count+1&&sink.calls.get(count).equals("import"),"download page import");
   reset(v);key(v,KeyEvent.KEYCODE_SOFT_LEFT);for(int i=0;i<4;i++)key(v,KeyEvent.KEYCODE_8);key(v,KeyEvent.KEYCODE_5);check(sink.calls.contains("graphics"),"menu graphics settings callback");
   reset(v);key(v,KeyEvent.KEYCODE_SOFT_LEFT);for(int i=0;i<5;i++)key(v,KeyEvent.KEYCODE_8);key(v,KeyEvent.KEYCODE_5);check(sink.calls.contains("help"),"scrolled menu host help action");
  });
  run("menu graphics visible scroll windows touch and refresh preserve selection",()->{
   Sink sink=new Sink();MaopaoCommunityView v=fresh(sink);key(v,KeyEvent.KEYCODE_SOFT_LEFT);
   Field font=MaopaoCommunityView.class.getDeclaredField("font");font.setAccessible(true);Object pixelFont=font.get(v);font.set(v,null);
   Canvas initial=draw(v);check(initial.texts.contains("滤镜与分辨率")&&!initial.texts.contains("使用帮助"),"graphics visible in bounded initial five-row window");check(initial.bitmapBounds.contains("maopao/scroll-down.png:149.0,277.0,157.0,287.0"),"popup down arrow indicates hidden help");
   font.set(v,pixelFont);preview(v,args[0],"maopao-menu-graphics.png");font.set(v,null);key(v,KeyEvent.KEYCODE_DPAD_UP);check(nav(v).row==5&&nav(v).firstRow==1,"up wraps to sixth row and reveals it");
   Canvas scrolled=draw(v);check(scrolled.texts.contains("使用帮助")&&scrolled.texts.contains("滤镜与分辨率")&&!scrolled.texts.contains("导入安装包"),"scrolled window renders actual visible labels only");check(scrolled.bitmapBounds.contains("maopao/scroll-up.png:149.0,135.0,157.0,145.0"),"popup up arrow indicates earlier row");
   v.setEntries(Collections.emptyList());check(nav(v).row==5&&nav(v).firstRow==1,"empty catalogue refresh preserves menu selection");v.setEntries(sampleEntries(12));check(nav(v).row==5&&nav(v).firstRow==1,"large catalogue refresh preserves menu selection");
   font.set(v,pixelFont);preview(v,args[0],"maopao-menu-scrolled.png");touch(v,70,273);check(sink.calls.equals(Arrays.asList("help")),"sixth row touch calls help not graphics");
   v.layout(0,0,352,416);touch(v,153,140);check(nav(v).row==0&&nav(v).firstRow==0&&sink.calls.size()==1,"scaled up-arrow scroll does not activate row");touch(v,153,282);check(nav(v).row==5&&nav(v).firstRow==1&&sink.calls.size()==1,"scaled down-arrow reveals sixth row without activating");
   touch(v,70,242);check(sink.calls.equals(Arrays.asList("help","graphics")),"scaled scrolled graphics row maps to actual index");touch(v,225,307);check(nav(v).page==MaopaoCommunityPolicy.HOME,"footer returns home from menu");key(v,KeyEvent.KEYCODE_SOFT_LEFT);check(nav(v).row==0&&nav(v).firstRow==0,"reopened menu resets viewport");
   float x=70*v.getWidth()/240f,y=273*v.getHeight()/320f;v.onTouchEvent(new MotionEvent(0,x,y));key(v,KeyEvent.KEYCODE_DPAD_UP);v.onTouchEvent(new MotionEvent(1,x,y));check(sink.calls.size()==2,"scroll during pressed row cannot activate a different item");
   check(!v.onTouchEvent(new MotionEvent(0,200*v.getWidth()/240f,200*v.getHeight()/320f)),"menu overlay does not click through to home tiles");
  });
  run("graphics menu accepts handset confirmations and deduplicates held keys",()->{
   for(int confirm:new int[]{KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_NUMPAD_ENTER,KeyEvent.KEYCODE_5,KeyEvent.KEYCODE_SOFT_LEFT}){
    Sink sink=new Sink();MaopaoCommunityView v=fresh(sink);key(v,KeyEvent.KEYCODE_SOFT_LEFT);for(int i=0;i<4;i++)key(v,KeyEvent.KEYCODE_DPAD_DOWN);check(nav(v).row==4&&nav(v).firstRow==0,"graphics initially reachable with handset down");
    check(v.keyDown(confirm)&&v.keyDown(confirm),"held confirmation consumed");check(sink.calls.equals(Arrays.asList("graphics")),"one graphics callback for held confirm "+confirm);check(v.keyUp(confirm),"confirm release handled");
    key(v,KeyEvent.KEYCODE_8);check(nav(v).row==5&&nav(v).firstRow==1,"numeric down reveals sixth row");key(v,KeyEvent.KEYCODE_2);check(nav(v).row==4&&nav(v).firstRow==1,"numeric up retains scrolled graphics row");key(v,confirm);check(sink.calls.equals(Arrays.asList("graphics","graphics")),"fresh confirmation selects scrolled graphics row");
    check(v.keyDown(KeyEvent.KEYCODE_DPAD_DOWN)&&v.keyDown(KeyEvent.KEYCODE_DPAD_DOWN),"held down consumed");check(nav(v).row==5,"held down advances once");v.keyUp(KeyEvent.KEYCODE_DPAD_DOWN);key(v,KeyEvent.KEYCODE_DPAD_DOWN);check(nav(v).row==0&&nav(v).firstRow==0,"down wraps viewport to first row");
   }
  });
  run("real entries deduplicate and detail run delete keep stable ids",()->{
   Sink sink=new Sink();MaopaoCommunityView v=fresh(sink);v.setEntries(entries());home(v,0);check(((Object[])field(v,"visible")).length==2,"actual catalogue ignores duplicate and invalid IDs");preview(v,args[0],"maopao-list.png");
   touch(v,80,78);check(nav(v).page==MaopaoCommunityPolicy.DETAIL,"first compact row opens detail");key(v,KeyEvent.KEYCODE_5);check(sink.calls.contains("run:a"),"run actual stable ID");
   key(v,KeyEvent.KEYCODE_8);key(v,KeyEvent.KEYCODE_5);check(nav(v).page==MaopaoCommunityPolicy.REMOVE,"delete asks first");key(v,KeyEvent.KEYCODE_5);check(!sink.calls.contains("remove:a"),"deletion defaults cancel");
   key(v,KeyEvent.KEYCODE_5);key(v,KeyEvent.KEYCODE_4);key(v,KeyEvent.KEYCODE_5);check(sink.calls.contains("remove:a"),"confirmed delete passes stable ID");check(((MaopaoCommunityView.Entry)field(v,"detail")).id.equals("a"),"host owns deletion until refresh");
   v.setEntries(Arrays.asList(new MaopaoCommunityView.Entry("b","本地运行B","MRP",true,true)));check(nav(v).page==MaopaoCommunityPolicy.INSTALLED,"removed detail returns to parent");
  });
  run("matching installed home application opens actual detail",()->{
   Sink sink=new Sink();MaopaoCommunityView v=fresh(sink);Field labels=MaopaoCommunityView.class.getDeclaredField("HOME_LABELS");labels.setAccessible(true);String title=((String[])labels.get(null))[4];v.setEntries(Arrays.asList(new MaopaoCommunityView.Entry("qq-local",title,"真实本地 MRP",true,false)));home(v,4);check(nav(v).page==MaopaoCommunityPolicy.DETAIL,"matching original home label opens installed entry");key(v,KeyEvent.KEYCODE_5);check(sink.calls.equals(Arrays.asList("run:qq-local")),"home opens real host ID");
  });
  run("eight host supplied rows use original list artwork",()->{
   Sink sink=new Sink();MaopaoCommunityView v=fresh(sink);v.setEntries(sampleEntries(8));home(v,0);Canvas list=draw(v);check(((Object[])field(v,"visible")).length==8,"exactly eight host supplied entries");check(list.bitmaps.stream().filter(s->s.equals("maopao/list-package.png")).count()==8,"eight original row icons");check(list.bitmaps.contains("maopao/list-frame.png")&&list.bitmaps.contains("maopao/tab-active.png"),"original list and tab artwork");check(list.texts.isEmpty()&&list.glyphDraws>40,"list pixel text no fallback");preview(v,args[0],"maopao-list-eight.png");
  });
  run("compact list shows and selects eighth row and scrolls beyond",()->{
   Sink sink=new Sink();MaopaoCommunityView v=fresh(sink);List<MaopaoCommunityView.Entry> entries=new ArrayList<>();for(int i=0;i<12;i++)entries.add(new MaopaoCommunityView.Entry("id"+i,"本地应用"+i,"MRP"));v.setEntries(entries);home(v,0);touch(v,80,64+7*29+14);check(nav(v).page==MaopaoCommunityPolicy.DETAIL,"eighth compact row clickable");key(v,KeyEvent.KEYCODE_5);check(sink.calls.contains("run:id7"),"eighth stable ID");v.back();for(int i=0;i<4;i++)key(v,KeyEvent.KEYCODE_8);check(nav(v).row==11&&nav(v).firstRow>=4,"keyboard scroll exposes twelfth entry");key(v,KeyEvent.KEYCODE_5);key(v,KeyEvent.KEYCODE_5);check(sink.calls.contains("run:id11"),"scrolled stable ID");
  });
  run("scaled touch repeat back cancel and move-off preserve ownership",()->{
   Sink sink=new Sink();MaopaoCommunityView v=fresh(sink);v.layout(0,0,352,416);home(v,5);check(nav(v).page==MaopaoCommunityPolicy.CENTER,"scaled home hit");check(v.keyDown(KeyEvent.KEYCODE_SOFT_RIGHT),"back down");check(v.keyDown(KeyEvent.KEYCODE_SOFT_RIGHT),"held back consumed");check(nav(v).page==MaopaoCommunityPolicy.HOME&&!sink.calls.contains("exit"),"held back does not exit twice");v.keyUp(KeyEvent.KEYCODE_SOFT_RIGHT);
   float x=45*352/240f,y=74*416/320f;int count=sink.calls.size();v.onTouchEvent(new MotionEvent(0,x,y));v.onTouchEvent(new MotionEvent(3,x,y));check(nav(v).page==MaopaoCommunityPolicy.HOME&&sink.calls.size()==count,"cancel no activation");v.onTouchEvent(new MotionEvent(0,x,y));v.onTouchEvent(new MotionEvent(2,239*352/240f,10*416/320f));v.onTouchEvent(new MotionEvent(1,x,y));check(nav(v).page==MaopaoCommunityPolicy.HOME,"move-off no activation");check(!v.keyDown(9999),"unknown keys bubble");
   key(v,KeyEvent.KEYCODE_SOFT_RIGHT);check(sink.calls.equals(Arrays.asList("exit")),"fresh home back exits once");
  });
  System.out.println("Maopao UI: "+contracts+" production View contracts; "+checks+" checks passed; real assets/font rendered with AWT (not Android rendering)");
 }
}
'''


def main():
    output = Path(os.environ.get('MAOPAO_PREVIEW_DIR', '/tmp/nokia-maopao-ui-preview'))
    output.mkdir(parents=True, exist_ok=True)
    home = Path(os.environ.get('NOKIA_TEST_JAVA_HOME', os.environ.get('JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64')))
    javac = str(home / 'bin/javac') if (home / 'bin/javac').is_file() else shutil.which('javac')
    java = str(home / 'bin/java') if (home / 'bin/java').is_file() else shutil.which('java')
    assert javac and java, 'JDK required'
    print('Community View SHA256:', hashlib.sha256((SOURCES / 'MaopaoCommunityView.java').read_bytes()).hexdigest(), flush=True)
    with tempfile.TemporaryDirectory(prefix='maopao-ui-') as folder:
        temporary = Path(folder)
        for name, text in STUBS.items():
            path = temporary / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding='utf-8')
        harness = temporary / 'com/nokia/ultra/MaopaoUiHostTest.java'
        harness.parent.mkdir(parents=True, exist_ok=True)
        harness.write_text(HARNESS, encoding='utf-8')
        production = [SOURCES / name for name in ('MaopaoCommunityPolicy.java', 'MaopaoCommunityView.java')]
        subprocess.run([javac, '-encoding', 'UTF-8', '-d', str(temporary / 'classes'), *map(str, temporary.rglob('*.java')), *map(str, production)], check=True)
        subprocess.run([java, '-Djava.awt.headless=true', '-Dmaopao.assets=' + os.pathsep.join(map(str, ASSET_ROOTS)), '-cp', str(temporary / 'classes'), 'com.nokia.ultra.MaopaoUiHostTest', str(output)], check=True)
    print('Previews:', output)


if __name__ == '__main__':
    main()
