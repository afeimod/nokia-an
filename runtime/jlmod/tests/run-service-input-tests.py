#!/usr/bin/env python3
"""JVM regression for actual JL-Mod payment, event queue, text model and HTTP classes.
Android views/Looper are deterministic thread-checking doubles, not device rendering.
"""
from pathlib import Path
import os
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / 'src/java'
JDK = Path(os.environ.get('NOKIA_TEST_JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
STUBS = {
'android/os/Looper.java': '''package android.os;
public final class Looper { static final Looper MAIN=new Looper(); public static Thread ui=Thread.currentThread(); public static Looper getMainLooper(){return MAIN;} public static Looper myLooper(){return Thread.currentThread()==ui?MAIN:null;} }''',
'android/util/Log.java': '''package android.util; public class Log { public static int e(String t,String m,Throwable e){e.printStackTrace();return 0;} }''',
'android/content/Context.java': 'package android.content; public class Context {}',
'android/text/InputType.java': '''package android.text; public class InputType { public static final int TYPE_CLASS_NUMBER=2,TYPE_CLASS_PHONE=3,TYPE_CLASS_TEXT=1,TYPE_NUMBER_FLAG_DECIMAL=8192,TYPE_NUMBER_FLAG_SIGNED=4096,TYPE_TEXT_FLAG_CAP_SENTENCES=16384,TYPE_TEXT_FLAG_CAP_WORDS=8192,TYPE_TEXT_FLAG_NO_SUGGESTIONS=524288,TYPE_TEXT_VARIATION_EMAIL_ADDRESS=32,TYPE_TEXT_VARIATION_URI=16,TYPE_NUMBER_VARIATION_PASSWORD=16,TYPE_TEXT_VARIATION_PASSWORD=128; }''',
'android/text/Editable.java': '''package android.text; public interface Editable extends CharSequence {}''',
'android/text/TextWatcher.java': '''package android.text; public interface TextWatcher { void beforeTextChanged(CharSequence s,int a,int b,int c);void onTextChanged(CharSequence s,int a,int b,int c);void afterTextChanged(Editable e); }''',
'android/text/InputFilter.java': '''package android.text; public interface InputFilter { class LengthFilter implements InputFilter { public final int max; public LengthFilter(int n){max=n;} } }''',
'android/text/method/PasswordTransformationMethod.java': '''package android.text.method; public class PasswordTransformationMethod { static final PasswordTransformationMethod INSTANCE=new PasswordTransformationMethod();public static PasswordTransformationMethod getInstance(){return INSTANCE;} }''',
'android/widget/EditText.java': '''package android.widget;
import android.content.Context;import android.text.*;import java.util.*;
public class EditText { public String text="";public int selection,type;public Object transform;public boolean enabled=true;public InputFilter[] filters={};public List<TextWatcher> watchers=new ArrayList<>();
public EditText(Context c){} void ui(){if(Thread.currentThread()!=android.os.Looper.ui)throw new AssertionError("View mutation outside UI");}
public void setText(CharSequence s){ui();String t=s.toString();for(InputFilter f:filters)if(f instanceof InputFilter.LengthFilter)t=t.substring(0,Math.min(t.length(),((InputFilter.LengthFilter)f).max));text=t;selection=Math.min(selection,t.length());final String value=t;Editable e=new Editable(){public int length(){return value.length();}public char charAt(int i){return value.charAt(i);}public CharSequence subSequence(int a,int b){return value.substring(a,b);}public String toString(){return value;}};for(TextWatcher w:watchers)w.afterTextChanged(e);}
public CharSequence getText(){return text;}public int length(){return text.length();}public void setSelection(int n){ui();selection=n;onSelectionChanged(n,n);}protected void onSelectionChanged(int a,int b){}public int getSelectionEnd(){return selection;}public void setFilters(InputFilter[] f){ui();filters=f;}public void setInputType(int n){ui();type=n;}public void setSingleLine(boolean b){ui();}public void setMaxLines(int n){ui();}public void setHorizontallyScrolling(boolean b){ui();}public void setEnabled(boolean b){ui();enabled=b;}public void setTransformationMethod(Object o){ui();transform=o;}public void addTextChangedListener(TextWatcher w){ui();watchers.add(w);}
}''',
'androidx/appcompat/widget/AppCompatEditText.java': '''package androidx.appcompat.widget;public class AppCompatEditText extends android.widget.EditText {public AppCompatEditText(android.content.Context c){super(c);} }''',
'javax/microedition/lcdui/ViewHandler.java': '''package javax.microedition.lcdui;import java.util.*;public class ViewHandler {static final Queue<Runnable> q=new java.util.concurrent.ConcurrentLinkedQueue<>();public static void postEvent(Runnable r){q.add(r);}static void drain(){Runnable r;while((r=q.poll())!=null)r.run();}}''',
'javax/microedition/lcdui/TextField.java': '''package javax.microedition.lcdui;public class TextField {public static final int ANY=0,EMAILADDR=1,NUMERIC=2,PHONENUMBER=3,URL=4,DECIMAL=5,CONSTRAINT_MASK=65535,PASSWORD=65536,UNEDITABLE=131072,SENSITIVE=262144,NON_PREDICTIVE=524288,INITIAL_CAPS_WORD=1048576,INITIAL_CAPS_SENTENCE=2097152;}''',
'javax/microedition/lcdui/Item.java': '''package javax.microedition.lcdui;public class Item {int changes;void postStateChanged(){changes++;}}''',
'javax/microedition/shell/MicroActivity.java': '''package javax.microedition.shell;public class MicroActivity {public int prepared;public void prepareInlineTextInput(android.widget.EditText e){prepared++;}public void toast(int n){} }''',
'javax/microedition/util/ContextHolder.java': '''package javax.microedition.util;public class ContextHolder {public static final javax.microedition.shell.MicroActivity HOST=new javax.microedition.shell.MicroActivity();public static javax.microedition.shell.MicroActivity getActivity(){return HOST;}}''',
'ru/playsoftware/j2meloader/R.java': '''package ru.playsoftware.j2meloader;public class R {public static class string {public static final int jlmod_msg_immediate_mode_disabled=1;}}''',
}
TEST = r'''package javax.microedition.lcdui;
import android.content.Context;import android.widget.EditText;import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.*;import javax.microedition.lcdui.event.*;import com.nokia.mid.payment.*;
public class ServiceInputRegression {
 static int checks;static void check(boolean v,String message){checks++;if(!v)throw new AssertionError(message);}
 static void worker(Runnable r)throws Exception {AtomicReference<Throwable> error=new AtomicReference<>();Thread t=new Thread(()->{try{r.run();}catch(Throwable e){error.set(e);}});t.start();t.join(2000);check(!t.isAlive(),"worker returned");if(error.get()!=null)throw new AssertionError(error.get());}
 static void text()throws Exception {
  TextFieldImpl field=new TextFieldImpl();field.setMaxSize(20);field.setConstraints(TextField.PASSWORD);field.setString("secret");Item item=new Item();EditText view=field.getView(new Context(),item);
  check(view.transform!=null,"password mask");check((view.type&128)!=0,"password input type");check(javax.microedition.util.ContextHolder.HOST.prepared==1,"dynamic field host registration");
  worker(()->{field.setConstraints(TextField.ANY);field.setMaxSize(4);field.setString("name");});
  check(field.getString().equals("name"),"model update immediate");ViewHandler.drain();check(view.text.equals("name"),"UI queued update");check(view.transform==null,"password mask cleared");check(item.changes==0,"programmatic change not user item callback");
  view.setText("alice");check(view.text.equals("alic")&&field.getString().equals("alic"),"user input filtered and reflected");check(item.changes==1,"one actual user callback");view.setSelection(3);check(field.getCaretPosition()==3,"caret snapshot");
  worker(()->field.setMaxSize(2));check(field.getString().equals("al"),"max shrink truncates model before UI");ViewHandler.drain();check(view.text.equals("al"),"max shrink truncates UI");
  field.clearScreenView();view.setText("x");check(field.getString().equals("al"),"detached watcher cannot corrupt model");EditText second=field.getView(new Context(),item);check(second.text.equals("al")&&second.getSelectionEnd()==2,"recreated field retains text and clamped model caret");
  field.setString(null);field.insert("b",-20);field.insert("c",500);check(field.getString().equals("bc"),"MIDP insertion clamps");
  boolean rejected=false;try{field.delete(0,-1);}catch(IndexOutOfBoundsException e){rejected=true;}check(rejected,"invalid deletion rejected");
  rejected=false;try{field.setConstraints(6);}catch(IllegalArgumentException e){rejected=true;}check(rejected,"invalid constraint rejected");
 }
 static class Listener implements IAPClientPaymentListener {
  final BlockingQueue<String> calls=new LinkedBlockingQueue<>();volatile Thread thread; volatile boolean block;final CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
  void receive(String kind,int status,Object result){thread=Thread.currentThread();check(status==SERVICE_UNAVAILABLE,"unsupported service status");check(result==null,"no receipt/entitlement");calls.add(kind);if(block && kind.equals("purchase")){entered.countDown();try{release.await(2,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError(e);}}}
  public void productDataReceived(int s,IAPClientProductData d){receive("product",s,d);}public void productDataListReceived(int s,IAPClientProductData[] d){receive("list",s,d);}public void purchaseCompleted(int s,String d){receive("purchase",s,d);}public void restorationCompleted(int s,String d){receive("restore",s,d);}public void restorableProductsReceived(int s,IAPClientProductData[] d){receive("restorable",s,d);}public void userAndDeviceDataReceived(int s,IAPClientUserAndDeviceData d){receive("user",s,d);}
 }
 static void payment()throws Exception {
  IAPClientPaymentManager.resetRuntime();IAPClientPaymentManager m=IAPClientPaymentManager.getIAPClientPaymentManager();check(m.purchaseProduct("p",0)==IAPClientPaymentManager.GENERAL_FAIL,"no listener fails negative");Listener l=new Listener();IAPClientPaymentManager.setIAPClientPaymentListener(l);
  check(m.purchaseProduct(null,0)==IAPClientPaymentManager.NULL_INPUT_PARAMETER,"null purchase negative");check(m.getProductData((String[])null)==IAPClientPaymentManager.NULL_INPUT_PARAMETER,"null products negative");
  java.util.List<java.util.function.IntSupplier> requests=Arrays.asList(()->m.getProductData("p"),()->m.getProductData(new String[]{"p"}),()->m.purchaseProduct("p",0),()->m.restoreProduct("p",0),()->m.getRestorableProducts(0),()->m.getUserAndDeviceId(0));
  String[] expected={"product","list","purchase","restore","restorable","user"};int i=0;
  for(java.util.function.IntSupplier r:requests){check(r.getAsInt()==IAPClientPaymentManager.SUCCESS,"request accepted");check(expected[i++].equals(l.calls.poll(2,TimeUnit.SECONDS)),"exact failure callback");check(l.thread!=Thread.currentThread(),"callback not UI/caller thread");}
  l.block=true;check(m.purchaseProduct("p",0)==1,"block callback request accepted");check(l.entered.await(2,TimeUnit.SECONDS),"callback entered");
  check(m.getProductData("queued")==1,"second request queued while prior callback occupied");check(m.getProductData("busy")==IAPClientPaymentManager.PENDING_REQUEST,"single pending request");IAPClientPaymentManager.resetRuntime();l.release.countDown();
  check("purchase".equals(l.calls.poll(2,TimeUnit.SECONDS)),"blocked purchase callback recorded");check(l.calls.poll(100,TimeUnit.MILLISECONDS)==null,"reset cancels stale queued callback");check(m.purchaseProduct("p",0)<0,"reset drops listener");check(m.getDRMResourceAsStream("paid")==null,"no DRM bypass");
 }
 static void queue()throws Exception {
  EventQueue q=new EventQueue();EventQueue.setImmediate(true);q.startProcessing();CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1),tail=new CountDownLatch(1);AtomicReference<Thread> callback=new AtomicReference<>();
  q.postEvent(new SimpleEvent(){public void process(){callback.set(Thread.currentThread());entered.countDown();try{release.await(3,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError(e);}}});
  check(entered.await(2,TimeUnit.SECONDS),"queued guest started");check(callback.get()!=Thread.currentThread(),"UI immediate guest executes on event thread");
  long start=System.nanoTime();q.postEvent(new SimpleEvent(){public void process(){tail.countDown();}});check(System.nanoTime()-start<TimeUnit.SECONDS.toNanos(1),"UI post never waits for guest callback lock");
  CountDownLatch paint=new CountDownLatch(1);start=System.nanoTime();q.serviceRepaints(new SimpleEvent(){public void process(){paint.countDown();}});check(System.nanoTime()-start<TimeUnit.SECONDS.toNanos(1),"UI serviceRepaints never waits for guest callback lock");
  release.countDown();check(tail.await(2,TimeUnit.SECONDS)&&paint.await(2,TimeUnit.SECONDS),"queued callbacks complete after release");q.stopProcessing();EventQueue.setImmediate(false);
 }
 static class Http extends org.microemu.cldc.http.Connection {java.net.URLConnection raw(){return cn;}}
 static void http()throws Exception {Http h=new Http();h.openConnection("http://127.0.0.1:9/test",3,false);check(h.raw().getConnectTimeout()==15000,"HTTP finite connect timeout");check(h.raw().getReadTimeout()==30000,"HTTP finite read timeout even legacy no-timeouts flag");check(!((java.net.HttpURLConnection)h.raw()).getInstanceFollowRedirects(),"MIDP redirect policy unchanged");h.close();}
 public static void main(String[] args)throws Exception {android.os.Looper.getMainLooper();text();payment();queue();http();System.out.println("Service/input regression passed: "+checks+" checks");}
}
'''

def main():
    with tempfile.TemporaryDirectory(prefix='jlmod-service-input-') as temporary:
        tmp = Path(temporary)
        sources = []
        for name, content in STUBS.items():
            path = tmp / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content)
            sources.append(str(path))
        test = tmp / 'javax/microedition/lcdui/ServiceInputRegression.java'
        test.write_text(TEST)
        sources.append(str(test))
        names = ['javax/microedition/lcdui/TextFieldImpl.java',
                 'javax/microedition/lcdui/event/Event.java', 'javax/microedition/lcdui/event/SimpleEvent.java',
                 'javax/microedition/lcdui/event/EventQueue.java',
                 'javax/microedition/util/LinkedList.java', 'javax/microedition/util/LinkedEntry.java',
                 'javax/microedition/util/ArrayStack.java', 'org/microemu/cldc/http/Connection.java',
                 'org/microemu/microedition/io/ConnectionImplementation.java']
        names += ['javax/microedition/media/' + n + '.java' for n in ['RuntimeAudio','Player','Controllable','Control','TimeBase','MediaException','PlayerListener']]
        names += [str(p.relative_to(SRC)) for p in (SRC / 'com/nokia/mid/payment').glob('*.java')]
        names += ['javax/microedition/io/' + n + '.java' for n in ['Connection', 'InputConnection', 'OutputConnection', 'StreamConnection', 'ContentConnection', 'HttpConnection']]
        sources += [str(SRC / name) for name in names]
        subprocess.run([str(JDK / 'bin/javac'), '-d', str(tmp / 'classes')] + sources, check=True)
        subprocess.run([str(JDK / 'bin/java'), '-cp', str(tmp / 'classes'), 'javax.microedition.lcdui.ServiceInputRegression'], check=True, timeout=20)

if __name__ == '__main__':
    main()
