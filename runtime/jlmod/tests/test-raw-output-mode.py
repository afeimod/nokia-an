#!/usr/bin/env python3
"""Run production raw-output decisions and retained 4x->1x->4x state on host boundaries."""
from pathlib import Path
import os, subprocess, tempfile
ROOT=Path(__file__).resolve().parents[3]
APP=ROOT/'app/src/main/java/com/nokia/ultra'
GRAPHICS=ROOT/'runtime/jlmod/src/java/javax/microedition/lcdui/graphics'
canvas=(ROOT/'runtime/jlmod/src/java/javax/microedition/lcdui/Canvas.java').read_text()
sis=(APP/'SisPresentationView.java').read_text()
def block(text,signature):
 start=text.index(signature);opening=text.index('{',start);depth=1;end=opening+1
 while depth:
  depth+=(text[end]=='{')-(text[end]=='}');end+=1
 return text[start:end]
# Verify the exercised helpers are wired at the production renderer creation boundary.
assert 'new PresentationPolicy(PresentationPolicy.effectiveFilter(filter, renderScale), renderScale)' in canvas
assert 'new ShaderProgram(settings.shader, policy != null)' in canvas
assert canvas.count('g.setFilterBitmap(presentationBitmapFilter())')==2
assert canvas.count('GL_TEXTURE_MIN_FILTER, presentationBitmapFilter()')==2
assert 'rawHostFallback &&' not in canvas
shader=(GRAPHICS/'ShaderProgram.java').read_text()
assert 'if (!rawHostFallback && embedded && EkaFilterBridge.isEnabled())' in shader
assert 'if (!rawHostFallback && !embedded && shader != null)' in shader
java='''package com.nokia.ultra;
import javax.microedition.lcdui.graphics.*;
public class RawOutputTest {
 static int checks;static void check(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
 static PresentationPolicy presentationGraphicsOverride;
 static LcdColorMatrix hostLcdColorMatrix=LcdColorMatrix.fromAndroid(new float[]{0,0,0,0,42,0,0,0,0,30,0,0,0,0,20,0,0,0,1,0});
 PresentationPolicy presentationGraphics;Settings settings=new Settings();
 static class Settings {boolean screenFilter=true;}
 %COLOR%
 %SAMPLING%
 %CHOICE%
 public static void main(String[] args){
  String[] saved={"nearest","linear","hq2x","xbr4x","sharp+dot+crt","hq2x+sharp"};
  RawOutputTest host=new RawOutputTest();
  for(String choice:saved){
   for(int scale:new int[]{4,1,3,1,2}){
    String effective=PresentationPolicy.effectiveFilter(choice,scale);
    presentationGraphicsOverride=new PresentationPolicy(effective,scale);host.presentationGraphics=presentationGraphicsOverride;
    check(effective.equals(scale==1?"nearest":choice),"effective raw bypass "+choice+scale);
    check(getHostLcdColorTransform().isIdentity()==(scale==1),"Java LCD matrix reversible "+choice+scale);
    check(host.presentationBitmapFilter()==(scale!=1&&"linear".equals(choice)),"old profile smoothing bypass "+choice+scale);
    GraphicsChoice sisChoice=new GraphicsChoice(choice,scale,false);
    check(sisChoice.filter.equals(effective)&&sisChoice.renderScale==scale,"SIS raw effective choice");
    MrpPresentationPolicy mrp=new MrpPresentationPolicy(choice,scale);
    check(mrp.filter.equals(effective)&&mrp.width==240*scale&&mrp.height==320*scale,"MRP raw policy fixed guest pixels");
   }
   check(choice.equals(GameGraphicsPolicy.normalizeFilter(choice)),"saved chain retained");
  }
  for(int scale:new int[]{2,3,4,1,4}){
   GraphicsChoice fixed=new GraphicsChoice(GameGraphicsPolicy.SIS_FIXED,scale,true);
   check(!fixed.adaptiveBitmap,"manual fixed reconstruction never runs twice");
   check(fixed.filter.equals(scale==1?"nearest":"hq"+scale+"x"),"reconstruction tracks scale");
   check(fixed.sampleDivisor(176*scale,208*scale)==scale,"fixed SIS grid uses guest dimensions");
   check(fixed.sampleDivisor(176*scale+1,208*scale)==1,"do not truncate incompatible buffers");
   GraphicsChoice ordinary=new GraphicsChoice(fixed.filter,scale,false);
   check(ordinary.sampleDivisor(176*scale,208*scale)==1,"explicit HQX retains the producer grid");
   check(fixed.sameAs(ordinary)==(scale==1),"only raw mode shares the same shader and grid");
  }
  presentationGraphicsOverride=null;host.presentationGraphics=null;
  check(host.presentationBitmapFilter(),"standalone legacy smoothing preserved");
  check(!getHostLcdColorTransform().isIdentity(),"standalone LCD appearance preserved");
  System.out.println("RawOutputTest: "+checks+" production decision checks; 4x/1x/3x/1x/2x reversible, host boundaries only");
 }
}
'''
java=java.replace('%COLOR%',block(canvas,'public static LcdColorMatrix getHostLcdColorTransform()')).replace('%SAMPLING%',block(canvas,'private boolean presentationBitmapFilter()')).replace('%CHOICE%',block(sis,'private static final class GraphicsChoice'))
jdk=Path(os.environ.get('JAVA_HOME','/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
with tempfile.TemporaryDirectory(prefix='nokia-raw-output-') as temp:
 out=Path(temp);test=out/'RawOutputTest.java';test.write_text(java)
 sources=[GRAPHICS/'PresentationPolicy.java',GRAPHICS/'LcdColorMatrix.java',APP/'GameGraphicsPolicy.java',APP/'MrpPresentationPolicy.java',test]
 subprocess.run([str(jdk/'bin/javac'),'-d',temp,*map(str,sources)],check=True)
 subprocess.run([str(jdk/'bin/java'),'-cp',temp,'com.nokia.ultra.RawOutputTest'],check=True)
