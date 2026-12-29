#!/usr/bin/env python3
"""Run handset geometry JUnit + actual production feedback drawing on a desktop pixel Canvas.

The Android graphics adapter uses Java2D paths and projective bitmap sampling; the renderer,
source photos, geometry and press/release curves are the production Java classes. No Gradle.
"""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile
import argparse

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--output', type=Path, help='Optional directory for actual renderer PNG evidence')
args = parser.parse_args()
# A full-image pixel comparison catches an asset crop/stretch even if model numbers agree.
subprocess.run([shutil.which('python3') or 'python3', str(ROOT / 'tools/generate-n82-body.py'), '--check'], check=True)
jdk = Path(os.environ.get('JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
javac = str(jdk / 'bin/javac') if (jdk / 'bin/javac').is_file() else shutil.which('javac')
java = str(jdk / 'bin/java') if (jdk / 'bin/java').is_file() else shutil.which('java')
if not javac or not java:
    raise SystemExit('A desktop JDK is required; set JAVA_HOME or add java/javac to PATH.')

sources = {
'android/graphics/Color.java': '''package android.graphics; public class Color {
 public static final int WHITE=-1,TRANSPARENT=0; public static int argb(int a,int r,int g,int b){return a<<24|r<<16|g<<8|b;}}''',
'android/graphics/Rect.java': '''package android.graphics; public class Rect {
 public int left,top,right,bottom;public Rect(int a,int b,int c,int d){left=a;top=b;right=c;bottom=d;}}''',
'android/graphics/RectF.java': '''package android.graphics; public class RectF {
 public float left,top,right,bottom;public RectF(float a,float b,float c,float d){left=a;top=b;right=c;bottom=d;}
 public RectF(RectF r){this(r.left,r.top,r.right,r.bottom);} public float width(){return right-left;}
 public float height(){return bottom-top;}public float centerX(){return(left+right)/2;}public float centerY(){return(top+bottom)/2;}
 public void inset(float x,float y){left+=x;right-=x;top+=y;bottom-=y;}public void offset(float x,float y){left+=x;right+=x;top+=y;bottom+=y;}}''',
'android/graphics/Shader.java': '''package android.graphics;public class Shader {public enum TileMode{CLAMP}
 public int sample(double x,double y){return 0;}}''',
'android/graphics/LinearGradient.java': '''package android.graphics;public class LinearGradient extends Shader {
 final float x0,y0,x1,y1;final int a,b;public LinearGradient(float x0,float y0,float x1,float y1,int a,int b,TileMode mode){
 this.x0=x0;this.y0=y0;this.x1=x1;this.y1=y1;this.a=a;this.b=b;}
 public int sample(double x,double y){double dx=x1-x0,dy=y1-y0,t=Math.max(0,Math.min(1,((x-x0)*dx+(y-y0)*dy)/(dx*dx+dy*dy)));
 int c=0;for(int shift=0;shift<=24;shift+=8)c|=((int)Math.round(((a>>>shift)&255)*(1-t)+((b>>>shift)&255)*t))<<shift;return c;}}''',
'android/graphics/Paint.java': '''package android.graphics;public class Paint {
 public static final int ANTI_ALIAS_FLAG=1,FILTER_BITMAP_FLAG=2;public int color=-1;public Shader shader;
 public enum Style {FILL,STROKE} Style style=Style.FILL;float stroke=1;
 public void setAlpha(int a){color=(color&0xffffff)|(a<<24);}public void setStyle(Style s){style=s;}
 public void setStrokeWidth(float w){stroke=w;}
 public Paint(int flags){}public void setColor(int c){color=c;}public void setShader(Shader s){shader=s;}}''',
'android/graphics/Path.java': '''package android.graphics;public class Path {
 public enum Direction{CW}final java.awt.geom.Path2D.Double path=new java.awt.geom.Path2D.Double();
 public Path(){} public Path(Path p){path.append(p.path,false);}
 public enum FillType{EVEN_ODD} public void setFillType(FillType t){path.setWindingRule(java.awt.geom.Path2D.WIND_EVEN_ODD);}
 public void addPath(Path p){path.append(p.path,false);}
 public void addRect(float l,float t,float r,float b,Direction d){path.append(new java.awt.geom.Rectangle2D.Float(l,t,r-l,b-t),false);}
 public void transform(Matrix matrix){double[] m=matrix.m;path.transform(new java.awt.geom.AffineTransform(m[0],m[3],m[1],m[4],m[2],m[5]));}
 public void moveTo(float x,float y){path.moveTo(x,y);}public void lineTo(float x,float y){path.lineTo(x,y);}public void close(){path.closePath();}
 public void addOval(RectF r,Direction d){path.append(new java.awt.geom.Ellipse2D.Double(r.left,r.top,r.width(),r.height()),false);}
 public void addRoundRect(RectF r,float rx,float ry,Direction d){path.append(new java.awt.geom.RoundRectangle2D.Double(r.left,r.top,r.width(),r.height(),rx*2,ry*2),false);}}''',
'android/graphics/Bitmap.java': '''package android.graphics;public class Bitmap {
 public int getWidth(){return pixels.getWidth();}public int getHeight(){return pixels.getHeight();}
 public final java.awt.image.BufferedImage pixels;public Bitmap(java.awt.image.BufferedImage p){
 if(p.getType()==java.awt.image.BufferedImage.TYPE_INT_ARGB){pixels=p;return;}
 pixels=new java.awt.image.BufferedImage(p.getWidth(),p.getHeight(),java.awt.image.BufferedImage.TYPE_INT_ARGB);
 p.getRGB(0,0,p.getWidth(),p.getHeight(),((java.awt.image.DataBufferInt)pixels.getRaster().getDataBuffer()).getData(),0,p.getWidth());}}''',
'android/graphics/Matrix.java': '''package android.graphics;public class Matrix {
 public double[] m={1,0,0,0,1,0,0,0,1};
 public enum ScaleToFit{FILL}public void setRectToRect(RectF a,RectF b,ScaleToFit mode){
 double sx=b.width()/a.width(),sy=b.height()/a.height();m=new double[]{sx,0,b.left-sx*a.left,0,sy,b.top-sy*a.top,0,0,1};}
 public boolean setPolyToPoly(float[] s,int si,float[] d,int di,int count){
 if(count!=4)throw new AssertionError("Four-corner production mapping required");double[][] a=new double[8][9];
 for(int i=0;i<4;i++){double x=s[si+2*i],y=s[si+2*i+1],u=d[di+2*i],v=d[di+2*i+1];
 a[2*i]=new double[]{x,y,1,0,0,0,-u*x,-u*y,u};a[2*i+1]=new double[]{0,0,0,x,y,1,-v*x,-v*y,v};}
 for(int c=0;c<8;c++){int pivot=c;for(int r=c+1;r<8;r++)if(Math.abs(a[r][c])>Math.abs(a[pivot][c]))pivot=r;
 double[] swap=a[c];a[c]=a[pivot];a[pivot]=swap;if(Math.abs(a[c][c])<1e-12)return false;
 double div=a[c][c];for(int k=c;k<=8;k++)a[c][k]/=div;
 for(int r=0;r<8;r++)if(r!=c){double f=a[r][c];for(int k=c;k<=8;k++)a[r][k]-=f*a[c][k];}}
 for(int i=0;i<8;i++)m[i]=a[i][8];m[8]=1;return true;}
 public Matrix copy(){Matrix n=new Matrix();n.m=m.clone();return n;}
 public double[] map(double x,double y){double z=m[6]*x+m[7]*y+m[8];return new double[]{(m[0]*x+m[1]*y+m[2])/z,(m[3]*x+m[4]*y+m[5])/z};}
 public Matrix inverse(){Matrix n=new Matrix();double a=m[0],b=m[1],c=m[2],d=m[3],e=m[4],f=m[5],g=m[6],h=m[7],i=m[8];
 n.m=new double[]{e*i-f*h,c*h-b*i,b*f-c*e,f*g-d*i,a*i-c*g,c*d-a*f,d*h-e*g,b*g-a*h,a*e-b*d};
 double det=a*n.m[0]+b*n.m[3]+c*n.m[6];for(int k=0;k<9;k++)n.m[k]/=det;return n;}
 public void concat(Matrix r){double[] n=new double[9];for(int y=0;y<3;y++)for(int x=0;x<3;x++)for(int k=0;k<3;k++)n[y*3+x]+=m[y*3+k]*r.m[k*3+x];m=n;}}
''',
'android/graphics/Canvas.java': '''package android.graphics;
import java.awt.geom.*;import java.awt.image.BufferedImage;import java.util.*;
public class Canvas {
 public final BufferedImage image;Matrix matrix=new Matrix();Area clip;final List<State> stack=new ArrayList<>();
 record State(Matrix m,Area clip){} public int bitmapDraws,pathDraws;
 public Canvas(BufferedImage base){image=new BufferedImage(base.getWidth(),base.getHeight(),BufferedImage.TYPE_INT_ARGB);
 image.getRaster().setRect(base.getRaster());
 clip=new Area(new Rectangle2D.Double(0,0,image.getWidth(),image.getHeight()));}
 public int save(){int n=stack.size();stack.add(new State(matrix.copy(),new Area(clip)));return n;}
 public void restoreToCount(int n){State s=stack.get(n);matrix=s.m;clip=s.clip;while(stack.size()>n)stack.remove(stack.size()-1);}
 public boolean balanced(){return stack.isEmpty();}public void concat(Matrix r){matrix.concat(r);}
 private Area transformed(java.awt.Shape shape){PathIterator it=shape.getPathIterator(null,.2);Path2D.Double p=new Path2D.Double(it.getWindingRule());double[] v=new double[6];
 while(!it.isDone()){int type=it.currentSegment(v);double[] point=matrix.map(v[0],v[1]);if(type==PathIterator.SEG_MOVETO)p.moveTo(point[0],point[1]);
 else if(type==PathIterator.SEG_LINETO)p.lineTo(point[0],point[1]);else if(type==PathIterator.SEG_CLOSE)p.closePath();else throw new AssertionError("unflattened curve");it.next();}return new Area(p);}
 public void clipPath(Path p){clip.intersect(transformed(p.path));}
 private void blend(int x,int y,int src){int alpha=src>>>24;if(alpha==0)return;int dst=image.getRGB(x,y),out=0xff000000;
 for(int shift=0;shift<=16;shift+=8)out|=((((src>>>shift)&255)*alpha+((dst>>>shift)&255)*(255-alpha)+127)/255)<<shift;
 image.setRGB(x,y,out);}
 public void drawPath(Path p,Paint paint){pathDraws++;Area region=transformed(paint.style==Paint.Style.STROKE?new java.awt.BasicStroke(paint.stroke).createStrokedShape(p.path):p.path);region.intersect(clip);java.awt.Rectangle b=region.getBounds();Matrix inv=matrix.inverse();
 for(int y=Math.max(0,b.y);y<Math.min(image.getHeight(),b.y+b.height);y++)for(int x=Math.max(0,b.x);x<Math.min(image.getWidth(),b.x+b.width);x++)if(region.contains(x+.5,y+.5)){
 double[] local=inv.map(x+.5,y+.5);blend(x,y,paint.shader==null?paint.color:paint.shader.sample(local[0],local[1]));}}
 public void drawBitmap(Bitmap bitmap,Rect source,Rect target,Paint paint){drawBitmap(bitmap,source,new RectF(target.left,target.top,target.right,target.bottom),paint);}
 public void drawBitmap(Bitmap bitmap,Rect source,RectF target,Paint paint){bitmapDraws++;java.awt.Rectangle b=clip.getBounds();Matrix inv=matrix.inverse();
 int sl=source==null?0:source.left,st=source==null?0:source.top,sr=source==null?bitmap.pixels.getWidth():source.right,sb=source==null?bitmap.pixels.getHeight():source.bottom;
 for(int y=Math.max(0,b.y);y<Math.min(image.getHeight(),b.y+b.height);y++)for(int x=Math.max(0,b.x);x<Math.min(image.getWidth(),b.x+b.width);x++)if(clip.contains(x+.5,y+.5)){
 double[] local=inv.map(x+.5,y+.5);if(local[0]<target.left||local[0]>=target.right||local[1]<target.top||local[1]>=target.bottom)continue;
 int sx=(int)(sl+(local[0]-target.left)*(sr-sl)/target.width()),sy=(int)(st+(local[1]-target.top)*(sb-st)/target.height());
 if(sx>=0&&sy>=0&&sx<bitmap.pixels.getWidth()&&sy<bitmap.pixels.getHeight())blend(x,y,bitmap.pixels.getRGB(sx,sy));}}
}
''',
'com/nokia/ultra/HandsetSkinRendererHarness.java': '''package com.nokia.ultra;
import android.graphics.*;import java.awt.image.BufferedImage;import javax.imageio.ImageIO;import java.io.File;
public class HandsetSkinRendererHarness {
 static int checks,frames;static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
 static int changes(BufferedImage a,BufferedImage b,HandsetModel model,float[] bounds){int changed=0;
 int left=Math.max(0,(int)Math.floor(bounds[0])-1),right=Math.min(a.getWidth(),(int)Math.ceil(bounds[2])+1);
 int top=Math.max(0,(int)Math.floor(bounds[1])-1),bottom=Math.min(a.getHeight(),(int)Math.ceil(bounds[3])+1);
 int[] original=((java.awt.image.DataBufferInt)a.getRaster().getDataBuffer()).getData();
 int[] rendered=((java.awt.image.DataBufferInt)b.getRaster().getDataBuffer()).getData();
 for(int y=top;y<bottom;y++)for(int x=left;x<right;x++){int i=y*a.getWidth()+x;if(original[i]!=rendered[i]){
 changed++;if(x>=model.lcdLeft&&x<=model.lcdLeft+model.lcdWidth&&y>=model.lcdTop&&y<=model.lcdTop+model.lcdHeight)throw new AssertionError("feedback modified LCD");}}
 return changed;}
 static Canvas draw(HandsetSkinRenderer renderer,Bitmap image,HandsetModel model,String key,float x,float y,float amount){
 Canvas canvas=new Canvas(image.pixels);renderer.drawFeedback(canvas,image,model,key,x,y,amount);check(canvas.balanced(),"canvas state restored");frames++;return canvas;}
 static void checkRocker(HandsetSkinRenderer renderer, HandsetModel model, float x, float y){
   BufferedImage gray=new BufferedImage(model.width,model.height,BufferedImage.TYPE_INT_ARGB);
   java.awt.Graphics2D g=gray.createGraphics();g.setColor(new java.awt.Color(128,128,128));g.fillRect(0,0,model.width,model.height);g.dispose();
   Bitmap source=new Bitmap(gray);float[] bounds=model.feedbackBounds("UP",x,y);
   int cx=(int)((bounds[0]+bounds[2])/2),cy=(int)((bounds[1]+bounds[3])/2);
   for(String direction:new String[]{"UP","DOWN","LEFT","RIGHT","UP+LEFT","UP+RIGHT","DOWN+LEFT","DOWN+RIGHT"}){
     Canvas frame=draw(renderer,source,model,direction,x,y,1);
     for(int[] axis:new int[][]{{0,-1},{0,1},{1,0},{-1,0}}){
       int px=cx+Math.round(axis[0]*(bounds[2]-bounds[0])*.38f),py=cy+Math.round(axis[1]*(bounds[3]-bounds[1])*.38f);
       int depth=axis[0]*HandsetPressMotion.axisX(direction)+axis[1]*HandsetPressMotion.axisY(direction);
       int luma=frame.image.getRGB(px,py)&255;
       if(depth!=0)check(depth>0?luma<110:luma>136,model.id+" "+direction+" rocker shading at "+px+","+py+" value="+luma);
     }
     if(model.hasRockerCenter(x,y)){
       check(frame.image.getRGB(cx,cy)==gray.getRGB(cx,cy),model.id+" independent center");
       renderer.drawFeedback(frame,source,model,"OK",cx,cy,1);
       Canvas reversed=draw(renderer,source,model,"OK",cx,cy,1);
       renderer.drawFeedback(reversed,source,model,direction,x,y,1);
       for(int py=(int)bounds[1];py<bounds[3];py++)for(int px=(int)bounds[0];px<bounds[2];px++)
         if(frame.image.getRGB(px,py)!=reversed.image.getRGB(px,py))throw new AssertionError(model.id+" rocker overlaps OK at "+px+","+py);
     }
   }
 }
 static void checkCap(HandsetSkinRenderer renderer,Bitmap image,HandsetModel model,Canvas collage,float x,float y){
   String key=model.keyAt(x,y);float[] bounds=model.feedbackBounds(key,x,y);
   check(!key.isEmpty(),model.id+" button at "+x+","+y);
   for(float amount:new float[]{HandsetPressMotion.pressAmount(35),1,HandsetPressMotion.releaseAmount(105),HandsetPressMotion.releaseAmount(210)}){
     Canvas frame=draw(renderer,image,model,key,x,y,amount);
     check((changes(image.pixels,frame.image,model,bounds)>0)==(amount>0),model.id+" feedback "+key+" at "+x+","+y);
     if(model.isN88()&&!model.wholePadFeedback(key)){
       for(int py=(int)bounds[1];py<bounds[3];py++)for(int px=(int)bounds[0];px<bounds[2];px++)
         if(frame.image.getRGB(px,py)!=image.pixels.getRGB(px,py))check(key.equals(model.keyAt(px+.5f,py+.5f)),"N88 clip "+key+" at "+px+","+py);
     }
   }
   if(!model.wholePadFeedback(key))renderer.drawFeedback(collage,image,model,key,x,y,1);
 }
 public static void main(String[] args)throws Exception{
 HandsetSkinRenderer renderer=new HandsetSkinRenderer();File assets=new File(args[0]);File output=args.length>2?new File(args[2]):null;if(output!=null)output.mkdirs();
 for(boolean v5:new boolean[]{true,false})for(HandsetModel model:HandsetModel.forEdition(v5)){
 if(model.isFrameless())continue;
 System.out.println("Checking "+model.label);
 Bitmap image=new Bitmap(ImageIO.read(new File(assets,model.assetName)));Canvas collage=new Canvas(image.pixels);
 String[] keys={"UP","RIGHT","DOWN","LEFT","OK","SOFT_LEFT","SOFT_RIGHT","MENU","CLEAR","CALL","POWER","1","2","3","4","5","6","7","8","9","*","0","#"};
 if(model.wholePadFeedback("UP"))checkRocker(renderer,model,0,0);
 if(model==HandsetModel.ULTRA)keys[9]="END";
 if(model==HandsetModel.N79)checkCap(renderer,image,model,collage,74,1300);
 if(model==HandsetModel.N5730)for(int y:new int[]{470,765,1065})checkCap(renderer,image,model,collage,40,y);
 if(model.isQd())checkCap(renderer,image,model,collage,310,540);
 if(model.isE71())keys=("UP RIGHT DOWN LEFT OK SOFT_LEFT SOFT_RIGHT MENU CLEAR CALL END HOME CONTACTS MESSAGES "+
     "Q W E R T Z U I O P A S D F G H J K L Y X C V B N M ; : ENTER FN SHIFT AT SPACE & ! CTRL 1 2 3 * 4 5 6 # 7 8 9 0 + -").split(" ");
 if(model.isNokia700()){
   keys=new String[0];
   int[][] points=model==HandsetModel.N97?new int[][]{{151,1785},{350,1786},{550,1786},{350,1710}}:
       new int[][]{{250,1550},{425,1550},{595,1550},{250,1610},{420,1620},{600,1610},{745,130}};
   for(int[] pt:points)checkCap(renderer,image,model,collage,pt[0],pt[1]);
 }
 if(model.isN88()){
 keys[10]="END";
 checkRocker(renderer,model,451,1331);
 for(int[] pt:new int[][]{{660,1276},{772,1279},{661,1380},{772,1380},{450,1245},{450,1410},{355,1330},{540,1330},
     {370,1250},{530,1250},{370,1410},{530,1410},{35,995},{852,435},{852,750},
     {150,1280},{236,1280},{150,1362},{236,1362}})checkCap(renderer,image,model,collage,pt[0],pt[1]);
 if(output!=null){int index=0;
   for(String direction:new String[]{"UP","UP+LEFT","LEFT","DOWN+LEFT","DOWN","DOWN+RIGHT","RIGHT","UP+RIGHT"}){
     for(int time=0;time<600;time+=50){
       float amount=time<350?HandsetPressMotion.pressAmount(time):HandsetPressMotion.releaseAmount(time-350);
       Canvas frame=draw(renderer,image,model,direction,0,0,amount);
       renderer.drawFeedback(frame,image,model,direction,451,1331,amount);
       ImageIO.write(frame.image.getSubimage(60,1205,540,250),"png",new File(output,String.format("n88-frame-%03d.png",index++)));
     }
   }
 }
 }
 for(String key:keys){if(model.isQd()&&key.equals("OK"))continue;float[] local=model.keyBounds(key,0,0);float x=(local[0]+local[2])/2,y=(local[1]+local[3])/2;float[] bounds=model.feedbackBounds(key,x,y);
 Canvas press=draw(renderer,image,model,key,x,y,HandsetPressMotion.pressAmount(35));
 Canvas held=draw(renderer,image,model,key,x,y,HandsetPressMotion.pressAmount(2000));
 Canvas release=draw(renderer,image,model,key,x,y,HandsetPressMotion.releaseAmount(105));
 Canvas rest=draw(renderer,image,model,key,x,y,HandsetPressMotion.releaseAmount(210));
 check(changes(image.pixels,press.image,model,bounds)>0,model.id+" "+key+" press changes photo");
 check(changes(image.pixels,held.image,model,bounds)>0,model.id+" "+key+" hold remains depressed");
 check(changes(image.pixels,release.image,model,bounds)>0,model.id+" "+key+" release animates");
 check(changes(image.pixels,rest.image,model,bounds)==0,model.id+" "+key+" returns exactly to photo");
 check(held.bitmapDraws==1&&rest.bitmapDraws==0,"production bitmap path drawn only while active");
 if(!model.wholePadFeedback(key))renderer.drawFeedback(collage,image,model,key,x,y,1);
 }
 if(model==HandsetModel.N82){
 check(model.keyAt(541,1159).equals("MEDIA"),"source-photo media location hit");
 for(long elapsed:new long[]{35,2000,2105,2210}){
 float strength=elapsed<2001?HandsetPressMotion.pressAmount(elapsed):HandsetPressMotion.releaseAmount(elapsed-2000);
 Canvas media=draw(renderer,image,model,"MEDIA",541,1159,strength);
 check((changes(image.pixels,media.image,model,model.feedbackBounds("MEDIA",541,1159))>0)==(strength>0),"N82 multimedia press/hold/release/rest");}
 renderer.drawFeedback(collage,image,model,"MEDIA",541,1159,1);
 }
 // Render the second physical OK location and prove polygon clipping preserves empty corners.
 if(model.isQd()){
 Canvas center=draw(renderer,image,model,"OK",321,365,1);
 check(changes(image.pixels,center.image,model,model.feedbackBounds("OK",321,365))==0,"QD rocker recess has no center-confirm animation");
 Canvas second=draw(renderer,image,model,"OK",451,523,1);float[] secondBounds=model.feedbackBounds("OK",451,523);
 check(changes(image.pixels,second.image,model,secondBounds)>0,"QD separate confirm animates");
 check(second.image.getRGB(407,477)==image.pixels.getRGB(407,477),"polygon excludes bounding-box corner");
 renderer.drawFeedback(collage,image,model,"OK",451,523,1);
 Canvas one=draw(renderer,image,model,"1",1245,308,1);
 check(one.image.getRGB(1202,248)==image.pixels.getRGB(1202,248),"slanted digit clip leaves blank corner unchanged");
 Canvas edit=draw(renderer,image,model,"EDIT",1255,214,1);
 check(changes(image.pixels,edit.image,model,model.feedbackBounds("EDIT",1255,214))>0,"QD pencil animates");
 renderer.drawFeedback(collage,image,model,"EDIT",1255,214,1);
 }
 for(String invalid:new String[]{"",null,"missing"}){
 Canvas ignored=draw(renderer,image,model,invalid,0,0,1);check(ignored.bitmapDraws==0&&ignored.pathDraws==0,"unknown keys draw nothing");}
 if(output!=null){ImageIO.write(collage.image,"png",new File(output,model.id+"-held.png"));
 if(model.wholePadFeedback("UP"))for(String direction:new String[]{"UP","RIGHT","DOWN","LEFT"}){Canvas rocker=draw(renderer,image,model,direction,0,0,1);ImageIO.write(rocker.image,"png",new File(output,model.id+"-"+direction.toLowerCase()+".png"));}}
 }
 HandsetModel ultra=HandsetModel.ULTRA;
 Bitmap ultraImage=new Bitmap(ImageIO.read(new File(args[1])));Canvas ultraCollage=new Canvas(ultraImage.pixels);
 String[] caps={"MENU","CAMERA","PROFILE","MEDIA"};float[] capX={602,678,750,678},capY={1189,1113,1189,1262};
 for(int i=0;i<caps.length;i++){
 String key=caps[i];float x=capX[i],y=capY[i];float[] bounds=ultra.feedbackBounds(key,x,y);
 check(ultra.keyAt(x,y).equals(key),"ULTRA source-photo round-key location "+key);
 float rx=(bounds[2]-bounds[0])/2,ry=(bounds[3]-bounds[1])/2,cx=(bounds[0]+bounds[2])/2,cy=(bounds[1]+bounds[3])/2;
 for(long elapsed:new long[]{0,35,75,2000,2105,2210}){
 float strength=elapsed<=2000?HandsetPressMotion.pressAmount(elapsed):HandsetPressMotion.releaseAmount(elapsed-2000);
 Canvas cap=draw(renderer,ultraImage,ultra,key,x,y,strength);
 check((changes(ultraImage.pixels,cap.image,ultra,bounds)>0)==(strength>0),"ULTRA "+key+" press/hold/release/rest");
 for(int py=(int)bounds[1]-1;py<=bounds[3]+1;py++)for(int px=(int)bounds[0]-1;px<=bounds[2]+1;px++){
 double dx=(px+.5-cx)/rx,dy=(py+.5-cy)/ry;
 if(dx*dx+dy*dy>1.01)check(cap.image.getRGB(px,py)==ultraImage.pixels.getRGB(px,py),"ULTRA round cap preserves surrounding shell "+key);}
 if(output!=null&&key.equals("CAMERA"))ImageIO.write(cap.image,"png",new File(output,"ultra-camera-"+elapsed+".png"));
 }
 // A contrasting shell catches rectangular crop corners leaking into the depressed circular cap.
 BufferedImage mask=new BufferedImage(ultra.width,ultra.height,BufferedImage.TYPE_INT_ARGB);
 for(int py=(int)bounds[1]-1;py<=bounds[3]+1;py++)for(int px=(int)bounds[0]-1;px<=bounds[2]+1;px++){
 double dx=(px+.5-cx)/(rx+1),dy=(py+.5-cy)/(ry+1);mask.setRGB(px,py,dx*dx+dy*dy<=1?0xff00ff00:0xffff00ff);}
 Canvas isolated=draw(renderer,new Bitmap(mask),ultra,key,x,y,1);
 for(int py=(int)bounds[1];py<bounds[3];py++)for(int px=(int)bounds[0];px<bounds[2];px++){
 double dx=(px+.5-cx)/rx,dy=(py+.5-cy)/ry;int rgb=isolated.image.getRGB(px,py);
 if(dx*dx+dy*dy<.90)check(!(((rgb>>16)&255)>((rgb>>8)&255)*2+40&&(rgb&255)>((rgb>>8)&255)*2+40),"ULTRA must not import shell pixels "+key+" at "+px+","+py+" rgb="+Integer.toHexString(rgb));}
 renderer.drawFeedback(ultraCollage,ultraImage,ultra,key,x,y,1);
 }
 if(output!=null)ImageIO.write(ultraCollage.image,"png",new File(output,"ultra-four-caps-held.png"));
 System.out.println("Handset production renderer: "+checks+" checks, "+frames+" real-class frames; press/hold/release/rest, ULTRA round caps, LCD isolation, polygon clip, eight rocker directions and Canvas state passed.");
 }
}
''',
}

for name in ['KeyMap', 'EightWayDirectionPolicy', 'HandsetModel', 'HandsetPressMotion', 'HandsetSkinRenderer']:
    sources[f'com/nokia/ultra/{name}.java'] = (ROOT / f'app/src/main/java/com/nokia/ultra/{name}.java').read_text()
with tempfile.TemporaryDirectory(prefix='handset-skins-') as temporary:
    directory = Path(temporary)
    for relative, content in sources.items():
        path = directory / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)
    classes = directory / 'classes'
    subprocess.run([javac, '-encoding', 'UTF-8', '-d', str(classes),
                    *map(str, directory.rglob('*.java'))], check=True)
    assets = directory / 'images'
    assets.mkdir()
    for flavor in ['main', 'standard', 'v5']:
        for image in (ROOT / f'app/src/{flavor}/assets/images').glob('*body*'):
            if image.name in ('nokia-ultra-body.webp', 'nokia-n97-body.webp', 'vertu-700-body-source.webp'):
                subprocess.run(['ffmpeg', '-v', 'error', '-nostdin', '-i', str(image),
                                '-frames:v', '1', '-f', 'image2', '-c:v', 'png', str(assets / image.name)], check=True)
            elif image.suffix == '.png' and not (assets / image.name).exists():
                (assets / image.name).symlink_to(image)
    subprocess.run([java, '-Xmx512m', '-Djava.awt.headless=true', '-cp', str(classes),
                    'com.nokia.ultra.HandsetSkinRendererHarness', str(assets),
                    str(assets / 'nokia-ultra-body.webp'), *([str(args.output.resolve())] if args.output else [])], check=True)
    cache = Path('/root/.gradle/caches/modules-2/files-2.1')
    jars = list(cache.glob('junit/junit/4.13.2/*/*.jar')) + list(cache.glob('org.hamcrest/hamcrest-core/1.3/*/*.jar'))
    if not jars:
        raise SystemExit('Rendering passed; cached JUnit 4.13.2 is required for geometry suite.')
    classpath = os.pathsep.join([str(classes), *map(str, jars)])
    tests = ['HandsetModelTest', 'PhotoHandsetModelTest', 'HandsetPressMotionTest']
    subprocess.run([javac, '-encoding', 'UTF-8', '-cp', classpath, '-d', str(classes),
                    *[str(ROOT / f'app/src/test/java/com/nokia/ultra/{name}.java') for name in tests]], check=True)
    subprocess.run([java, '-cp', classpath, 'org.junit.runner.JUnitCore',
                    *['com.nokia.ultra.' + name for name in tests]], check=True, cwd=ROOT)
