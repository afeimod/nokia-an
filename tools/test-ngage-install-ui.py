#!/usr/bin/env python3
"""Run the actual MainActivity install UI methods with queued service/UI doubles.

Only this new test is maintained here. MainActivity bodies are extracted verbatim;
Android widgets, package staging/install engines and worker/handler queues are host
boundaries. This checks UI routing and callback timing, not Android/JNI installation.
Run: python3 tools/test-ngage-install-ui.py
"""
from pathlib import Path
import hashlib

from host_input_test_support import block, run_java

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / 'app/src/main/java/com/nokia/ultra/MainActivity.java').read_text()
SIGNATURES = (
    'private void installationCenter()',
    'private void continueNgageInstall()',
    'private void performInstall(DeviceServices.Row row)',
)
METHODS = '\n\n'.join(block(SOURCE, signature) for signature in SIGNATURES)

JAVA = r'''
import java.io.*;
import java.nio.file.*;
import java.util.*;

class MainActivity {
 static final class DeviceServices {
  static final class Row {final String title,detail,key;Row(String t,String d,String k){title=t;detail=d;key=k;}}
 }
 static final class InstallPackagePolicy {
  enum Kind {SIS, NGAGE2, NGAGE_CARD}
  static final int NGAGE_INSTALLER_UID=0x20007B38,NGAGE_CLIENT_UID=0x20003B78;
 }
 static final class Queue {
  final ArrayDeque<Runnable> pending=new ArrayDeque<>();
  void execute(Runnable r){pending.add(r);}void post(Runnable r){pending.add(r);}
  void drain(){while(!pending.isEmpty())pending.remove().run();}
 }
 static final class Label {String text="";void setText(String s){text=s;}}
 static final class Handset {boolean qd,e71;boolean isQd(){return qd;}boolean isE71(){return e71;}}
 interface RowAction {void accept(DeviceServices.Row row);}
 static final class EkaRuntime {
  interface Progress {void update(String stage,long done,long total);}
  static final class App {int uid=InstallPackagePolicy.NGAGE_INSTALLER_UID;String title="installer";}
  static final class InstallResult {
   final InstallPackagePolicy.Kind kind;final String message;final boolean requiresClientLaunch=false;final int clientUid=0;
   InstallResult(InstallPackagePolicy.Kind k,String m){kind=k;message=m;}
  }
  final MainActivity host;int prepares,installs,pendingReads;boolean fail;InstallPackagePolicy.Kind kind=InstallPackagePolicy.Kind.NGAGE2;
  EkaRuntime(MainActivity h){host=h;}
  void prepare(Progress p)throws IOException{prepares++;if(fail)throw new IOException("boundary failure");p.update("准备",0,1);}
  List<File> pendingNgage2Packages()throws IOException{pendingReads++;File[] files=host.inbox.listFiles();return files==null?Collections.emptyList():Arrays.asList(files);}
  InstallResult installAuto(File source,Progress p)throws IOException{
   installs++;Test.check(source.isFile(),"runtime receives staged payload");
   Test.check(Arrays.equals(Files.readAllBytes(source.toPath()),Test.PAYLOAD),"staged package bytes reach install boundary");
   if(kind==InstallPackagePolicy.Kind.NGAGE2){
    Files.copy(source.toPath(),new File(host.inbox,source.getName()).toPath());
    p.update("N-Gage2 安装包已复制",1,1);
    return new InstallResult(kind,"安装包已复制，请手动打开 N-Gage 游戏平台；复制不代表安装完成");
   }
   return new InstallResult(kind,"SIS 安装完成");
  }
  App continueNgage2Installation(){throw new AssertionError("forbidden automatic continue/launch adapter");}
  void launch(int uid){throw new AssertionError("forbidden automatic runtime launch");}
 }
 final File root,inbox;final Queue worker=new Queue(),handler=new Queue();final Handset handset=new Handset();final Label title=new Label();
 EkaRuntime eka=new EkaRuntime(this);boolean runtimePackageBusy,installedCatalogDestroyed,destroyed,finishing,nativeRunning,javaRunning,nativeClosePending,javaClosePending,allowed=true;
 int pageEpoch,invalidations,managerOpens,javaInstalls,stages,clears,chooseCalls,launches;String pageName="安装程序",noticeTitle,noticeText,sheetTitle,sheetText,text;
 String[] sheetLabels;Runnable[] sheetActions;List<DeviceServices.Row> rows;RowAction rowAction;
 MainActivity()throws IOException{root=Files.createTempDirectory("ngage-install-ui-").toFile();inbox=new File(root,"inbox");if(!inbox.mkdirs())throw new IOException("inbox");}
 boolean canModifyGamePackages(String s){return allowed;}
 boolean isDestroyed(){return destroyed;}boolean isFinishing(){return finishing;}
 void list(String name,List<DeviceServices.Row> r,RowAction a,Runnable refresh){rows=r;rowAction=a;pageName=name;}
 void foot(String a,Runnable b,String c,Runnable d){}void accept(){}void back(){}
 void push(Runnable action){action.run();}void fileRoots(String s){}void chooseInstallPackage(){chooseCalls++;}
 int phonePickerCalls;void chooseInstallPackageFromPhone(){phonePickerCalls++;}
 void notice(String t,String s){noticeTitle=t;noticeText=s;}
 void sheetContent(String t,String s,String[] labels,Runnable[] actions){sheetTitle=t;sheetText=s;sheetLabels=labels;sheetActions=actions;}
 void dismissOverlay(){}void base(String s,Runnable redraw){pageName=s;pageEpoch++;}void textPage(String s){text=s;}
 void installPackage(DeviceServices.Row r){pageName="安装程序";pageEpoch++;}
 void invalidateInstalledApps(){invalidations++;}void runtimeManager(){managerOpens++;pageName="游戏";pageEpoch++;}
 String errorText(Throwable e){return e.getMessage();}
 File stagePackage(DeviceServices.Row row)throws IOException{
  stages++;File dir=new File(root,"staged-"+stages);if(!dir.mkdirs())throw new IOException("stage");
  File file=new File(dir,row.title);Files.copy(Path.of(row.key),file.toPath());return file;
 }
 String installJava(File file)throws IOException{javaInstalls++;Test.check(Arrays.equals(Files.readAllBytes(file.toPath()),Test.PAYLOAD),"Java receives staged payload");return "Java 安装完成";}
 void clearStaged(File dir){clears++;for(File file:Objects.requireNonNull(dir.listFiles()))if(!file.delete())throw new AssertionError("stage child cleanup");if(!dir.delete())throw new AssertionError("stage cleanup");}
 void startSymbian(int uid,String name){launches++;throw new AssertionError("forbidden automatic startSymbian");}
 void startJava(String path,String title){launches++;throw new AssertionError("forbidden automatic startJava");}
 void showInstallCenter(){installationCenter();}void checkPending(){continueNgageInstall();}void install(DeviceServices.Row row){performInstall(row);}
 __METHODS__
}

public class Test {
 static int checks,contracts;
 static final byte[] PAYLOAD={0,17,42,(byte)255,10};
 interface Case {void run()throws Exception;}
 static void check(boolean v,String why){checks++;if(!v)throw new AssertionError(why);}
 static void run(String name,Case c)throws Exception{c.run();contracts++;System.out.println("PASS "+name);}
 static MainActivity.DeviceServices.Row source(MainActivity h,String name)throws IOException{
  File file=new File(h.root,name);Files.write(file.toPath(),PAYLOAD);return new MainActivity.DeviceServices.Row(name,"",file.getPath());
 }
 static void choose(MainActivity h,String key){h.rowAction.accept(h.rows.stream().filter(r->r.key.equals(key)).findFirst().orElseThrow());}
 static void begin(MainActivity h,MainActivity.DeviceServices.Row row){h.install(row);check(h.runtimePackageBusy,"busy set before worker");check(h.stages==0&&h.worker.pending.size()==1,"install stays on worker boundary");}
 static void finish(MainActivity h){h.worker.drain();check(h.runtimePackageBusy,"busy remains until UI completion");h.handler.drain();check(!h.runtimePackageBusy,"UI completion clears busy");check(h.launches==0,"no guest launch");}
 static void copied(MainActivity h,String name)throws IOException{
  check(h.eka.prepares==1&&h.eka.installs==1&&h.javaInstalls==0,"NG2 uses native copy boundary once");
  check(Arrays.equals(Files.readAllBytes(new File(h.inbox,name).toPath()),PAYLOAD),"pending copy survives staging cleanup");
  check(h.clears==1&&!new File(h.root,"staged-1").exists(),"staging cleaned after copy");
  check(h.invalidations==1,"completion invalidates catalogue once");
  check("N-Gage 安装包已复制".equals(h.sheetTitle),"NG2 title reports copied rather than installed");
  check(h.sheetText.contains("手动打开")&&h.sheetText.contains("复制不代表安装完成"),"copy message preserves manual platform instruction");
  check(Arrays.equals(h.sheetLabels,new String[]{"知道了"})&&h.sheetActions.length==1,"only acknowledgement offered, no launch action");
 }
 public static void main(String[] args)throws Exception{
  run("installation center offers manual pending check and no eager service/launch",()->{
   MainActivity h=new MainActivity();h.showInstallCenter();
   check(h.rows.size()==6,"5320 installation menu entries");
   check(h.rows.stream().filter(r->r.key.equals("ngage")).findFirst().orElseThrow().detail.contains("手动打开"),"NG2 entry explains manual open");
   check(h.rows.stream().filter(r->r.key.equals("continue-ngage")).findFirst().orElseThrow().title.contains("待安装包"),"continue entry is inventory");
   check(h.worker.pending.isEmpty()&&h.eka.prepares==0&&h.eka.pendingReads==0,"showing menu has no runtime side effects");
   choose(h,"help");check(h.noticeText.contains("手动打开")&&h.noticeText.contains("复制不代表安装完成"),"help distinguishes copy and manual install");
   choose(h,"ngage");check(h.chooseCalls==1,"NG2 selection chooses file without launching");
   choose(h,"phone-picker");check(h.phonePickerCalls==1&&h.chooseCalls==1,"separate Android file picker");
   h.handset.qd=true;h.showInstallCenter();check(h.rows.size()==5&&h.rows.stream().noneMatch(r->r.key.equals("continue-ngage")),"QD menu excludes NG2 continuation");
   h.handset.qd=false;h.handset.e71=true;h.showInstallCenter();
   check(h.rows.size()==3&&h.rows.stream().noneMatch(r->r.title.contains("N-Gage")),"E72i menu excludes all N-Gage actions");
   check(h.pageName.equals("安装 SIS / Java"),"E72i installation title omits N-Gage");
  });
  run("NG2 foreground copy acknowledgement never launches",()->{
   MainActivity h=new MainActivity();begin(h,source(h,"game.n-gage"));finish(h);copied(h,"game.n-gage");
   check(h.managerOpens==0,"NG2 foreground does not auto-open games folder");h.sheetActions[0].run();
   check(h.rows!=null&&h.pageName.equals("安装 SIS / Java / N-Gage"),"foreground acknowledgement returns installation center");
   check(h.launches==0&&h.worker.pending.isEmpty(),"acknowledgement does not enqueue launch/importer");
  });
  for(String destination:new String[]{"其他页面","游戏"})run("NG2 switched-page copy notification: "+destination,()->{
   MainActivity h=new MainActivity();begin(h,source(h,"switched.n-gage"));h.worker.drain();
   h.pageEpoch++;h.pageName=destination;String saved=destination;h.handler.drain();copied(h,"switched.n-gage");
   check(!h.runtimePackageBusy&&h.launches==0,"switched completion unlocks without launch");
   check(h.managerOpens==(saved.equals("游戏")?1:0),"existing games-page refresh behavior retained");
   h.sheetActions[0].run();check(h.pageName.equals(saved)&&h.rows==null,"stale acknowledgement preserves current page");
  });
  run("pending check counts only, including zero and switched page",()->{
   for(int count:new int[]{0,2}){
    MainActivity h=new MainActivity();for(int i=0;i<count;i++)Files.write(new File(h.inbox,"pending"+i+".n-gage").toPath(),PAYLOAD);
    h.showInstallCenter();choose(h,"continue-ngage");check(h.runtimePackageBusy&&h.eka.pendingReads==0,"pending check deferred to worker");finish(h);
    check(h.eka.prepares==1&&h.eka.pendingReads==1&&h.eka.installs==0&&h.stages==0,"pending count never installs or stages");
    check(h.noticeTitle.equals("N-Gage 待安装包")&&h.noticeText.contains(count+" 个待安装包"),"pending notice reports actual inventory count");
    check(h.noticeText.contains(count==0?"请先复制":"请手动打开"),"pending instruction matches inventory");
    check(h.sheetActions==null&&h.managerOpens==0&&h.invalidations==0,"pending check has no launch or install completion controls");
   }
   MainActivity h=new MainActivity();h.checkPending();h.worker.drain();h.pageEpoch++;h.pageName="其他页面";h.handler.drain();
   check(!h.runtimePackageBusy&&h.noticeTitle==null&&h.pageName.equals("其他页面"),"switched pending check does not replace page with stale notice");
  });
  for(String extension:new String[]{"sis","jar","jad"})run(extension+" completion preserves folder and close actions",()->{
   MainActivity h=new MainActivity();h.eka.kind=MainActivity.InstallPackagePolicy.Kind.SIS;
   begin(h,source(h,"game."+extension));finish(h);
   check(h.eka.installs==(extension.equals("sis")?1:0)&&h.javaInstalls==(extension.equals("sis")?0:1),"SIS versus Java boundary dispatch");
   check(h.invalidations==1&&h.clears==1,"normal install refreshes catalogue and cleans staging");
   check("安装完成".equals(h.sheetTitle)&&Arrays.equals(h.sheetLabels,new String[]{"打开游戏文件夹","关闭"}),"existing completion controls unchanged");
   Runnable open=h.sheetActions[0],close=h.sheetActions[1];open.run();check(h.managerOpens==1&&h.pageName.equals("游戏"),"open action opens folder without guest launch");
   close.run();check(h.pageName.equals("安装程序")&&h.launches==0,"close returns package page");
   MainActivity switched=new MainActivity();switched.eka.kind=MainActivity.InstallPackagePolicy.Kind.SIS;begin(switched,source(switched,"other."+extension));
   switched.pageEpoch++;switched.pageName="游戏";finish(switched);check(switched.managerOpens==1&&switched.sheetTitle==null,"switched normal install refreshes games without stale completion sheet");
  });
  run("guards and failure cannot trigger launch",()->{
   MainActivity blocked=new MainActivity();blocked.allowed=false;blocked.install(source(blocked,"blocked.n-gage"));blocked.checkPending();
   check(!blocked.runtimePackageBusy&&blocked.worker.pending.isEmpty(),"package guard prevents async work");
   MainActivity h=new MainActivity();h.eka.fail=true;begin(h,source(h,"bad.n-gage"));finish(h);
   check("安装失败".equals(h.noticeTitle)&&h.noticeText.equals("boundary failure")&&h.sheetActions==null,"failure preserves error notice without success controls");
   check(h.clears==1&&h.invalidations==1,"failed install cleanup and invalidation retained");
   MainActivity dead=new MainActivity();begin(dead,source(dead,"dead.n-gage"));dead.worker.drain();dead.destroyed=true;dead.handler.drain();
   check(!dead.runtimePackageBusy&&dead.sheetTitle==null&&dead.invalidations==0,"destroyed activity ignores completion after clearing busy");
  });
  System.out.println("N-Gage install UI: "+contracts+" contracts, "+checks+" checks passed (actual methods; queued worker/UI boundaries; no Android/JNI claim)");
 }
}
'''.replace('__METHODS__', METHODS)

print('MainActivity source SHA-256: ' + hashlib.sha256(SOURCE.encode()).hexdigest(), flush=True)
run_java(JAVA, prefix='nokia-ngage-install-ui-')
