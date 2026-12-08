#!/usr/bin/env python3
"""Execute production EditText palette with API/theme doubles and contrast checks."""
from pathlib import Path
import os,re,subprocess,tempfile
ROOT=Path(__file__).resolve().parents[1]
settings=(ROOT/'app/src/main/java/com/nokia/ultra/TtpodSettings.java').read_text()
main=(ROOT/'app/src/main/java/com/nokia/ultra/MainActivity.java').read_text()
online=(ROOT/'app/src/main/java/com/nokia/ultra/TtpodOnlinePage.java').read_text()
match=re.search(r'  static void styleInput\(EditText edit\) \{',settings)
assert match,'No explicit, shared input palette; white text currently inherits the platform background'
start=match.start(); opening=settings.index('{',start); depth=0
for i in range(opening,len(settings)):
    if settings[i]=='{': depth+=1
    elif settings[i]=='}':
        depth-=1
        if depth==0: method=settings[start:i+1];break
assert 'TtpodSettings.styleInput(query)' in online,'Search input must use explicit palette'
assert 'styleInput(endpoint)' in settings,'Source endpoint must use explicit palette'
field=main[main.index('  private EditText field('):main.index('  private final ActionMode.Callback blockTextMenu')]
assert 'TtpodSettings.styleInput(edit)' in field,'Overlay/form input must use shared palette'
nav=main[main.index('  private boolean embeddedMusicKey('):main.index('  private void bindMusicSettingsEditor(')]
assert '!(control instanceof EditText)' in nav,'Focus traversal must not recolor input text white'
select_start=main.index('  private void selectFormControl(')
select_end=main.index('  private boolean navigateForm(',select_start)
selection_method=main[select_start:select_end]
harness=r'''
import android.widget.EditText;
import android.view.View;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import java.util.*;
public class InputColors {
 static int checks; static void check(boolean v,String why){checks++;if(!v)throw new AssertionError(why);}
 static double linear(int c){double n=c/255.;return n<=.04045?n/12.92:Math.pow((n+.055)/1.055,2.4);}
 static double lum(int c){return .2126*linear((c>>16)&255)+.7152*linear((c>>8)&255)+.0722*linear(c&255);}
 static double contrast(int a,int b){double x=lum(a),y=lum(b);return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);}
 static class TtpodSettings { /*METHOD*/ }
 static void styleInput(EditText e){TtpodSettings.styleInput(e);}
 final ArrayList<ArrayList<View>> rows=new ArrayList<>();
 View formSelection;int accent=0xff071126,ink=0xff101010;
 ArrayList<ArrayList<View>> formControlRows(){return rows;}
 GradientDrawable gradient(int a,int b){GradientDrawable d=new GradientDrawable();d.setColor(b);return d;}
 /*SELECTION_METHOD*/
 static void navigation(){
  InputColors host=new InputColors();EditText editor=new EditText();View button=new View();
  editor.content="可见搜索 / https://music.example.test";editor.selection=3;
  host.rows.add(new ArrayList<>(Arrays.asList(editor,button)));
  for(View selected:new View[]{editor,button,editor,null}){
   host.selectFormControl(selected);
   check(host.formSelection==selected,"real host selection retained");
   check(editor.selected==(selected==editor)&&button.selected==(selected==button),"selected widget follows host traversal");
   check(contrast(editor.text,editor.background.color)>=7,"host focus keeps opaque readable editor palette under dark accent");
   check((editor.background.color>>>24)==255,"host focus keeps input background opaque");
   check(button.background.color==host.accent,"non-editor controls retain themed gradient");
   check(editor.content.equals("可见搜索 / https://music.example.test")&&editor.selection==3,"focus styling preserves typed content and caret");
  }
 }

 public static void main(String[] args){for(int sdk:new int[]{23,28,29,35})for(boolean dark:new boolean[]{false,true}){
  android.os.Build.VERSION.SDK_INT=sdk;EditText e=new EditText();e.text=dark?0xffffffff:0xff000000;e.background=new android.graphics.drawable.GradientDrawable();e.background.setColor(dark?0xff000000:0xffffffff);e.tint=new Object();e.content="周杰伦 / https://music.example.test";e.selection=4;
  styleInput(e);
  check(contrast(e.text,e.background.color)>=7,"text contrast API "+sdk);
  check(contrast(e.hint,e.background.color)>=4.5,"hint contrast API "+sdk);
  check(contrast(e.text,e.highlight)>=4.5,"selected text remains readable");
  check(e.tint==null,"platform background tint cleared");
  check((e.background.color>>>24)==255,"opaque explicit input surface");
  check(e.content.equals("周杰伦 / https://music.example.test")&&e.selection==4,"styling preserves content/selection");
  if(sdk>=29){check(e.cursor!=null&&e.cursor.width>0,"public cursor drawable set");check(contrast(e.cursor.color,e.background.color)>=3,"cursor contrast");}else check(e.cursor==null,"older APIs avoid unavailable cursor API");
 }
 navigation();
 System.out.println("text input palette: "+checks+" runtime checks; 4 integration contracts");}
}
'''.replace('/*METHOD*/',method).replace('/*SELECTION_METHOD*/',selection_method)
stubs={
'android/view/View.java':'''package android.view;import android.graphics.Rect;import android.graphics.drawable.GradientDrawable;public class View{public boolean selected;public GradientDrawable background;public void setSelected(boolean v){selected=v;}public void setBackground(GradientDrawable d){background=d;}public int getWidth(){return 160;}public int getHeight(){return 40;}public boolean requestRectangleOnScreen(Rect r,boolean now){return true;}}''',
'android/graphics/Rect.java':'package android.graphics;public class Rect{public Rect(int l,int t,int r,int b){}}',
'android/widget/EditText.java':'''package android.widget;import android.graphics.drawable.GradientDrawable;public class EditText extends android.view.View{public int text,hint,highlight,selection;public String content;public Object tint;public GradientDrawable cursor;public void setTextColor(int c){text=c;}public void setHintTextColor(int c){hint=c;}public void setHighlightColor(int c){highlight=c;}public void setBackgroundTintList(Object c){tint=c;}public void setTextCursorDrawable(GradientDrawable d){if(android.os.Build.VERSION.SDK_INT<29)throw new AssertionError("cursor API before29");cursor=d;}}''',
'android/os/Build.java':'package android.os;public class Build{public static class VERSION{public static int SDK_INT;}}',
'android/graphics/drawable/GradientDrawable.java':'package android.graphics.drawable;public class GradientDrawable{public int color,width,height,stroke;public void setColor(int c){color=c;}public void setStroke(int w,int c){stroke=c;}public void setSize(int w,int h){width=w;height=h;}}'}
jdk=Path(os.environ.get('NOKIA_TEST_JAVA_HOME','/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
with tempfile.TemporaryDirectory(prefix='nokia-input-colors-') as tmp:
 p=Path(tmp);files=[]
 for name,text in {**stubs,'InputColors.java':harness}.items():
  f=p/name;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(text);files.append(str(f))
 subprocess.run([str(jdk/'bin/javac'),'-d',tmp,*files],check=True)
 subprocess.run([str(jdk/'bin/java'),'-cp',tmp,'InputColors'],check=True)
