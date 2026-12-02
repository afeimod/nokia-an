package com.nokia.ultra;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.media.MediaPlayer;
import android.os.*;
import android.view.*;
import java.io.*;
import java.text.*;
import java.util.*;

/** Native Canvas shell. All coordinates inside the LCD use a 352 x 416 S60 viewport. */
public class MainActivity extends Activity {
    private UltraView view;
    private AndroidBridge bridge;
    private MediaPlayer player;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setFlags(1024,1024);
        getWindow().getDecorView().setSystemUiVisibility(5894);
        bridge=new AndroidBridge(this); view=new UltraView();setContentView(view);
    }
    @Override protected void onResume(){super.onResume();if(view!=null)view.resume();}
    @Override protected void onPause(){super.onPause();if(view!=null)view.pause();if(player!=null&&player.isPlaying())player.pause();}
    @Override protected void onDestroy(){if(view!=null)view.pause();if(player!=null){player.release();player=null;}super.onDestroy();}
    @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;
        if(req==101){try{if(player!=null)player.release();player=new MediaPlayer();player.setDataSource(this,data.getData());player.setOnPreparedListener(mp->{mp.start();bridge.notice("播放器","音乐正在播放。使用机身播放键暂停/继续。");});player.setOnErrorListener((mp,what,extra)->{bridge.notice("播放失败","无法解码此文件，请选择 Android 支持的音频。");return true;});player.prepareAsync();}catch(Exception e){bridge.notice("播放失败","无法打开所选音频。");}}
        else if(req==102||req==103)bridge.start(new Intent(Intent.ACTION_VIEW).setDataAndType(data.getData(),getContentResolver().getType(data.getData())).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }
    @Override public void onBackPressed(){view.back();}

    class UltraView extends View {
        final Paint p=new Paint(3);
        final Handler handler=new Handler(Looper.getMainLooper());
        final HashMap<String,Bitmap> images=new HashMap<>();
        final int INK=Color.rgb(0,23,98),WHITE=Color.WHITE;
        final ArrayDeque<Screen> history=new ArrayDeque<>();
        Screen screen=new Screen("待机",new String[0]);
        Canvas c; float scale,offsetX,offsetY;
        boolean powered,booting,running,holding,longFired,muted;
        long bootStart; String pressed="",dial=""; int shortcut=0;
        final String[] menu={"信息","名片夹","日历","影音工具","工具","连接功能","游戏","备忘录","浏览器","文件管理","帮助","SIS / Java"};
        final String[] toolItems={"程序管理","存储卡","传送","情景模式","设置","主题模式","目录","单键拨号","向导","定位","导航仪","标记"};
        final String[] connectionItems={"蓝牙","红外","数据线","调制解调","连接管理","设备管理","网络电话","PTT","聊天室","同步处理"};
        final String[] mediaItems={"多媒体","RealPlyr.","播放器","录音器","服务","Flash播..."};
        final String[] shortcuts={"日历","时钟","浏览器","信息","蓝牙","播放器"};
        final ArrayList<Point> snake=new ArrayList<>(); Random random=new Random(); Point food=new Point(12,9);int dir=1,nextDir=1,score;boolean gameOver,gameStarted;
        final Runnable ticker=new Runnable(){public void run(){if(!running)return;if(screen.title.equals("贪吃蛇")&&gameStarted&&!gameOver)stepSnake();invalidate();handler.postDelayed(this,screen.title.equals("贪吃蛇")?170:1000);}};
        final Runnable longPress=()->{if(!holding)return;longFired=true;if(pressed.equals("POWER")&&powered&&!booting)powerMenu();else if(pressed.equals("0")&&powered)bridge.launch("拨号");};
        UltraView(){super(MainActivity.this);muted=getPreferences(0).getBoolean("muted",false);setFocusable(true);setContentDescription("Nokia Ultra，方向键右侧中间方形大按键开机；方向键导航，中心确认。");
            for(String name:new String[]{"nokia-ultra-body.webp","reference-home-screen.jpg","reference-home.jpg","reference-tools.jpg","reference-media.jpg"})try(InputStream in=getAssets().open("images/"+name)){images.put(name,BitmapFactory.decodeStream(in));}catch(IOException e){throw new IllegalStateException("Missing packaged image: "+name,e);}
        }
        void resume(){if(running)return;running=true;handler.post(ticker);}
        void pause(){running=false;holding=false;handler.removeCallbacksAndMessages(null);}
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);c=canvas;c.drawColor(Color.BLACK);scale=Math.min(getWidth()/851f,getHeight()/1847f);offsetX=(getWidth()-851*scale)/2;offsetY=(getHeight()-1847*scale)/2;
            c.save();c.translate(offsetX,offsetY);c.scale(scale,scale);p.setColor(WHITE);c.drawBitmap(images.get("nokia-ultra-body.webp"),null,new Rect(0,0,851,1847),p);
            c.save();Path clip=new Path();clip.addRoundRect(new RectF(119,220,731,1028),22,22,Path.Direction.CW);c.clipPath(clip);c.translate(119,220);c.scale(612f/352,808f/416);
            if(!powered)rect(Color.BLACK,0,0,352,416);else if(booting)boot();else if(screen.title.equals("贪吃蛇"))game();else {wallpaper();if(screen.title.equals("待机"))home();else if(screen.title.equals("拨号"))dialScreen();else if(screen.title.equals("日历"))calendar();else grid();}
            c.restore();c.restore();
        }
        void rect(int color,float x,float y,float w,float h){p.setShader(null);p.setColor(color);p.setAlpha(255);c.drawRect(x,y,x+w,y+h,p);}
        void round(int color,float x,float y,float w,float h,float radius){p.setShader(null);p.setColor(color);c.drawRoundRect(x,y,x+w,y+h,radius,radius,p);}
        void text(String s,float x,float y,float size,int color,boolean bold){p.setShader(null);p.setColor(color);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));p.setTextSize(size);p.setTextAlign(Paint.Align.LEFT);c.drawText(s,x,y,p);}
        void center(String s,float x,float y,float size,int color){p.setShader(null);p.setColor(color);p.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));p.setTextSize(size);p.setTextAlign(Paint.Align.CENTER);c.drawText(s,x,y,p);p.setTextAlign(Paint.Align.LEFT);}
        void wallpaper(){boolean dark=getPreferences(0).getBoolean("dark",false);p.setShader(new LinearGradient(0,0,100,416,dark?new int[]{0xff001a4b,0xff074987,0xff197a9e}:new int[]{0xff00449b,0xff0866b8,0xff64c99b},null,Shader.TileMode.CLAMP));c.drawRect(0,0,352,416,p);p.setShader(null);p.setColor(0x30cbeaff);c.drawOval(new RectF(-12,220,169,295),p);c.drawOval(new RectF(27,260,265,376),p);c.drawOval(new RectF(155,142,335,175),p);}
        void status(String title){rect(0x22002d79,0,0,352,39);text(title,47,29,27,WHITE,false);
            for(int i=0;i<7;i++){round(WHITE,2,i*4+2,13-i,3,1);round(WHITE,338+i,i*4+2,13-i,3,1);}text("♧",18,32,17,WHITE,false);
            int level=80;Intent battery=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));if(battery!=null){int max=battery.getIntExtra("scale",100);level=max>0?battery.getIntExtra("level",80)*100/max:80;}
            p.setColor(WHITE);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1);c.drawRect(326,23,332,34,p);p.setStyle(Paint.Style.FILL);rect(WHITE,327,34-level*.1f,4,level*.1f);
        }
        void soft(String left,String right){rect(0x1266dbbf,0,377,352,39);text(left,4,407,29,INK,false);p.setTextSize(29);text(right,347-p.measureText(right),407,29,INK,false);}
        void home(){status("");String now=new SimpleDateFormat("HH:mm",Locale.CHINA).format(new Date());text(now,28,72,48,WHITE,true);text("中国移动",131,45,30,WHITE,false);text(new SimpleDateFormat("yyyy/MM/dd E",Locale.CHINA).format(new Date()),136,79,19,WHITE,false);
            rect(0x3087c7ff,0,115,352,59);for(int i=0;i<6;i++){if(shortcut==i)round(0x667fb8ee,19+i*52,118,51,51,3);smallIcon(shortcuts[i],43+i*52,141,39);}
            text("▦ 今天无日历项",4,202,22,WHITE,false);soft("信息","名片夹");}
        void grid(){status(screen.title);int base=screen.selected/12*12;for(int i=base;i<Math.min(base+12,screen.items.length);i++){int pos=i-base,col=pos%3,row=pos/3;float x=col*111+1,y=42+row*84;if(i==screen.selected)round(0x709ac9fa,x,y,109,83,4);smallIcon(screen.items[i],x+54,y+28,48);String label=screen.items[i];if(label.length()>6)label=label.substring(0,5)+"…";center(label,x+54,y+74,22,i==screen.selected?INK:WHITE);}
            rect(0x55ffffff,342,45,4,320);float ratio=Math.min(1,12f/Math.max(1,screen.items.length));round(WHITE,342,45+(screen.selected/12)*85,4,320*ratio,2);soft("选项","返回");}
        void smallIcon(String name,float x,float y,float size){String img="reference-home-screen.jpg";int index=-1;for(int j=0;j<toolItems.length;j++)if(name.equals(toolItems[j]))index=j;
            if(index<0){for(int j=0;j<connectionItems.length;j++)if(name.equals(connectionItems[j])){index=j;img="reference-tools.jpg";}}
            if(index<0){for(int j=0;j<mediaItems.length;j++)if(name.equals(mediaItems[j])){index=j;img="reference-media.jpg";}}
            if(index>=0){int col=index%3,row=index/3;Rect src=new Rect(col*111+27,46+row*84,col*111+80,96+row*84);p.setColor(WHITE);c.drawBitmap(images.get(img),src,new RectF(x-size/2,y-size/2,x+size/2,y+size/2),p);return;}
            String glyph="";int color=0xffe9c94a;
            switch(name){case "信息":glyph="✉";break;case "名片夹":glyph="▣";color=0xff75d997;break;case "日历":glyph="30";color=0xffef795c;break;case "影音工具":glyph="♫";color=0xfffd953e;break;case "工具":glyph="⚒";break;case "连接功能":glyph="↔";color=0xff79d7fe;break;case "游戏":glyph="★";color=0xff8bdd4b;break;case "备忘录":glyph="▤";break;case "浏览器":glyph="◎";color=0xff77d956;break;case "文件管理":glyph="▰";break;case "时钟":glyph="◷";color=0xffcbfbff;break;case "SIS / Java":glyph="J";color=0xffe7885e;break;default:glyph="?";color=0xff9de8ff;}
            round(0x5500205a,x-size/2+3,y-size/2+4,size,size,7);p.setShader(new LinearGradient(x,y-size/2,x+size/3,y+size/2,WHITE,color,Shader.TileMode.CLAMP));c.drawRoundRect(x-size/2,y-size/2,x+size/2,y+size/2,6,6,p);p.setShader(null);center(glyph,x,y+size*.27f,size*.72f,0xff14518d);
        }
        void boot(){long elapsed=SystemClock.uptimeMillis()-bootStart;rect(WHITE,0,0,352,416);float progress=Math.min(1,elapsed/1700f);float gap=(1-progress)*130;
            c.save();c.translate(-gap,0);hand(false,54,181);c.restore();c.save();c.translate(gap,0);hand(true,298,169);c.restore();
            if(elapsed>1600){text("NOKIA",63,295,55,0xff003b8e,true);center("CONNECTING PEOPLE",176,318,13,0xff003b8e);}
            if(elapsed>4100){booting=false;screen=new Screen("待机",new String[0]);invalidate();}else postInvalidateOnAnimation();
        }
        void hand(boolean flip,float x,float y){c.save();c.translate(x,y);if(flip)c.scale(-1,1);Path path=new Path();path.moveTo(-66,15);path.lineTo(21,3);path.cubicTo(39,-14,51,-15,66,-7);path.lineTo(107,17);path.cubicTo(120,25,111,39,101,33);path.lineTo(80,25);path.lineTo(110,45);path.cubicTo(117,53,105,61,97,54);path.lineTo(77,43);path.lineTo(96,58);path.cubicTo(100,69,88,72,80,63);path.lineTo(66,52);path.cubicTo(43,66,25,64,4,51);path.lineTo(-66,65);path.close();p.setShader(new LinearGradient(0,0,30,65,0xffefd0b8,0xffbc8d6c,Shader.TileMode.CLAMP));c.drawPath(path,p);p.setShader(null);c.restore();}
        void startBoot(){powered=true;booting=true;bootStart=SystemClock.uptimeMillis();playStartup();invalidate();}
        void playStartup(){if(muted)return;try{if(player!=null)player.release();player=new MediaPlayer();android.content.res.AssetFileDescriptor fd=getAssets().openFd("audio/startup.wav");player.setDataSource(fd.getFileDescriptor(),fd.getStartOffset(),fd.getLength());fd.close();player.prepare();player.start();}catch(IOException ignored){}}
        void open(String title,String...items){history.push(screen);screen=new Screen(title,items);invalidate();}
        void activate(){if(booting||!powered)return;if(screen.title.equals("待机")){launch(shortcuts[shortcut]);return;}if(screen.title.equals("拨号")){dialCall();return;}if(screen.title.equals("贪吃蛇")){if(gameOver||snake.isEmpty())newGame();else gameStarted=!gameStarted;invalidate();return;}if(screen.title.equals("日历")){bridge.launch("新建日程");return;}if(screen.items.length>0)launch(screen.items[screen.selected]);}
        void launch(String action){switch(action){case "主菜单":open("主菜单",menu);break;case "工具":open(action,toolItems);break;case "连接功能":open(action,connectionItems);break;case "影音工具":open(action,mediaItems);break;case "设置":open(action,"情景模式","显示","日期和时间","蓝牙","连接管理","声音开关");break;case "信息":open(action,"写新信息","收件箱");break;case "收件箱":bridge.launch("信息");break;case "多媒体":open(action,"相册","视频","照相");break;case "游戏":open(action,"贪吃蛇");break;case "贪吃蛇":open(action);snake.clear();gameStarted=false;gameOver=false;score=0;break;case "日历":open(action);break;case "主题模式":open(action,"经典蓝绿","深海蓝");break;case "经典蓝绿":case "深海蓝":getPreferences(0).edit().putBoolean("dark",action.equals("深海蓝")).apply();invalidate();break;
            case "帮助":bridge.notice("N-Gage Ultra 使用说明","方向键选择，中心确认；方向键右侧方形大键开机，长按关机。左软键选项，右软键返回。左下侧键/列表键打开菜单，橙色侧键回桌面，C 删除。数字键拨号、菜单快捷选项。\n\n通讯、文件与硬件通过 Android 应用完成。SIS / Java 暂未支持。");break;
            case "声音开关":muted=!muted;getPreferences(0).edit().putBoolean("muted",muted).apply();bridge.notice("声音",muted?"开机铃声已关闭":"开机铃声已开启");break;
            case "传送":bridge.notice(action,"在文件管理中选择文件，再使用文件所属应用的分享功能发送。");bridge.launch("文件管理");break;
            case "目录":bridge.launch("名片夹");break;case "单键拨号":showDial("");break;case "向导":launch("帮助");break;
            case "服务":bridge.launch("浏览器");break;
            case "调制解调":bridge.start(new Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS));break;
            case "PTT":case "聊天室":case "同步处理":bridge.launch(action);break;
            default:try{bridge.launch(action);}catch(ActivityNotFoundException|SecurityException e){bridge.notice("无法打开","此设备没有相应的应用或权限。");}}
            invalidate();}
        void homeKey(){if(!powered||booting)return;history.clear();screen=new Screen("待机",new String[0]);gameStarted=false;invalidate();}
        void back(){if(!powered||booting)return;if(!history.isEmpty())screen=history.pop();else homeKey();invalidate();}
        void powerMenu(){new AlertDialog.Builder(MainActivity.this).setTitle("电源").setItems(new String[]{"关机","重新启动","情景模式"},(d,i)->{if(i==0){powered=false;booting=false;history.clear();gameStarted=false;if(player!=null&&player.isPlaying())player.pause();invalidate();}else if(i==1){history.clear();startBoot();}else bridge.launch("情景模式");}).show();}
        void move(int dx,int dy){if(!powered||booting)return;if(screen.title.equals("贪吃蛇")){int nd=dx>0?1:dx<0?3:dy>0?2:0;if((nd+2)%4!=dir)nextDir=nd;return;}if(screen.title.equals("待机")){shortcut=(shortcut+(dx!=0?dx:dy)+6)%6;}else if(screen.items.length>0){int n=screen.items.length;screen.selected=(screen.selected+dx+dy*3+n)%n;}invalidate();}
        void softLeft(){if(screen.title.equals("待机"))launch("信息");else if(screen.title.equals("拨号"))dialCall();else if(screen.title.equals("日历"))bridge.launch("新建日程");else if(screen.title.equals("贪吃蛇"))newGame();else new AlertDialog.Builder(MainActivity.this).setTitle("选项").setItems(new String[]{"打开","主菜单","待机屏幕"},(d,i)->{if(i==0)activate();else if(i==1)launch("主菜单");else homeKey();}).show();}
        void key(String key){if(key.isEmpty())return;if(!powered){if(key.equals("POWER"))startBoot();return;}if(booting)return;
            switch(key){case "POWER":case "OK":activate();break;case "UP":move(0,-1);break;case "DOWN":move(0,1);break;case "LEFT":move(-1,0);break;case "RIGHT":move(1,0);break;case "MENU":launch("主菜单");break;case "END":homeKey();break;case "SOFT_LEFT":softLeft();break;case "SOFT_RIGHT":if(screen.title.equals("待机"))bridge.launch("名片夹");else back();break;case "CLEAR":if(screen.title.equals("拨号")&&!dial.isEmpty()){dial=dial.substring(0,dial.length()-1);invalidate();}else back();break;case "CAMERA":bridge.launch("照相");break;case "PROFILE":bridge.launch("情景模式");break;case "MEDIA":if(player!=null){try{if(player.isPlaying())player.pause();else player.start();}catch(IllegalStateException e){launch("播放器");}}else launch("播放器");break;
                default:if(key.length()==1){if(screen.title.equals("贪吃蛇")){if(key.equals("2"))move(0,-1);if(key.equals("8"))move(0,1);if(key.equals("4"))move(-1,0);if(key.equals("6"))move(1,0);if(key.equals("5"))activate();}else if(screen.items.length>0&&Character.isDigit(key.charAt(0))&&key.charAt(0)!='0'){int i=key.charAt(0)-'1';if(i<screen.items.length){screen.selected=i;activate();}}else showDial(dial+key);}}
            invalidate();}
        void showDial(String value){dial=value;if(!screen.title.equals("拨号"))open("拨号");invalidate();}
        void dialScreen(){status("拨号");String s=dial.length()>22?dial.substring(dial.length()-22):dial;center(s,176,182,25,WHITE);center("左软键拨出 · C 删除",176,310,18,WHITE);soft("拨号","返回");}
        void dialCall(){bridge.start(new Intent(Intent.ACTION_DIAL,android.net.Uri.fromParts("tel",dial,null)));}
        void calendar(){status("日历");Calendar now=Calendar.getInstance();center(new SimpleDateFormat("yyyy 年 MM 月",Locale.CHINA).format(now.getTime()),176,77,25,WHITE);String[] days={"一","二","三","四","五","六","日"};for(int j=0;j<7;j++)center(days[j],27+j*49,114,20,WHITE);int today=now.get(Calendar.DAY_OF_MONTH);now.set(Calendar.DAY_OF_MONTH,1);int first=(now.get(Calendar.DAY_OF_WEEK)+5)%7;for(int day=1;day<=now.getActualMaximum(Calendar.DAY_OF_MONTH);day++){int pos=first+day-1;float x=27+pos%7*49,y=148+pos/7*36;if(day==today)round(0x99ffffff,x-17,y-25,34,33,3);center(""+day,x,y,22,day==today?INK:WHITE);}soft("新建","返回");}
        void newGame(){snake.clear();snake.add(new Point(5,7));snake.add(new Point(4,7));snake.add(new Point(3,7));dir=nextDir=1;score=0;gameOver=false;gameStarted=true;food=new Point(12,9);invalidate();}
        void stepSnake(){dir=nextDir;Point head=snake.get(0);int x=head.x+(dir==1?1:dir==3?-1:0),y=head.y+(dir==2?1:dir==0?-1:0);boolean eat=x==food.x&&y==food.y;int limit=snake.size()-(eat?0:1);for(int i=0;i<limit;i++)if(snake.get(i).x==x&&snake.get(i).y==y){gameOver=true;return;}if(x<0||x>=20||y<0||y>=19){gameOver=true;return;}snake.add(0,new Point(x,y));if(eat){score+=10;ArrayList<Point> free=new ArrayList<>();for(int r=0;r<19;r++)for(int col=0;col<20;col++){Point q=new Point(col,r);if(!snake.contains(q))free.add(q);}if(free.isEmpty()){gameOver=true;return;}food=free.get(random.nextInt(free.size()));}else snake.remove(snake.size()-1);}
        void game(){rect(0xffa9bf6c,0,0,352,416);text("贪吃蛇    "+score,12,31,23,0xff263d20,true);rect(0xff273e26,12,47,328,309);rect(0xffa9bf6c,16,51,320,301);for(Point q:snake)rect(0xff253e23,18+q.x*16,53+q.y*15,13,13);rect(0xff8a432b,18+food.x*16,53+food.y*15,13,13);if(!gameStarted||gameOver){round(0xeecee195,24,146,304,100,6);center(gameOver?"游戏结束 · 得分 "+score:"贪吃蛇",176,181,22,INK);center("确认键开始 / 暂停",176,218,19,INK);}soft("新游戏","返回");}
        @Override public boolean onTouchEvent(MotionEvent event){float x=(event.getX()-offsetX)/scale,y=(event.getY()-offsetY)/scale;
            if(event.getAction()==MotionEvent.ACTION_DOWN){pressed=KeyMap.at(x,y);holding=true;longFired=false;handler.postDelayed(longPress,700);return true;}
            if(event.getAction()==MotionEvent.ACTION_CANCEL){holding=false;handler.removeCallbacks(longPress);return true;}
            if(event.getAction()==MotionEvent.ACTION_UP){holding=false;handler.removeCallbacks(longPress);if(longFired)return true;
                if(x>=119&&x<=731&&y>=220&&y<=1028){if(!powered||booting)return true;float sx=(x-119)*352/612,sy=(y-220)*416/808;
                    if(sy>=377){key(sx<176?"SOFT_LEFT":"SOFT_RIGHT");return true;}
                    if(screen.title.equals("待机")){if(sy>=115&&sy<=175){shortcut=Math.max(0,Math.min(5,(int)((sx-18)/52)));activate();}}
                    else if(screen.items.length>0&&sy>=42&&sy<378&&sx<335){int i=(int)(sy-42)/84*3+(int)sx/111+screen.selected/12*12;if(i<screen.items.length){screen.selected=i;activate();}}
                    else if(screen.title.equals("贪吃蛇"))activate();return true;
                }
                if(pressed.equals(KeyMap.at(x,y)))key(pressed);performClick();return true;}
            return true;}
        @Override public boolean performClick(){super.performClick();return true;}
        @Override public boolean onKeyDown(int code,KeyEvent e){switch(code){case KeyEvent.KEYCODE_DPAD_CENTER:case KeyEvent.KEYCODE_ENTER:key(powered?"OK":"POWER");return true;case KeyEvent.KEYCODE_DPAD_UP:key("UP");return true;case KeyEvent.KEYCODE_DPAD_DOWN:key("DOWN");return true;case KeyEvent.KEYCODE_DPAD_LEFT:key("LEFT");return true;case KeyEvent.KEYCODE_DPAD_RIGHT:key("RIGHT");return true;case KeyEvent.KEYCODE_MENU:key("MENU");return true;case KeyEvent.KEYCODE_DEL:key("CLEAR");return true;default:if(code>=KeyEvent.KEYCODE_0&&code<=KeyEvent.KEYCODE_9){key(""+(code-KeyEvent.KEYCODE_0));return true;}return super.onKeyDown(code,e);}}
        final class Screen{final String title;final String[] items;int selected;Screen(String t,String[] i){title=t;items=i;}}
    }
}
