package com.nokia.ultra;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.provider.*;
import android.widget.*;
import org.json.*;

/** Android delegates own their permissions and confirm any outgoing action. */
public final class AndroidBridge {
    private final Activity activity;
    private final android.content.SharedPreferences store;
    public AndroidBridge(Activity a) { activity=a; store=a.getSharedPreferences("ultra",0); }
    public void launch(String action) {
        Intent i=null;
        switch(action) {
            case "拨号": i=new Intent(Intent.ACTION_DIAL,Uri.parse("tel:")); break;
            case "写新信息": i=new Intent(Intent.ACTION_SENDTO,Uri.parse("smsto:")); break;
            case "信息": i=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING); break;
            case "名片夹": i=new Intent(Intent.ACTION_VIEW,ContactsContract.Contacts.CONTENT_URI); break;
            case "新建联系人": i=new Intent(Intent.ACTION_INSERT,ContactsContract.Contacts.CONTENT_URI); break;
            case "照相": i=new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA); break;
            case "相册": i=new Intent(Intent.ACTION_VIEW).setType("image/*"); break;
            case "播放器": case "音乐": i=new Intent(Intent.ACTION_GET_CONTENT).setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE); activity.startActivityForResult(Intent.createChooser(i,"选择音乐"),101); return;
            case "视频": i=new Intent(Intent.ACTION_GET_CONTENT).setType("video/*").addCategory(Intent.CATEGORY_OPENABLE); activity.startActivityForResult(Intent.createChooser(i,"选择视频"),102); return;
            case "文件管理": case "存储卡": i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE); activity.startActivityForResult(Intent.createChooser(i,"选择文件"),103); return;
            case "浏览器": address(); return;
            case "日历": i=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR); break;
            case "新建日程": i=new Intent(Intent.ACTION_INSERT,CalendarContract.Events.CONTENT_URI); break;
            case "蓝牙": i=new Intent(Settings.ACTION_BLUETOOTH_SETTINGS); break;
            case "连接管理": case "网络电话": i=new Intent(Settings.ACTION_WIFI_SETTINGS); break;
            case "设备管理": i=new Intent(Settings.ACTION_SETTINGS); break;
            case "情景模式": i=new Intent(Settings.ACTION_SOUND_SETTINGS); break;
            case "显示": i=new Intent(Settings.ACTION_DISPLAY_SETTINGS); break;
            case "日期和时间": i=new Intent(Settings.ACTION_DATE_SETTINGS); break;
            case "定位": case "导航仪": case "标记": i=new Intent(Intent.ACTION_VIEW,Uri.parse("geo:0,0?q=")); break;
            case "程序管理": i=new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS); break;
            case "闹钟": case "时钟": i=new Intent(AlarmClock.ACTION_SHOW_ALARMS); break;
            case "录音器": i=new Intent(MediaStore.Audio.Media.RECORD_SOUND_ACTION); break;
            case "备忘录": notes(); return;
            case "计算器": calculator(); return;
            case "数据线": i=new Intent(Settings.ACTION_SETTINGS); break;
            case "红外": notice("红外","需要设备红外硬件；本版本未实现红外协议。可在蓝牙功能中使用 Android 蓝牙设置。"); return;
            case "Flash播...": case "RealPlyr.": launch("视频"); return;
            case "PTT": case "聊天室": launch("信息"); return;
            case "同步处理": i=new Intent(Settings.ACTION_SYNC_SETTINGS); break;
            case "SIS / Java": notice("SIS / Java","预留后续兼容入口。本版本不执行 SIS、SISX、JAR 或 JAD 文件。"); return;
            default: notice(action,"此项需要 Android 对应的系统应用。请从工具或连接功能选择具体功能。"); return;
        }
        start(i);
    }
    public void start(Intent i) {
        try { activity.startActivity(i); } catch (ActivityNotFoundException | SecurityException e) { notice("无法打开","此设备没有可处理此功能的应用，或系统限制了访问。请先安装对应应用或在系统设置中授权。"); }
    }
    public void address() {
        EditText input=new EditText(activity); input.setSingleLine(); input.setHint("https://example.com"); input.setInputType(17);
        new AlertDialog.Builder(activity).setTitle("打开网址").setView(input).setNegativeButton("取消",null).setPositiveButton("打开",(d,w)->{String s=input.getText().toString().trim(); if(!s.contains("://"))s="https://"+s;Uri u=Uri.parse(s);if("https".equals(u.getScheme())||"http".equals(u.getScheme()))start(new Intent(Intent.ACTION_VIEW,u));else notice("网址错误","仅支持 http 或 https 网址。");}).show();
    }
    private JSONArray savedNotes() { try{return new JSONArray(store.getString("notes","[]"));}catch(JSONException e){return new JSONArray();} }
    private void notes() {
        JSONArray data=savedNotes(); String[] titles=new String[data.length()+1]; titles[0]="＋ 新建备忘录"; for(int j=0;j<data.length();j++)titles[j+1]=data.optString(j).replace('\n',' ');
        new AlertDialog.Builder(activity).setTitle("备忘录 · "+data.length()+" 条").setItems(titles,(d,index)->{if(index==0)editNote(-1,"");else {String note=data.optString(index-1);new AlertDialog.Builder(activity).setTitle("备忘录").setMessage(note).setPositiveButton("编辑",(a,b)->editNote(index-1,note)).setNeutralButton("删除",(a,b)->{JSONArray updated=new JSONArray();for(int k=0;k<data.length();k++)if(k!=index-1)updated.put(data.optString(k));store.edit().putString("notes",updated.toString()).apply();notes();}).setNegativeButton("关闭",null).show();}}).setNegativeButton("返回",null).show();
    }
    private void editNote(int index,String text){EditText e=new EditText(activity);e.setMinLines(4);e.setText(text);new AlertDialog.Builder(activity).setTitle("编辑备忘录").setView(e).setNegativeButton("取消",null).setPositiveButton("保存",(a,b)->{String s=e.getText().toString().trim();if(s.isEmpty())return;JSONArray data=savedNotes();try{if(index<0)data.put(s);else data.put(index,s);store.edit().putString("notes",data.toString()).apply();}catch(JSONException ignored){}notes();}).show();}
    private void calculator(){EditText e=new EditText(activity);e.setHint("例如 (12+3)*4/2");new AlertDialog.Builder(activity).setTitle("计算器").setView(e).setNegativeButton("返回",null).setPositiveButton("计算",(d,w)->{try{double result=Expression.evaluate(e.getText().toString());notice("计算结果",e.getText()+" = "+result);}catch(IllegalArgumentException ex){notice("无法计算",ex.getMessage());}}).show();}
    public void notice(String title,String msg){new AlertDialog.Builder(activity).setTitle(title).setMessage(msg).setPositiveButton("确定",null).show();}
    /** Deterministic expression parser, also tested as plain Java. */
    static final class Expression {
        final String source; int pos;
        Expression(String s){source=s.replace(" ","").replace('×','*').replace('÷','/');}
        static double evaluate(String s){Expression e=new Expression(s);double v=e.sum();if(e.pos!=e.source.length()||Double.isNaN(v)||Double.isInfinite(v))throw new IllegalArgumentException("请输入有效算式，除数不能为零。");return v;}
        boolean take(char ch){if(pos<source.length()&&source.charAt(pos)==ch){pos++;return true;}return false;}
        double sum(){double v=product();while(true){if(take('+'))v+=product();else if(take('-'))v-=product();else return v;}}
        double product(){double v=value();while(true){if(take('*'))v*=value();else if(take('/')){double b=value();if(b==0)throw new IllegalArgumentException("除数不能为零。");v/=b;}else return v;}}
        double value(){if(take('+'))return value();if(take('-'))return -value();if(take('(')){double v=sum();if(!take(')'))throw new IllegalArgumentException("缺少右括号。");return v;}int begin=pos;while(pos<source.length()&&(Character.isDigit(source.charAt(pos))||source.charAt(pos)=='.'))pos++;try{return Double.parseDouble(source.substring(begin,pos));}catch(Exception e){throw new IllegalArgumentException("请输入数字和 + - * / 括号。");}}
    }
}
