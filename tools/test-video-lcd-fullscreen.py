#!/usr/bin/env python3
"""Exercise production LCD-only video fullscreen hierarchy, gestures and host boundaries."""
from pathlib import Path
import os,re,subprocess,tempfile
ROOT=Path(__file__).resolve().parents[1]
PANEL=(ROOT/'app/src/main/java/com/nokia/ultra/MediaPlayerPanel.java').read_text()
MAIN=(ROOT/'app/src/main/java/com/nokia/ultra/MainActivity.java').read_text()
def block(text,signature):
    masked=re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'',lambda m:''.join('\n' if c=='\n' else ' ' for c in m[0]),text)
    start=masked.index(signature);opening=masked.index('{',start);depth=0
    for end in range(opening,len(masked)):
        depth+=(masked[end]=='{')-(masked[end]=='}')
        if not depth:return text[start:end+1]
    raise AssertionError(signature)
methods='\n'.join(block(PANEL,s) for s in ['public void setFullscreen(', 'public boolean isFullscreen()', 'public void setVideoLandscape(', 'public boolean isVideoLandscape()', 'private void onVideoViewportClick()', 'private void hideVideoRestoreControl()', 'private void backFromPlayer()', 'private void applyVideoTransform('])
restore_creation=PANEL[PANEL.index('videoRestoreButton = makeText('):PANEL.index('mediaViewport.addView(videoRestoreButton, restoreParams);')+len('mediaViewport.addView(videoRestoreButton, restoreParams);')]
text_factory=block(PANEL,'private TextView makeText(')
host_methods='\n'.join(block(MAIN,s) for s in ['private void setMediaFullscreen(', 'private void setBrowserLcdFullscreen(', 'private void setBrowserLcdOrientation(', 'private void setMediaOrientation(', 'private void resetMediaDisplay()'])
host=r'''package com.nokia.ultra;
import java.util.*;import java.awt.geom.AffineTransform;
class View {static final int VISIBLE=0,GONE=8;int visibility;View parent;FrameLayout.LayoutParams params;interface OnClickListener{void onClick(View view);}OnClickListener listener;void setOnClickListener(OnClickListener value){listener=value;}void performClick(){listener.onClick(this);}void setVisibility(int v){visibility=v;}Object getParent(){return parent;}void bringToFront(){}void setContentDescription(String s){} }
class LayoutParams {static final int MATCH_PARENT=-1,WRAP_CONTENT=-2;}class Gravity{static final int TOP=48,RIGHT=5,CENTER=17;}class Context{}class Typeface{static final Typeface DEFAULT=new Typeface();static final int BOLD=1;}class android{static class util{static class TypedValue{static final int COMPLEX_UNIT_PX=0;}}}
class FrameLayout extends View {static class LayoutParams extends com.nokia.ultra.LayoutParams {int width,height,gravity,topMargin,rightMargin;LayoutParams(int w,int h){width=w;height=h;}LayoutParams(int w,int h,int g){this(w,h);gravity=g;}}final ArrayList<View> children=new ArrayList<>();void addView(View v,LayoutParams p){if(v.parent!=null)throw new AssertionError("already attached");v.parent=this;v.params=p;children.add(v);}void removeView(View v){children.remove(v);v.parent=null;}int getChildCount(){return children.size();}View getChildAt(int i){return children.get(i);}}
class LinearLayout extends FrameLayout {static class LayoutParams extends FrameLayout.LayoutParams{LayoutParams(int w,int h,float weight){super(w,h);}}void addView(View v,int at,LayoutParams p){if(v.parent!=null)throw new AssertionError("already attached");v.parent=this;children.add(Math.min(at,children.size()),v);}}
class TextView extends View {String text;float textSize;int minWidth=96,minHeight=48,minimumWidth=96,minimumHeight=48,leftPad,topPad,rightPad,bottomPad;boolean singleLine,includeFontPadding=true;TextView(){}TextView(Context c){}void setText(String s){text=s;}void setTextSize(int unit,float size){textSize=size;}void setTextColor(int c){}void setGravity(int g){}void setIncludeFontPadding(boolean v){includeFontPadding=v;}void setSoundEffectsEnabled(boolean v){}void setTypeface(Typeface t,int style){}void setMinWidth(int v){minWidth=v;}void setMinHeight(int v){minHeight=v;}void setMinimumWidth(int v){minimumWidth=v;}void setMinimumHeight(int v){minimumHeight=v;}void setSingleLine(boolean v){singleLine=v;}void setPadding(int l,int t,int r,int b){leftPad=l;topPad=t;rightPad=r;bottomPad=b;}void setBackground(Object d){}}
class Handler {Runnable delayed;long delay;void removeCallbacks(Runnable r){if(delayed==r)delayed=null;}void postDelayed(Runnable r,long ms){delayed=r;delay=ms;}void tick(){Runnable r=delayed;delayed=null;if(r!=null)r.run();}}
class Matrix {AffineTransform m=new AffineTransform();void setScale(float x,float y,float px,float py){m=new AffineTransform();m.translate(px,py);m.scale(x,y);m.translate(-px,-py);}void postRotate(float degrees,float x,float y){AffineTransform rot=AffineTransform.getRotateInstance(Math.toRadians(degrees),x,y);rot.concatenate(m);m=rot;}}
class TextureView extends View {int width=352,height=416;Matrix transform;int getWidth(){return width;}int getHeight(){return height;}void setTransform(Matrix m){transform=m;}}
class MediaPlayerPanel extends FrameLayout {
 enum State {PLAYING,PAUSED}State state=State.PLAYING;boolean video=true,fullscreen,videoLandscape;TextView fullscreenButton=new TextView(),videoRestoreButton=new TextView(),statusText=new TextView();LinearLayout videoScreen=new LinearLayout();FrameLayout mediaViewport=new FrameLayout();TextureView videoView=new TextureView();Handler main=new Handler();int toggles,layoutRequests;int videoWidth=1920,videoHeight=1080;
 interface Host {void onToggleFullscreen();void onBack();}Host host;
 final Runnable hideVideoRestore=()->videoRestoreButton.setVisibility(View.GONE);
 MediaPlayerPanel(){addView(videoScreen,new FrameLayout.LayoutParams(-1,-1));videoScreen.addView(new View(),new FrameLayout.LayoutParams(-1,30));videoScreen.addView(new View(),new FrameLayout.LayoutParams(-1,24));videoScreen.addView(mediaViewport,new FrameLayout.LayoutParams(-1,-1));buildRestore();}
 boolean isVideoMode(){return video;}static void detach(View v){if(v.parent!=null)((FrameLayout)v.parent).removeView(v);}void requestLayout(){layoutRequests++;}void toggle(){toggles++;}boolean dismissSettings(){return false;}
 void clickViewport(){onVideoViewportClick();}void pressBack(){backFromPlayer();}
 final Context context=new Context();static final int FG=0xffffff;Object videoButtonBackground(boolean selected){return new Object();}void userAction(Runnable action){action.run();}void buildRestore(){__RESTORE__}
 __TEXT_FACTORY__
 __PANEL__
}
class Browser {int callbacks;boolean value;void setFullscreen(boolean b){callbacks++;value=b;}}
class Shell {int canceled,requested,invalidated;void cancelHold(){canceled++;}void requestLayout(){requested++;}void invalidate(){invalidated++;}}
class ActivityInfo {static final int SCREEN_ORIENTATION_SENSOR_LANDSCAPE=6,SCREEN_ORIENTATION_SENSOR_PORTRAIT=7;}
public class VideoLcdBoundaryTest {
 MediaPlayerPanel mediaPanel;Browser browser;Shell shell=new Shell();TextView title=new TextView(),left=new TextView();boolean mediaWindowFullscreen;int browserPreviousLcdRotation=-1,lcdRotation=90,mediaPreviousLcdRotation=-1,mediaPreviousOrientation,orientation=1,orientationCalls,geometryRestores;
 int getRequestedOrientation(){return orientation;}void setRequestedOrientation(int value){orientation=value;orientationCalls++;}void rememberMediaDisplay(){mediaPreviousOrientation=orientation;mediaPreviousLcdRotation=lcdRotation;}void restoreLcdGeometry(){geometryRestores++;}
 __HOST__
 static int checks;static void check(boolean v,String why){checks++;if(!v)throw new AssertionError(why);}
 static void fit(MediaPlayerPanel p,int vw,int vh,int w,int h,boolean landscape){p.videoWidth=vw;p.videoHeight=vh;p.videoView.width=w;p.videoView.height=h;p.setVideoLandscape(landscape);double[] points={0,0,w,0,w,h,0,h};p.videoView.transform.m.transform(points,0,points,0,4);for(int i=0;i<points.length;i+=2)check(points[i]>=-.01&&points[i]<=w+.01&&points[i+1]>=-.01&&points[i+1]<=h+.01,"decoded surface stays inside LCD after rotation");}
 public static void main(String[] args){
  VideoLcdBoundaryTest h=new VideoLcdBoundaryTest();MediaPlayerPanel p=new MediaPlayerPanel();h.mediaPanel=p;p.host=new MediaPlayerPanel.Host(){public void onToggleFullscreen(){h.setMediaFullscreen(!p.isFullscreen());}public void onBack(){}};
  TextView restore=p.videoRestoreButton;check(restore.parent==p.mediaViewport&&restore.params.width==LayoutParams.WRAP_CONTENT&&restore.params.height==LayoutParams.WRAP_CONTENT,"compact restore wraps only its text inside LCD viewport");check(restore.textSize<=11&&restore.singleLine&&!restore.includeFontPadding,"restore typography remains compact without extra font padding");check(restore.minWidth==0&&restore.minHeight==0&&restore.minimumWidth==0&&restore.minimumHeight==0,"restore has no Android default large-button minimum");check((restore.params.gravity&(Gravity.TOP|Gravity.RIGHT))==(Gravity.TOP|Gravity.RIGHT)&&restore.params.topMargin<=4&&restore.params.rightMargin<=4,"compact restore stays in LCD corner");check(restore.leftPad+restore.rightPad<=12&&restore.topPad+restore.bottomPad<=6,"restore padding does not cover a large video area");
   h.setMediaFullscreen(true);check(p.fullscreen&&p.mediaViewport.parent==p.videoScreen&&p.videoScreen.visibility==View.VISIBLE,"fullscreen expands the existing LCD viewport without detaching its TextureView or hiding the LCD parent");check(p.statusText.visibility==View.GONE&&p.videoRestoreButton.visibility==View.VISIBLE,"video enters fullscreen with only a temporary in-LCD restore control");check(!h.mediaWindowFullscreen&&h.lcdRotation==90&&h.orientationCalls==0&&h.geometryRestores==0,"video never expands shell rotates LCD or requests Android orientation");
  p.clickViewport();check(p.videoRestoreButton.visibility==View.VISIBLE&&p.main.delayed!=null&&p.main.delay==3000&&p.toggles==0,"tap reveals only restore button without pausing");p.main.tick();check(p.videoRestoreButton.visibility==View.GONE,"restore button autohides");p.clickViewport();p.videoRestoreButton.performClick();check(!p.fullscreen&&p.mediaViewport.parent==p.videoScreen&&p.videoScreen.visibility==View.VISIBLE,"restore callback keeps original viewport attached and returns all window controls");check(p.main.delayed==null&&p.videoRestoreButton.visibility==View.GONE,"return removes delayed restore callback");p.clickViewport();check(p.toggles==1,"window click retains pause behavior");
  h.setMediaFullscreen(true);p.clickViewport();p.pressBack();check(!p.fullscreen&&p.videoRestoreButton.visibility==View.GONE,"Back restores fullscreen independently of compact button");
   h.setMediaOrientation(true);check(p.isFullscreen()&&p.isVideoLandscape()&&h.orientationCalls==0&&h.lcdRotation==90,"landscape means internal video rotation and LCD fullscreen");h.resetMediaDisplay();check(p.isFullscreen()&&p.isVideoLandscape(),"task parking display reset preserves panel fullscreen and rotation");h.setMediaOrientation(false);check(!p.isVideoLandscape()&&p.isFullscreen()&&h.orientationCalls==0,"portrait returns decoded pixels only");
  for(int[] size:new int[][]{{352,416},{176,208},{416,352},{1024,768}})for(int[] video:new int[][]{{1920,1080},{1080,1920},{640,640}})for(boolean landscape:new boolean[]{false,true})fit(p,video[0],video[1],size[0],size[1],landscape);
  h.mediaPanel=null;h.browser=new Browser();int oldOrientation=h.orientation;h.setMediaOrientation(true);check(!h.mediaWindowFullscreen&&h.orientationCalls==0&&h.orientation==oldOrientation&&h.lcdRotation==90,"browser landscape rotates LCD only while retaining handset shell");h.setBrowserLcdFullscreen(false);check(!h.mediaWindowFullscreen&&h.orientationCalls==0&&h.orientation==oldOrientation&&h.browserPreviousLcdRotation==-1,"browser LCD restore never requests Android orientation");
  System.out.println("LCD video production boundaries: "+checks+" checks passed");
 }
}
'''.replace('__PANEL__',methods).replace('__HOST__',host_methods).replace('__RESTORE__',restore_creation).replace('__TEXT_FACTORY__',text_factory)
# Host Back must restore the pure-video window before the normal page history and physical fullscreen path.
back=block(MAIN,'private void back()')
assert back.index('mediaPanel.isFullscreen()')<back.index('if (mediaWindowFullscreen)')<back.index('history.pop()')
show=block(MAIN,'private void showMediaPlayer(');assert 'setMediaFullscreen(!mediaPanel.isFullscreen())' in show and 'setMediaOrientation(!mediaPanel.isVideoLandscape())' in show
assert 'if (isVideoMode() && fullscreen)' in block(PANEL,'private void setState(') or 'isVideoMode() && fullscreen' in block(PANEL,'private void setState(')
for signature in ['public void onPause()', 'public void destroy()']:assert 'hideVideoRestoreControl()' in block(PANEL,signature)
with tempfile.TemporaryDirectory(prefix='nokia-video-lcd-') as tmp:
    path=Path(tmp)/'com/nokia/ultra/VideoLcdBoundaryTest.java';path.parent.mkdir(parents=True);path.write_text(host)
    jdk=Path(os.environ.get('NOKIA_TEST_JAVA_HOME','/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
    subprocess.run([str(jdk/'bin/javac'),'-d',tmp,str(path)],check=True)
    subprocess.run([str(jdk/'bin/java'),'-cp',tmp,'com.nokia.ultra.VideoLcdBoundaryTest'],check=True)
