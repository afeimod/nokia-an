"""Run real Form/Item editor construction against a controllable Android UI queue."""
SOURCES = ('Item', 'ItemCommandListener')


def install(stubs):
    # Compile the complete production Item, including setOwner/clearItemView. The
    # former lightweight Item fixture hid queued ownership invalidation races.
    stubs.pop('javax/microedition/lcdui/Item.java', None)
    stubs['android/view/View.java'] = stubs['android/view/View.java'].replace(
        'public ViewParent getParent()',
        'public interface OnCreateContextMenuListener{void onCreateContextMenu(ContextMenu m,View v,ContextMenu.ContextMenuInfo i);}public void setOnCreateContextMenuListener(OnCreateContextMenuListener l){}public void setLongClickable(boolean b){}public ViewParent getParent()')
    stubs['android/view/ViewGroup.java'] = stubs['android/view/ViewGroup.java'].replace(
        'public void removeViewAt(int n)',
        'public int indexOfChild(View v){return children.indexOf(v);}public void removeView(View v){int n=children.indexOf(v);if(n>=0)removeViewAt(n);}public void removeViewAt(int n)')
    stubs['android/view/Gravity.java'] = stubs['android/view/Gravity.java'].replace(
        'public static final int ', 'public static final int LEFT=3,CENTER_HORIZONTAL=1,CENTER_VERTICAL=16,')
    stubs['android/widget/LinearLayout.java'] = stubs['android/widget/LinearLayout.java'].replace(
        'public LayoutParams(int a,int b){}', 'public int gravity;public LayoutParams(int a,int b){}')
    stubs['android/view/MenuItem.java'] = 'package android.view;public interface MenuItem {int getGroupId();int getItemId();}'
    stubs['android/view/ContextMenu.java'] = 'package android.view;public interface ContextMenu {interface ContextMenuInfo {}void clear();MenuItem add(int group,int id,int order,CharSequence title);}'
    stubs['javax/microedition/lcdui/event/CommandActionEvent.java'] = stubs['javax/microedition/lcdui/event/CommandActionEvent.java'].replace(
        'public class CommandActionEvent {',
        'public class CommandActionEvent {public static Runnable getInstance(ItemCommandListener l,Command c,Item i){return ()->l.commandAction(c,i);}')
    stubs['javax/microedition/lcdui/Alert.java'] = 'package javax.microedition.lcdui;public class Alert extends Screen {void close(){}void setNextDisplayable(Displayable d){}android.view.View getScreenView(){return new android.view.View();}void clearScreenView(){}}'
    stubs['javax/microedition/lcdui/StringItem.java'] = 'package javax.microedition.lcdui;public class StringItem extends Item {public StringItem(String a,String b){setLabel(a);}android.view.View getItemContentView(){return new android.view.View();}void clearItemContentView(){}}'
    stubs['javax/microedition/lcdui/ImageItem.java'] = 'package javax.microedition.lcdui;public class ImageItem extends Item {public static final int LAYOUT_DEFAULT=0;public ImageItem(String a,Image b,int c,Object d){setLabel(a);}android.view.View getItemContentView(){return new android.view.View();}void clearItemContentView(){}}'
    stubs['javax/microedition/lcdui/FormLifecycleRegression.java'] = TEST
    stubs['javax/microedition/lcdui/NativeInputRegression.java'] = stubs['javax/microedition/lcdui/NativeInputRegression.java'].replace(
        'checks+=AdapterStyleRegression.run();', 'checks+=FormLifecycleRegression.run();checks+=AdapterStyleRegression.run();')


TEST = r'''package javax.microedition.lcdui;
import android.view.*;import android.widget.*;import java.util.*;import javax.microedition.shell.MicroActivity;import javax.microedition.util.ContextHolder;
public class FormLifecycleRegression {
 static int checks;
 static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
 static TextField field(String value){return new TextField("Name",value,80,TextField.ANY);}
 static class DirectContentItem extends Item {View content;int clears;View getItemContentView(){if(content==null)content=new View();return content;}void clearItemContentView(){content=null;clears++;}}
 static java.util.List<EditText> editors(View v){java.util.List<EditText> result=new ArrayList<>();collect(v,result);return result;}
 static void collect(View v,java.util.List<EditText> result){if(v instanceof EditText e)result.add(e);if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)collect(g.getChildAt(i),result);}
 static void exact(Form f,TextField... fields){java.util.List<EditText> found=editors(f.getDisplayableView());check(found.size()==fields.length,"one native editor per Form model item: expected "+fields.length+" got "+found.size());for(int i=0;i<fields.length;i++){check(found.get(i)==fields[i].getItemContentView(),"rendered editor matches current Item cache at "+i);check(found.get(i).getText().toString().equals(fields[i].getString()),"rendered editor matches actual MIDP text at "+i);}}
 static void show(Display d,Displayable screen){d.setCurrent(screen);ViewHandler.drain();}
 public static int run(){
  MicroActivity old=ContextHolder.host,h=new MicroActivity();ContextHolder.host=h;Display d=new Display();Canvas canvas=new Canvas();show(d,canvas);
  // A common MIDlet sequence: setCurrent schedules UI first; append changes the
  // model immediately, before the queued screen construction runs.
  Form late=new Form("Late append");d.setCurrent(late);TextField one=field("one");late.append(one);ViewHandler.drain();exact(late,one);
  EditText original=(EditText)one.getItemContentView();original.setText("candidate");original.setSelection(4);one.setLabel("Updated");ViewHandler.drain();h.refreshInlineScreenStyle();exact(late,one);check(one.getItemContentView()==original&&original.getSelectionEnd()==4,"label/theme changes preserve native editor and caret");
  TextField second=field("two");late.append(second);late.insert(0,field("temporary"));late.delete(0);ViewHandler.drain();exact(late,one,second);check(one.getItemContentView()==original,"batch append/insert/delete preserves unaffected editor");
  TextField replacement=field("replacement");late.set(1,replacement);late.delete(0);ViewHandler.drain();exact(late,replacement);check(editors(late.getDisplayableView()).get(0).getText().toString().equals("replacement"),"queued set/delete uses current model order");
  TextField ghost=field("must disappear");late.append(ghost);late.delete(late.size()-1);ViewHandler.drain();exact(late,replacement);check(!editors(late.getDisplayableView()).contains(ghost.getItemContentView()),"removed pending append cannot leave a ghost field");
  // A recreated Screen already includes the latest model. Old incrementals must
  // neither add its fields twice nor remove an unrelated replacement by index.
  TextField rebuilt=field("rebuilt");late.append(rebuilt);late.clearDisplayableView();late.getDisplayableView();EditText rebuiltView=(EditText)rebuilt.getItemContentView();ViewHandler.drain();exact(late,replacement,rebuilt);check(rebuilt.getItemContentView()==rebuiltView,"pending ownership clear cannot discard a newly rebuilt editor");
  late.deleteAll();TextField after=field("after reset");late.append(after);late.clearDisplayableView();late.getDisplayableView();ViewHandler.drain();exact(late,after);
  // A field moved to a new Form must not be invalidated by delayed callbacks
  // from its previous owner or left mounted in both parent hierarchies.
  late.delete(0);Form destination=new Form("Moved");destination.append(after);d.setCurrent(destination);destination.getDisplayableView();EditText moved=(EditText)after.getItemContentView();ViewHandler.drain();exact(late);exact(destination,after);check(after.getItemContentView()==moved,"late old-owner callbacks preserve newly mounted editor");
  TextField sameA=field("same"),sameB=field("same");Form twins=new Form("Legitimate fields",new Item[]{sameA,sameB});show(d,twins);exact(twins,sameA,sameB);check(sameA.getItemContentView()!=sameB.getItemContentView(),"distinct application fields are never deduplicated by label or value");
  TextField duplicate=field("duplicate");boolean rejected=false;try{new Form("Invalid",new Item[]{duplicate,duplicate});}catch(IllegalStateException expected){rejected=true;}check(rejected,"same Item cannot be owned twice by Form constructor");
  // Alert can mount an Item's content directly (Gauge), without getItemView.
  // Preserve inherited content invalidation when no Item wrapper exists.
  DirectContentItem direct=new DirectContentItem();direct.setOwner(new Alert());ViewHandler.drain();View directContent=direct.getItemContentView();int directClears=direct.clears;direct.setOwner(null);ViewHandler.drain();check(direct.clears==directClears+1,"wrapperless Item ownership changes still clear content");check(direct.getItemContentView()!=directContent,"wrapperless Item cannot reuse old owner's content cache");
  TextBox box=new TextBox("Single TextBox","text",80,TextField.ANY);show(d,box);EditText boxEditor=h.getInlineTextInputEditor();for(int i=0;i<5;i++){d.setCurrent(box);h.refreshInlineScreenStyle();ViewHandler.drain();check(editors(box.getDisplayableView()).size()==1&&h.getInlineTextInputEditor()==boxEditor,"TextBox repeated presentation and styling keep one native editor");}
  show(d,canvas);show(d,twins);exact(twins,sameA,sameB);h.clear();ContextHolder.host=old;System.out.println("Native Form/Item lifecycle: "+checks+" checks");return checks;
 }
}'''
