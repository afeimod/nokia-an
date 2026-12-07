#!/usr/bin/env python3
"""Execute production launchInlineMidlet with real profile paths and loader doubles."""
from pathlib import Path
import os
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[3]
JAVA = ROOT / 'runtime/jlmod/src/java'
JDK = Path(os.environ.get('JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))


def block(text, signature):
    masked = re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'', lambda m: ''.join('\n' if c == '\n' else ' ' for c in m[0]), text)
    start = masked.index(signature)
    opening = masked.index('{', start)
    depth = 0
    for end in range(opening, len(masked)):
        depth += (masked[end] == '{') - (masked[end] == '}')
        if depth == 0:
            return text[start:end + 1]
    raise AssertionError(signature)


source = (JAVA / 'javax/microedition/shell/MicroActivity.java').read_text()
method = block(source, 'public final void launchInlineMidlet(String path, String title, FrameLayout container)')
stubs = {
    'android/widget/FrameLayout.java': '''package android.widget;public class FrameLayout {public int removes,adds;public void removeAllViews(){removes++;}public void addView(Object o,Object p){adds++;}public static class LayoutParams{public LayoutParams(int a,int b){}}}''',
    'javax/microedition/util/ContextHolder.java': '''package javax.microedition.util;public class ContextHolder {public static void setAppContext(Object o){}public static void setCurrentActivity(Object o){}public static void setVk(Object o){}}''',
    'com/nokia/mid/payment/IAPClientPaymentManager.java': '''package com.nokia.mid.payment;public class IAPClientPaymentManager {public static void resetRuntime(){}}''',
    'javax/microedition/shell/Config.java': '''package javax.microedition.shell;import java.io.*;public class Config {public static final String MIDLET_CONFIGS_DIR="configs/",MIDLET_CONFIG_FILE="config.json";public static File work;public static void initializeInlineWorkDir(File f){work=f;}}''',
    'javax/microedition/shell/ProfileModel.java': '''package javax.microedition.shell;import java.io.*;public class ProfileModel {public File dir;public int screenWidth,screenHeight,graphicsMode;public boolean showKeyboard,forceFullscreen;public ProfileModel(File d){dir=d;}public ProfileModel copy(){ProfileModel p=new ProfileModel(dir);p.screenWidth=screenWidth;p.screenHeight=screenHeight;p.graphicsMode=graphicsMode;p.showKeyboard=showKeyboard;p.forceFullscreen=forceFullscreen;return p;}}''',
    'javax/microedition/shell/ProfilesManager.java': '''package javax.microedition.shell;import java.io.*;import java.util.*;public class ProfilesManager {public static final Map<String,ProfileModel> saved=new HashMap<>();public static boolean saveConfig(ProfileModel p){try{p.dir.mkdirs();new File(p.dir,Config.MIDLET_CONFIG_FILE).createNewFile();saved.put(p.dir.getAbsolutePath(),p.copy());return true;}catch(IOException e){throw new RuntimeException(e);}}}''',
    'javax/microedition/shell/MicroLoader.java': '''package javax.microedition.shell;import java.io.*;public class MicroLoader {public ProfileModel params;public static int appliedWidth,appliedHeight,applies;private String path;public MicroLoader(String p){path=p;}public boolean init(){File dir=new File(Config.work,Config.MIDLET_CONFIGS_DIR+new File(path).getName());ProfileModel p=ProfilesManager.saved.get(dir.getAbsolutePath());params=p==null?new ProfileModel(dir):p.copy();return true;}public int getOrientation(){return 0;}public int getMenuKeyCode(){return 1;}public void applyConfiguration(){appliedWidth=params.screenWidth;appliedHeight=params.screenHeight;applies++;}}''',
    'javax/microedition/shell/MidletThread.java': '''package javax.microedition.shell;public class MidletThread {public static int destroys;public static void destroyApp(){destroys++;}}''',
    'javax/microedition/shell/MicroActivity.java': '''package javax.microedition.shell;import java.io.*;import java.util.*;import android.widget.FrameLayout;import javax.microedition.util.ContextHolder;public class MicroActivity {public boolean inlineHost=true,inlineActive;public String pendingInlinePath,pendingInlineTitle,inlineAppPath,inlineAppName,appPath,appName;public FrameLayout pendingInlineContainer,inlineContainer;public MicroLoader microLoader;public int menuKey,loads,clears,controls;public OverlayView inlineOverlay;public Throwable error;public Object getApplicationContext(){return this;}public static class OverlayView {public OverlayView(Object h,Object x){}}public void onInlineControlsReady(Object o){controls++;}public void loadInlineMIDlet(){loads++;}public void clearInlineViews(){clears++;}public void onInlineRuntimeError(String s,Throwable t){error=t;}%METHOD%}'''.replace('%METHOD%', method),
    'javax/microedition/shell/LaunchProfileRegression.java': r'''package javax.microedition.shell;import java.io.*;import android.widget.FrameLayout;
public class LaunchProfileRegression {
 static int checks;static void check(boolean b,String m){checks++;if(!b)throw new AssertionError(m);}
 static File app(File root,String name)throws Exception{File f=new File(root,"converted/"+name);if(!f.mkdirs())throw new IOException("mkdir "+f);return f;}
 static File profile(File root,File app){return new File(root,Config.MIDLET_CONFIGS_DIR+app.getName());}
 static void save(File root,File app,int w,int h){ProfileModel p=new ProfileModel(profile(root,app));p.screenWidth=w;p.screenHeight=h;p.showKeyboard=true;p.graphicsMode=1;ProfilesManager.saveConfig(p);}
 static MicroActivity launch(File root,File app,int w,int h){MicroActivity host=new MicroActivity();FrameLayout lcd=new FrameLayout();host.launchInlineMidlet(app.getAbsolutePath(),"Game",lcd);check(host.error==null,"production launch has no runtime error");check(host.inlineActive&&host.loads==1&&lcd.removes==1&&lcd.adds==1,"actual launch loads once into supplied LCD");check(MicroLoader.appliedWidth==w&&MicroLoader.appliedHeight==h,"guest applyConfiguration keeps expected dimensions "+w+"x"+h);ProfileModel saved=ProfilesManager.saved.get(profile(root,app).getAbsolutePath());check(saved.screenWidth==w&&saved.screenHeight==h,"saved per-game profile keeps dimensions");check(!saved.showKeyboard&&saved.graphicsMode==2,"existing inline keyboard/graphics configuration retained");return host;}
 public static void main(String[] args)throws Exception{File root=new File(args[0]);File fresh=app(root,"fresh");MicroActivity freshHost=launch(root,fresh,240,320);check(freshHost.microLoader.params.forceFullscreen,"new launch still opts into Canvas fullscreen default");int[][] sizes={{176,208},{320,240},{640,360},{0,208},{176,0},{-1,-2}};for(int i=0;i<sizes.length;i++){File game=app(root,"saved-"+i);int w=sizes[i][0],h=sizes[i][1];save(root,game,w,h);launch(root,game,w>0?w:240,h>0?h:320);}File retained=app(root,"retained");save(root,retained,176,220);MicroActivity first=launch(root,retained,176,220);MicroActivity second=launch(root,retained,176,220);check(first.microLoader!=second.microLoader,"resolution survives loader recreation, not only object reuse");int applies=MicroLoader.applies;first.launchInlineMidlet(fresh.getAbsolutePath(),"Pending",new FrameLayout());check(MicroLoader.applies==applies&&first.pendingInlinePath.equals(fresh.getAbsolutePath())&&MidletThread.destroys==1,"active MIDlet queues replacement without changing its profile");System.out.println("Inline production launch profile: "+checks+" checks (loader/UI doubles, real profile filesystem)");}
}''',
}

with tempfile.TemporaryDirectory(prefix='jlmod-launch-profile-') as temporary:
    tmp = Path(temporary)
    paths = []
    for name, value in stubs.items():
        path = tmp / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(value)
        paths.append(str(path))
    subprocess.run([str(JDK / 'bin/javac'), '-d', str(tmp / 'classes')] + paths, check=True)
    java = [str(JDK / 'bin/java'), '-cp', str(tmp / 'classes'), 'javax.microedition.shell.LaunchProfileRegression']
    subprocess.run(java + [str(tmp / 'profiles')], check=True, timeout=10)
    # Reintroduce the former production overwrite and require behavioural failure.
    mutant = stubs['javax/microedition/shell/MicroActivity.java'].replace('if (microLoader.params.screenWidth <= 0) ', '').replace('if (microLoader.params.screenHeight <= 0) ', '')
    assert mutant != stubs['javax/microedition/shell/MicroActivity.java']
    target = tmp / 'mutant' / 'MicroActivity.java'
    target.parent.mkdir()
    target.write_text(mutant)
    subprocess.run([str(JDK / 'bin/javac'), '-cp', str(tmp / 'classes'), '-d', str(tmp / 'classes'), str(target)], check=True)
    result = subprocess.run(java + [str(tmp / 'mutant-profiles')], capture_output=True, text=True, timeout=10)
    assert result.returncode != 0 and 'guest applyConfiguration keeps expected dimensions 176x208' in result.stderr, (result.stdout, result.stderr)
    print('Launch profile regression rejected former 240x320 overwrite')
