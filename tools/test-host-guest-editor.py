#!/usr/bin/env python3
"""Execute the production single-pane native guest editor against observable UI boundaries.

These are behavior tests of extracted Java methods, not Android IME/device rendering tests.
"""
from host_input_test_support import host_source, run_java

JAVA = host_source() + r'''
public class Test {
 static int checks;static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
 static class Reply implements MainActivity.TextResult {
  int saves,cancels;String text;boolean accept=true;
  public boolean apply(String value){saves++;text=value;return accept;}void cancel(){cancels++;}
 }
 static boolean imeAllowed(MainActivity h){return (h.window.flags&WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)==0;}
 static void clean(MainActivity h){
  check(h.overlay==null&&h.lcd.getChildCount()==0&&h.guestServiceInputWindow==null,"overlay and service identity removed");
  check(h.overlaySubmit==null&&h.overlayCancel==null&&h.overlayMenuBack==null&&h.overlayLastFocus==null,"completion/focus callbacks removed");
  check(h.formFields.isEmpty()&&h.editing==null&&h.keyboard==null&&h.keyboardComplete==null&&h.formSelection==null,"detached editor and keyboard removed from host form");
  check(!imeAllowed(h)&&h.imm.hides>0,"closing service editor hides IME and restores ALT_FOCUSABLE_IM");
  check(h.window.softInputMode==(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN),"closing restores fixed handset IME policy");
 }
 public static void main(String[] args){
  MainActivity h=new MainActivity();Reply r=new Reply();h.mrpGame=new MrpGameView();h.open("原文",r,r::cancel);
  FrameLayout window=h.overlay;EditText editor=h.editor();int resumed=h.mrpGame.resumes;
  check(editor.textSizeUnit==TypedValue.COMPLEX_UNIT_PX&&editor.textSize==19&&editor.gravity==(Gravity.TOP|Gravity.LEFT),"service editor applies native content typography and top-left text placement");
  check(h.lcd.getChildCount()==1&&h.lcd.getChildAt(0)==window&&window.getChildCount()==1,"one service overlay/pane is attached");
  check(MainActivity.editorCount(window)==1&&h.guestServiceInputWindow==window,"one actual EditText owns service request");
  check(h.keyboards==0&&h.keyboard==null&&h.keyboardComplete==null,"service editor never creates host proxy keyboard");
  check(editor.getText().equals("原文")&&editor.focused&&editor.showSoft&&h.overlayLastFocus==editor,"initial native editor keeps text, focus and native IME support");
  check(imeAllowed(h)&&h.window.softInputMode==(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN),"service enables native IME and pans without forced popup");
  check(h.imm.shows==0&&h.page.focusability==ViewGroup.FOCUS_BLOCK_DESCENDANTS,"presentation does not force keyboard and underlying form cannot steal focus");
  check(h.mrpGame.pauses==1&&h.releaseRuntime==1&&h.releaseMrp==1,"service takes exclusive runtime input");
  editor.requestFocus();editor.performClick();editor.performClick();
  check(h.editor()==editor&&MainActivity.editorCount(window)==1&&window.getChildCount()==1&&h.keyboards==0,"focus and repeated click keep the same native editor/pane");
  check(h.imm.shows==2&&h.imm.target==editor&&r.saves==0&&r.cancels==0,"explicit click asks Android IME for the actual editor without guest completion");
  editor.setText("中文直接输入");editor.setSelection(3);h.ready=false;
  Button confirm=h.button("确定");Runnable submit=h.overlaySubmit;confirm.performClick();confirm.performClick();submit.run();
  check(r.saves==1&&r.text.equals("中文直接输入")&&r.cancels==0,"native text confirms once without host pinyin gate or intermediate refill");
  check(h.mrpGame.resumes==resumed+1&&h.lcd.invalidates==1&&h.page.invalidates==1,"completion restores runtime presentation once");clean(h);

  h=new MainActivity();r=new Reply();h.open("取消",r,r::cancel);Button cancel=h.button("取消");Runnable back=h.overlayCancel;
  cancel.performClick();cancel.performClick();back.run();h.dismissOverlay();
  check(r.cancels==1&&r.saves==0,"cancel/back/duplicate close reply once");clean(h);

  h=new MainActivity();r=new Reply();r.accept=false;h.open("校验",r,r::cancel);window=h.overlay;editor=h.editor();h.button("确定").performClick();
  check(h.overlay==window&&h.editor()==editor&&r.saves==1&&r.cancels==0&&imeAllowed(h),"validation rejection keeps same editable native pane");
  r.accept=true;editor.setText("通过");h.button("确定").performClick();check(r.saves==2&&r.text.equals("通过")&&r.cancels==0,"rejected request can retry");clean(h);

  h=new MainActivity();int[] attempts={0},cancelled={0};h.open("异常",text->{if(attempts[0]++==0)throw new IllegalStateException("retry");return true;},()->cancelled[0]++);window=h.overlay;
  try{h.overlaySubmit.run();throw new AssertionError("save exception swallowed");}catch(IllegalStateException expected){}
  check(h.overlay==window&&cancelled[0]==0,"save exception retains request");h.overlaySubmit.run();check(attempts[0]==2&&cancelled[0]==0,"save exception resets completion gate");clean(h);

  h=new MainActivity();MainActivity sameWindow=h;int[] recursiveSaves={0},recursiveCancels={0};h.open("重复确认",text->{recursiveSaves[0]++;if(recursiveSaves[0]==1)sameWindow.overlaySubmit.run();return true;},()->recursiveCancels[0]++);h.overlaySubmit.run();check(recursiveSaves[0]==1&&recursiveCancels[0]==0,"submit callback reentry cannot complete same native request twice");clean(h);

  h=new MainActivity();Reply old=new Reply(),next=new Reply();h.open("旧",old,old::cancel);Button oldConfirm=h.button("确定"),oldCancel=h.button("取消");Runnable oldSubmit=h.overlaySubmit,oldBack=h.overlayCancel;
  EditText oldEditor=h.editor();h.open("新",next,next::cancel);window=h.overlay;editor=h.editor();oldEditor.setText("stale");oldSubmit.run();oldBack.run();oldConfirm.performClick();oldCancel.performClick();
  check(h.overlay==window&&h.editor()==editor&&editor.getText().equals("新")&&h.lcd.getChildCount()==1,"stale callbacks cannot close, alter or stack replacement pane");
  check(old.saves==0&&old.cancels==1&&next.saves==0&&next.cancels==0,"replacement cancels only old request once");
  h.button("确定").performClick();check(next.saves==1&&next.cancels==0,"replacement remains independently completable");clean(h);

  h=new MainActivity();MainActivity reentrant=h;Reply replacement=new Reply();int[] saved={0};
  h.open("同步切换",text->{saved[0]++;reentrant.open("回调新窗",replacement,replacement::cancel);return true;},()->{throw new AssertionError("submitted request cancelled during reentry");});
  oldSubmit=h.overlaySubmit;h.button("确定").performClick();oldSubmit.run();
  check(saved[0]==1&&h.overlay!=null&&h.editor().getText().equals("回调新窗")&&imeAllowed(h),"reentrant save preserves replacement and new IME policy");
  h.button("取消").performClick();check(replacement.cancels==1,"reentrant replacement can cancel normally");clean(h);

  h=new MainActivity();r=new Reply();h.configured("123456",r,r::cancel,e->{e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});});
  editor=h.editor();check(editor.getText().equals("1234")&&editor.inputType==android.text.InputType.TYPE_CLASS_NUMBER&&editor.showSoft,"numeric and length configuration applies to actual native editor");
  editor.performClick();editor.setText("987654");h.overlaySubmit.run();check(r.saves==1&&r.text.equals("9876"),"configured native field submits its filtered content directly");clean(h);

  h=new MainActivity();EditText underlying=new EditText(h);LinearLayout oldKeyboard=h.vertical();Runnable oldComplete=()->{};OfflinePinyinEngine pinyin=new OfflinePinyinEngine();
  h.formFields.add(underlying);h.editing=underlying;h.keyboard=oldKeyboard;h.keyboardComplete=oldComplete;h.formSelection=underlying;h.pinyin=pinyin;h.inputMode="中文";h.uppercase=true;h.calculatorKeyboard=true;
  r=new Reply();h.open("native",r,r::cancel);int underlyingFocus=underlying.focuses;check(h.formFields.size()==1&&h.editor()!=underlying&&h.keyboard==null&&h.pinyin==null,"service isolates underlying host composition");
  h.button("确定").performClick();check(h.formFields.equals(Arrays.asList(underlying))&&h.editing==underlying&&h.keyboard==oldKeyboard&&h.keyboardComplete==oldComplete&&h.formSelection==underlying,"close restores original host form/editor/keyboard completion");
  check(h.pinyin==pinyin&&h.inputMode.equals("中文")&&h.uppercase&&h.calculatorKeyboard&&underlying.focuses==underlyingFocus+1,"close restores underlying composition and selection");
  check(h.page.focusability==ViewGroup.FOCUS_AFTER_DESCENDANTS,"close restores descendant focus policy");
  System.out.println("Host native guest editor: "+checks+" checks passed (single pane, native IME, submit/cancel once, cleanup, reentry and stale callbacks)");
 }
}
'''
run_java(JAVA, prefix='nokia-host-guest-editor-')
