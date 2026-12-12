#!/usr/bin/env python3
"""Exercise real portable-menu hold/release and diagnostic text with host-only boundaries."""
from pathlib import Path
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / 'app/src/main/java/com/nokia/ultra'
text = (APP / 'PortableGamesPage.java').read_text()


def method(signature):
    clean = re.sub(r'//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"', lambda m: ' ' * len(m[0]), text)
    start = clean.index(signature)
    opening = clean.index('{', start)
    level = 0
    for end in range(opening, len(clean)):
        level += (clean[end] == '{') - (clean[end] == '}')
        if level == 0:
            return text[start:end + 1]
    raise AssertionError(signature)


methods = '\n'.join(method(signature) for signature in (
    'boolean canHoldKey(', 'boolean handleKey(', 'void releaseKeys()', 'private void moveMenu('))
repeat = method('private final Runnable navigationRepeat') + ';'
source = r'''package com.nokia.ultra;
import java.util.*;
public class PortableMenuHoldSmoke {
 boolean destroyed, active=true, overlayPaused, playing;
 String navigationOwner="",navigationDirection="",pageKind="library";
 final Set<String> commandOwners=new HashSet<>();
 final List<Runnable> pending=new ArrayList<>();
 int moves,scrolled,releases,accepts,backs,options;
 String lastMove;long delay;
 static class Game { int bits;void setButtons(int n){bits=n;}void releaseButtons(){bits=0;} }
 static class Mapping {int bits(String key){return key.equals("UP")?1:0;}String targetId(String key){return key;}}
 static class Held {int bits;int press(String o,int b){bits|=b;return bits;}int release(String o){bits=0;return 0;}void clear(){bits=0;}}
 final Held held=new Held();Game game;Mapping mapping=new Mapping();
 class Scroll {void smoothScrollBy(int x,int y){scrolled+=y;}}
 final Scroll scroll=new Scroll();
 void move(String direction){moves++;lastMove=direction;}
 void accept(){accepts++;}void back(){backs++;}void options(){options++;}
 void postDelayed(Runnable r,long ms){pending.add(r);delay=ms;}
 void removeCallbacks(Runnable r){pending.removeIf(x->x==r);}
 void next(){if(pending.isEmpty())throw new AssertionError("no repeat");pending.remove(0).run();}
 /*REPEAT*/
 /*METHODS*/
 static int checks;static void check(boolean b,String name){checks++;if(!b)throw new AssertionError(name);}
 public static void main(String[] args){
  PortableMenuHoldSmoke h=new PortableMenuHoldSmoke();
  for(String key:new String[]{"UP","DOWN","LEFT","RIGHT","2","8"})check(h.canHoldKey(key),"menu touch hold "+key);
  h.handleKey("DOWN",true,"finger1");check(h.moves==1&&h.delay==350,"initial single step and long delay");
  h.handleKey("DOWN",true,"finger1");check(h.moves==1&&h.pending.size()==1,"deduplicate hardware repeats");
  h.next();h.next();check(h.moves==3&&h.delay==80,"held key repeats quickly");
  h.handleKey("DOWN",false,"finger1");check(h.pending.isEmpty()&&h.navigationDirection.isEmpty(),"release cancels");
  h.handleKey("2",true,"number2");check(h.lastMove.equals("UP"),"numeric menu shortcut repeats up");
  h.releaseKeys();check(h.pending.isEmpty()&&h.commandOwners.isEmpty(),"page/cancel clears owner and callbacks");
  h.pageKind="message";h.handleKey("DOWN",true,"read");h.next();check(h.scrolled==180,"message page held scrolling");h.releaseKeys();
  h.active=false;check(!h.canHoldKey("DOWN"),"background cannot begin hold");h.active=true;
  h.overlayPaused=true;check(!h.canHoldKey("DOWN"),"overlay cannot begin hold");h.overlayPaused=false;
  h.playing=true;h.game=new Game();check(h.canHoldKey("UP")&&!h.canHoldKey("DOWN"),"guest only mapped holds");
  h.handleKey("UP",true,"guest");check(h.game.bits==1&&h.pending.isEmpty(),"guest press no injected repeats");
  h.handleKey("UP",false,"guest");check(h.game.bits==0,"guest release paired");
  String drm=KoreanRuntimeDiagnostics.failure("DRM 보호 OMA DRM (DCF) AID 01041D85", "Tales", "a".repeat(64));
  check(drm.contains("01041D85")&&drm.contains("OMA DRM")&&drm.contains("已解密")&&drm.contains("a".repeat(64)),"DRM distinguishes exact package and no fake unlock");
  String crash=KoreanRuntimeDiagnostics.failure("InvalidMemoryAccess(123)","game","bad");
  check(crash.contains("InvalidMemoryAccess(123)")&&crash.contains("未知"),"real error preserved");
  System.out.println("Portable held menu and package diagnostics: "+checks+" checks passed");
 }
}'''.replace('/*REPEAT*/', repeat).replace('/*METHODS*/', methods)
with tempfile.TemporaryDirectory(prefix='portable-menu-hold-') as temp:
    work = Path(temp)
    main = work / 'PortableMenuHoldSmoke.java'
    main.write_text(source)
    subprocess.run(['javac', '-encoding', 'UTF-8', '-d', str(work), str(main),
                    str(APP / 'KoreanRuntimeDiagnostics.java')], check=True)
    subprocess.run(['java', '-cp', str(work), 'com.nokia.ultra.PortableMenuHoldSmoke'], check=True)
