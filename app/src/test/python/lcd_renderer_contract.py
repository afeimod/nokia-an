#!/usr/bin/env python3
"""Runnable JVM resource/Canvas contract; needs a JDK, no Android device or Python packages.

python3 app/src/test/python/lcd_renderer_contract.py [--java-home /path/to/jdk]
The fake graphics classes test cache/lifecycle calls, not actual GPU pixels or SurfaceView composition.
"""
from pathlib import Path
import argparse
import os
import shutil
import subprocess
import tempfile


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--java-home', default=os.environ.get('JAVA_HOME'))
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[4]
    java = str(Path(args.java_home) / 'bin/java') if args.java_home else shutil.which('java')
    javac = str(Path(args.java_home) / 'bin/javac') if args.java_home else shutil.which('javac')
    if not java or not javac:
        parser.error('JDK required: set JAVA_HOME or pass --java-home')
    classes = {
        'Shader': '''public class Shader { public enum TileMode { REPEAT,CLAMP } public static int allocations; public Shader(){allocations++;} }''',
        'ColorFilter': '''public class ColorFilter { public static int allocations; public ColorFilter(){allocations++;} }''',
        'ColorMatrixColorFilter': '''public class ColorMatrixColorFilter extends ColorFilter { public float[] matrix; public ColorMatrixColorFilter(float[] values){matrix=values.clone();} }''',
        'Paint': '''public class Paint { public static final int ANTI_ALIAS_FLAG=1; public static int allocations; public Shader shader; public ColorFilter filter; public int color; public Paint(){allocations++;} public Paint(int flags){this();} public void setColor(int c){color=c;} public void setShader(Shader s){shader=s;} public ColorFilter setColorFilter(ColorFilter f){filter=f;return f;} }''',
        'Bitmap': '''public class Bitmap { public enum Config {ARGB_8888} public static final int DENSITY_NONE=0; public static int allocations; public int width,height,density=-1; public int[] pixels; public static Bitmap createBitmap(int[] p,int w,int h,Config c){Bitmap b=new Bitmap();allocations++;b.width=w;b.height=h;b.pixels=p.clone();return b;} public void setDensity(int d){density=d;} }''',
        'BitmapShader': '''public class BitmapShader extends Shader { public Bitmap bitmap; public BitmapShader(Bitmap b,TileMode x,TileMode y){bitmap=b;} }''',
        'LinearGradient': '''public class LinearGradient extends Shader { public LinearGradient(float x,float y,float a,float b,int[] c,float[] p,TileMode t){} public LinearGradient(float x,float y,float a,float b,int c,int d,TileMode t){} }''',
        'RadialGradient': '''public class RadialGradient extends Shader { public RadialGradient(float x,float y,float r,int[] c,float[] p,TileMode t){} }''',
        'Color': '''public class Color {public static final int TRANSPARENT=0;}''',
        'Canvas': '''public class Canvas { public int operations,draws,saves,restores,layers; public boolean fail; public Paint layerPaint; public int save(){operations++;saves++;return saves;} public int saveLayer(float l,float t,float r,float b,Paint p){layers++;layerPaint=p;return save();} public boolean clipRect(int x,int y,int w,int h){operations++;return true;} public void drawRect(float x,float y,float w,float h,Paint p){operations++;draws++;if(fail)throw new RuntimeException("draw");} public void restoreToCount(int c){operations++;restores++;} }'''
    }
    contract = r'''
import android.graphics.*;
import com.nokia.ultra.*;
import java.lang.reflect.*;
public class RendererContract {
 static int checks;
 static void check(boolean value,String what){checks++;if(!value)throw new AssertionError(what);}
 static Object field(Object o,String name)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
 static int resources(){return Paint.allocations+Bitmap.allocations+Shader.allocations+ColorFilter.allocations;}
 static void frame(LcdScreenFilterRenderer r,Canvas c,int w,int h){int s=r.beginContent(c,w,h);try{r.draw(c,w,h);}finally{r.endContent(c,s);}}
 public static void main(String[] args)throws Exception {
  LcdScreenFilterRenderer renderer=new LcdScreenFilterRenderer(); Canvas canvas=new Canvas();
  frame(renderer,canvas,352,416);
  check(renderer.getContentColorFilter()==null,"disabled ColorFilter identity");
  check(canvas.operations==0 && resources()==0,"disabled skips all Canvas/resource work");
  renderer.setFilter(LcdScreenFilter.preset("nokia-lcd").withControl(LcdScreenFilter.Control.STRENGTH,0));frame(renderer,canvas,352,416);
  check(canvas.operations==0 && resources()==0,"zero strength skips all Canvas/resource work");
  renderer.setFilter(LcdScreenFilter.preset("nokia-lcd"));frame(renderer,canvas,0,416);frame(renderer,null,352,416);
  check(canvas.operations==0 && resources()==0,"invalid viewport/null Canvas skip resources");
  renderer.setFilter(LcdScreenFilter.preset("tft"));frame(renderer,canvas,352,416);
  check(canvas.draws==6 && canvas.saves==canvas.restores && canvas.layers==0,"legacy six layers, no content layer");
  Bitmap grid=(Bitmap)field(renderer,"gridTile"),scan=(Bitmap)field(renderer,"scanlineTile");
  check(grid.width==3 && grid.height==3 && scan.width==1 && scan.height==3,"legacy logical tiny tile sizes");
  check(grid.density==0 && scan.density==0,"tiles never density scale");
  LcdScreenFilter filter=renderer.getFilter();
  for(int y=0;y<3;y++)for(int x=0;x<3;x++)check(grid.pixels[y*3+x]==filter.gridArgb(x,y),"renderer consumes tested RGB pixels");
  Object vignette=((Paint)field(renderer,"vignettePaint")).shader;
  int allocated=resources();
  for(int i=0;i<1000;i++)frame(renderer,canvas,352,416);
  check(allocated==resources(),"1000 original-color frames allocate no resources");
  renderer.setFilter(LcdScreenFilter.preset("tft"));frame(renderer,canvas,352,416);
  check(allocated==resources(),"equal configuration retains resource cache");
  frame(renderer,canvas,416,352);
  check(field(renderer,"gridTile")==grid && field(renderer,"scanlineTile")==scan,"rotation retains tiny tiles");
  check(((Paint)field(renderer,"vignettePaint")).shader!=vignette && Bitmap.allocations==2,"rotation rebuilds only gradients");
  renderer.setFilter(filter.withControl(LcdScreenFilter.Control.PITCH,4));frame(renderer,canvas,416,352);
  grid=(Bitmap)field(renderer,"gridTile");scan=(Bitmap)field(renderer,"scanlineTile");
  check(grid.width*grid.height==144 && scan.width*scan.height==12,"maximum RGB tile memory bounded");
  LcdScreenFilter material=LcdScreenFilter.preset("nokia-lcd").withControl(LcdScreenFilter.Control.WARMTH,20);
  renderer.setFilter(material);
  int draws=canvas.draws;frame(renderer,canvas,352,416);
  check(canvas.draws-draws==12,"maximum 12 material rectangles");
  check(canvas.layers>0 && canvas.saves==canvas.restores,"content layer restored");
  check(canvas.layerPaint.filter instanceof ColorMatrixColorFilter,"actual matrix in content Paint");
  ColorFilter color=renderer.getContentColorFilter();
  float[] matrix=((ColorMatrixColorFilter)color).matrix;
  check(matrix[1]>0 && matrix[5]>0 && matrix[4]>0,"monochrome cross-channel luminance and offset");
  Bitmap frost=(Bitmap)field(renderer,"frostTile"),noise=(Bitmap)field(renderer,"noiseTile");
  check(frost.width==16 && frost.height==16 && noise.width==32 && noise.height==32,"bounded static material tiles");
  check(frost.density==0 && noise.density==0,"new textures never density scale");
  filter=renderer.getFilter();
  for(int y=0;y<32;y++)for(int x=0;x<32;x++)check(noise.pixels[y*32+x]==filter.noiseArgb(x,y),"renderer consumes static noise policy");
  for(int y=0;y<16;y++)for(int x=0;x<16;x++)check(frost.pixels[y*16+x]==filter.frostArgb(x,y),"renderer consumes frost policy");
  allocated=resources();
  for(int i=0;i<1000;i++)frame(renderer,canvas,352,416);
  check(allocated==resources(),"1000 transformed/material frames allocate no resources");
  check(renderer.getContentColorFilter()==color,"ColorFilter object cached");
  frame(renderer,canvas,416,352);
  check(field(renderer,"frostTile")==frost && field(renderer,"noiseTile")==noise,"new textures retained on rotation");
  check(renderer.getContentColorFilter()==color,"color matrix size-independent");
  renderer.setFilter(material.withEnabled(true));allocated=resources();frame(renderer,canvas,416,352);
  check(allocated==resources(),"equal full configuration retains resources");
  Canvas failing=new Canvas();failing.fail=true;
  try{frame(renderer,failing,416,352);throw new AssertionError("propagate Canvas failure");}catch(RuntimeException expected){}
  check(failing.saves==failing.restores,"both layer and surface state restored on exception");
  renderer.clearCache();
  check(field(renderer,"noiseTile")==null && field(renderer,"contentColorFilter")==null,"detach clears tile/filter references");
  frame(renderer,canvas,416,352);check(field(renderer,"noiseTile")!=noise,"detach rebuilds visible cache");
  renderer.setFilter(null);allocated=resources();int operations=canvas.operations;frame(renderer,canvas,416,352);
  check(!renderer.getFilter().enabled && canvas.operations==operations && resources()==allocated,"reset disables all work");
  check(renderer.getContentColorFilter()==null && field(renderer,"contentColorFilter")==null,"reset removes stale content filter");
  LcdScreenFilter styleOnly=LcdScreenFilter.normalize(true,"custom",100,0,0,0,0,0,0,1,"grayscale",0,0,0);
  renderer.setFilter(styleOnly);draws=canvas.draws;frame(renderer,canvas,352,416);
  check(canvas.draws==draws && renderer.getContentColorFilter()!=null,"style-only transforms without material");
  System.out.println("Renderer contract passed: "+checks+" checks; exact disabled/zero bypass, real matrix Paint, 12 bounded draws, 2000 cached frames, equal-cache reuse, rotation, detach and exception restoration.");
 }
}
'''
    with tempfile.TemporaryDirectory(prefix='nokia-lcd-renderer-') as temp:
        work = Path(temp)
        src = work / 'src/android/graphics'
        src.mkdir(parents=True)
        for name, body in classes.items():
            (src / (name + '.java')).write_text('package android.graphics;\n' + body + '\n')
        test = work / 'src/RendererContract.java'
        test.write_text(contract)
        source_dir = root / 'app/src/main/java/com/nokia/ultra'
        sources = list(src.glob('*.java')) + [test] + [source_dir / (name + '.java') for name in
            ('LcdScreenFilter', 'LcdContentColor', 'LcdScreenFilterRenderer')]
        subprocess.run([javac, '-d', str(work / 'classes')] + list(map(str, sources)), check=True)
        subprocess.run([java, '-cp', str(work / 'classes'), 'RendererContract'], check=True)


if __name__ == '__main__':
    main()
