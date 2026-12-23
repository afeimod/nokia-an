package com.nokia.ultra;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/** Touch-native Belle utility panel: persistent notes, calculator, calendar, and a clock/alarm. */
public final class BelleToolsPanel extends LinearLayout {
  public interface Host {
    void onAction(String appName);
    void onAlarmSet(int hour, int minute);
    void onClose();
  }
  private int themeBg=0xff10191d, themeSurface=0xff1c292e, themeAccent=0xff3bb1ce, themeText=0xfff4f7f8, themeMuted=0xffaab9be;
  private final Context context; private final Host host; private final String kind;
  private TextView header, status, expression, alarmLabel, hourValue, minuteValue; private EditText noteEditor;
  private int shownYear,shownMonth,selectedDay=-1,alarmHour=7,alarmMinute=0;
  private String expressionText=""; private boolean landscape;
  private final SimpleDateFormat timeFormat=new SimpleDateFormat("HH:mm:ss",Locale.getDefault());
  private final Runnable clockTick=new Runnable(){@Override public void run(){if(!isAttachedToWindow()||!"时钟".equals(kind)&&!"闹钟".equals(kind))return;status.setText(timeFormat.format(Calendar.getInstance().getTime()));postDelayed(this,1000);}};
  public BelleToolsPanel(Context context,String kind,Host host){super(context);this.context=context;this.kind=kind==null?"工具":kind;this.host=host;setOrientation(VERTICAL);setPadding(dp(10),dp(8),dp(10),dp(6));setBackgroundColor(themeBg);build();}
  private int dp(float n){return Math.round(n);}
  private TextView label(String s,int size,int color){TextView t=new TextView(context);t.setText(s);t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,size);t.setTextColor(color);t.setGravity(Gravity.CENTER);return t;}
  private Button button(String s,Runnable action){Button b=new Button(context);b.setText(s);b.setTextColor(themeText);b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,17);b.setAllCaps(false);b.setMinHeight(dp(56));b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(themeAccent));b.setOnClickListener(v->action.run());return b;}
  private void build(){
    header=label("NOKIA 700  ·  "+kind,18,themeText);addView(header,new LayoutParams(-1,dp(44)));
    if("计算器".equals(kind))buildCalculator();else if("日历".equals(kind))buildCalendar();else if("时钟".equals(kind)||"闹钟".equals(kind))buildClock();else if("备忘录".equals(kind))buildNotes();else buildUtilities();
    addView(button("返回",()->{if(host!=null)host.onClose();}),new LayoutParams(-1,dp(46)));
  }
  public void onHostResume(){if("时钟".equals(kind)||"闹钟".equals(kind)){removeCallbacks(clockTick);clockTick.run();}}
  public void onHostPause(){removeCallbacks(clockTick);}
  public void setThemeColors(int background,int accent,int foreground){themeBg=background;themeSurface=Color.rgb((Color.red(background)+24)/2,(Color.green(background)+35)/2,(Color.blue(background)+40)/2);themeAccent=accent;themeText=foreground;themeMuted=Color.argb(190,Color.red(foreground),Color.green(foreground),Color.blue(foreground));setBackgroundColor(background);for(int i=0;i<getChildCount();i++)applyTheme(getChildAt(i));invalidate();}
  private void applyTheme(View view){if(view instanceof Button){Button b=(Button)view;b.setTextColor(themeText);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(themeAccent));}else if(view instanceof EditText){EditText e=(EditText)view;e.setTextColor(themeText);e.setHintTextColor(themeMuted);e.setBackgroundColor(themeSurface);}else if(view instanceof TextView)((TextView)view).setTextColor(themeText);if(view instanceof android.view.ViewGroup){android.view.ViewGroup group=(android.view.ViewGroup)view;for(int i=0;i<group.getChildCount();i++)applyTheme(group.getChildAt(i));}view.invalidate();}
  @Override protected void onAttachedToWindow(){super.onAttachedToWindow();onHostResume();}
  @Override protected void onDetachedFromWindow(){onHostPause();super.onDetachedFromWindow();}
  private void buildCalculator(){
    expression=label("0",32,themeText);expression.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);expression.setPadding(dp(10),0,dp(10),0);expression.setBackgroundColor(themeSurface);addView(expression,new LayoutParams(-1,dp(76)));
    GridLayout grid=new GridLayout(context);grid.setColumnCount(4);grid.setRowCount(5);LayoutParams lp=new LayoutParams(-1,0,1);lp.topMargin=dp(6);addView(grid,lp);
    String[] keys={"AC","⌫","(",")","7","8","9","÷","4","5","6","×","1","2","3","−","0",".","=","+"};
    for(String key:keys){Button b=button(key,()->calculatorKey(key));GridLayout.LayoutParams bp=new GridLayout.LayoutParams();bp.width=0;bp.height=0;bp.columnSpec=GridLayout.spec(GridLayout.UNDEFINED,1,1f);bp.rowSpec=GridLayout.spec(GridLayout.UNDEFINED,1,1f);bp.setMargins(dp(2),dp(2),dp(2),dp(2));grid.addView(b,bp);}
  }
  private void calculatorKey(String key){if(key.equals("AC")){expressionText="";setExpression("0");return;}if(key.equals("⌫")){if(!expressionText.isEmpty())expressionText=expressionText.substring(0,expressionText.length()-1);setExpression(expressionText.isEmpty()?"0":expressionText);return;}if(key.equals("=")){try{double value=new Expression(expressionText).parse();if(Double.isNaN(value)||Double.isInfinite(value))throw new IllegalArgumentException();expressionText=BigDecimalFormat.format(value);setExpression(expressionText);}catch(RuntimeException failure){setExpression("输入有误");}return;}expressionText+=key.replace("÷","/").replace("×","*").replace("−","-");setExpression(expressionText);}
  private void setExpression(String s){expression.setText(s);}
  private void buildCalendar(){Calendar now=Calendar.getInstance();shownYear=now.get(Calendar.YEAR);shownMonth=now.get(Calendar.MONTH);LinearLayout bar=new LinearLayout(context);bar.setGravity(Gravity.CENTER);bar.addView(button("‹",()->changeMonth(-1)),new LayoutParams(dp(64),dp(52)));TextView month=label("",18,themeText);bar.addView(month,new LayoutParams(0,dp(52),1));bar.addView(button("›",()->changeMonth(1)),new LayoutParams(dp(64),dp(52)));addView(bar,new LayoutParams(-1,dp(54)));
    MonthGrid grid=new MonthGrid(context);addView(grid,new LayoutParams(-1,0,1));grid.setMonthLabel(month);status=label("点按日期查看",14,themeMuted);addView(status,new LayoutParams(-1,dp(34)));
  }
  private void changeMonth(int delta){Calendar c=Calendar.getInstance();c.clear();c.set(shownYear,shownMonth,1);c.add(Calendar.MONTH,delta);shownYear=c.get(Calendar.YEAR);shownMonth=c.get(Calendar.MONTH);selectedDay=-1;requestLayout();invalidate();for(int i=0;i<getChildCount();i++)if(getChildAt(i) instanceof MonthGrid){MonthGrid grid=(MonthGrid)getChildAt(i);grid.updateLabel();grid.invalidate();}}
  private final class MonthGrid extends View {
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);TextView monthLabel;float downX,downY;int slop=ViewConfiguration.get(context).getScaledTouchSlop();
    MonthGrid(Context c){super(c);setContentDescription("日历日期网格");}
    void setMonthLabel(TextView t){monthLabel=t;updateLabel();}
    void updateLabel(){if(monthLabel!=null)monthLabel.setText(new SimpleDateFormat("yyyy年 M月",Locale.CHINA).format(dateFor(1)));}
    Calendar dateFor(int day){Calendar c=Calendar.getInstance();c.clear();c.set(shownYear,shownMonth,day);return c;}
    @Override protected void onDraw(Canvas c){super.onDraw(c);int w=getWidth(),h=getHeight();String[] wd={"日","一","二","三","四","五","六"};float cw=w/7f,rh=h/7f;p.setTextAlign(Paint.Align.CENTER);p.setTextSize(dp(14));for(int col=0;col<7;col++){p.setColor(themeMuted);c.drawText(wd[col],(col+.5f)*cw,rh*.66f,p);}Calendar first=dateFor(1);int offset=first.get(Calendar.DAY_OF_WEEK)-1,days=first.getActualMaximum(Calendar.DAY_OF_MONTH);for(int d=1;d<=days;d++){int index=offset+d-1,row=1+index/7,col=index%7;float x=(col+.5f)*cw,y=(row+.66f)*rh;if(d==selectedDay){p.setColor(themeAccent);c.drawCircle(x,y-rh*.16f,Math.min(cw,rh)*.37f,p);}p.setColor(d==selectedDay?themeText:themeText);p.setTextSize(dp(15));c.drawText(""+d,x,y,p);}}
    @Override public boolean onTouchEvent(MotionEvent e){if(e.getActionMasked()==MotionEvent.ACTION_DOWN){downX=e.getX();downY=e.getY();return true;}if(e.getActionMasked()==MotionEvent.ACTION_UP){float dx=e.getX()-downX;if(Math.abs(dx)>slop){changeMonth(dx>0?-1:1);return true;}float cw=getWidth()/7f,rh=getHeight()/7f;int col=Math.max(0,Math.min(6,(int)(e.getX()/cw))),row=(int)(e.getY()/rh)-1;Calendar f=dateFor(1);int day=row*7+col-(f.get(Calendar.DAY_OF_WEEK)-1)+1;if(day>=1&&day<=f.getActualMaximum(Calendar.DAY_OF_MONTH)){selectedDay=day;invalidate();status.setText(new SimpleDateFormat("EEEE，yyyy年 M月 d日",Locale.CHINA).format(dateFor(day)));}return true;}return true;}
  }
  private TextView clockButton(String text,Runnable action){TextView button=new TextView(context);button.setText(text);button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,20);button.setTextColor(Color.WHITE);button.setGravity(Gravity.CENTER);button.setBackgroundTintList(null);button.setBackgroundColor(themeAccent);button.setClickable(true);button.setFocusable(true);button.setOnClickListener(v->action.run());return button;}
  private void buildClock(){
    android.widget.ScrollView scroll=new android.widget.ScrollView(context);scroll.setFillViewport(true);scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
    LinearLayout content=new LinearLayout(context);content.setOrientation(VERTICAL);content.setPadding(dp(8),dp(6),dp(8),dp(12));
    scroll.addView(content,new android.widget.ScrollView.LayoutParams(-1,-2));addView(scroll,new LayoutParams(-1,0,1));
    status=label("--:--:--",38,themeText);status.setBackgroundColor(themeSurface);content.addView(status,new LayoutParams(-1,dp(82)));
    content.addView(label("本地时间",14,themeMuted),new LayoutParams(-1,dp(30)));
    alarmLabel=label("",22,themeText);alarmLabel.setBackgroundColor(themeSurface);content.addView(alarmLabel,new LayoutParams(-1,dp(50)));readAlarm();
    LinearLayout picks=new LinearLayout(context);picks.setGravity(Gravity.CENTER);picks.setPadding(dp(2),dp(4),dp(2),dp(4));
    picks.addView(makeTimeWheel("时",true),new LayoutParams(0,dp(190),1));picks.addView(makeTimeWheel("分",false),new LayoutParams(0,dp(190),1));content.addView(picks,new LayoutParams(-1,dp(194)));
    updateAlarmLabel(alarmLabel);
    TextView save=clockButton("保存并设定闹钟",()->{if(host!=null)host.onAlarmSet(alarmHour,alarmMinute);SharedPreferences p=context.getSharedPreferences("belle_clock",Context.MODE_PRIVATE);p.edit().putInt("hour",alarmHour).putInt("minute",alarmMinute).apply();});save.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,17);content.addView(save,new LayoutParams(-1,dp(58)));
    TextView list=clockButton("查看 / 取消已设闹钟",()->{if(host!=null)host.onAction("闹钟列表");});list.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,16);content.addView(list,new LayoutParams(-1,dp(54)));
  }
  private View makeTimeWheel(String title,boolean hours){LinearLayout column=new LinearLayout(context);column.setOrientation(VERTICAL);column.setGravity(Gravity.CENTER);column.setPadding(dp(4),0,dp(4),0);column.addView(label(title,16,themeMuted),new LayoutParams(-1,dp(24)));TextView minus=clockButton("−",()->adjustAlarm(hours?-1:0,hours?0:-1));column.addView(minus,new LayoutParams(-1,dp(58)));TextView value=label("",28,themeText);value.setContentDescription(hours?"小时":"分钟");value.setBackgroundColor(themeSurface);if(hours)hourValue=value;else minuteValue=value;column.addView(value,new LayoutParams(-1,dp(42)));TextView plus=clockButton("＋",()->adjustAlarm(hours?1:0,hours?0:1));column.addView(plus,new LayoutParams(-1,dp(58)));return column;}
  private void readAlarm(){SharedPreferences p=context.getSharedPreferences("belle_clock",Context.MODE_PRIVATE);alarmHour=p.getInt("hour",7);alarmMinute=p.getInt("minute",0);}
  private void adjustAlarm(int hours,int minutes){int total=(alarmHour*60+alarmMinute+hours*60+minutes+1440)%1440;alarmHour=total/60;alarmMinute=total%60;updateAlarmLabel(alarmLabel);}
  private void updateAlarmLabel(TextView t){if(t!=null)t.setText(String.format(Locale.getDefault(),"闹钟  %02d:%02d",alarmHour,alarmMinute));if(hourValue!=null)hourValue.setText(String.format(Locale.getDefault(),"%02d",alarmHour));if(minuteValue!=null)minuteValue.setText(String.format(Locale.getDefault(),"%02d",alarmMinute));}
  private void buildNotes(){SharedPreferences pref=context.getSharedPreferences("belle_notes",Context.MODE_PRIVATE);LinearLayout actions=new LinearLayout(context);actions.addView(button("清空",()->{noteEditor.setText("");}),new LayoutParams(0,dp(48),1));actions.addView(button("保存",()->persistNote()),new LayoutParams(0,dp(48),1));addView(actions,new LayoutParams(-1,dp(50)));noteEditor=new EditText(context);noteEditor.setTextColor(themeText);noteEditor.setHintTextColor(themeMuted);noteEditor.setHint("写下备忘内容…");noteEditor.setGravity(Gravity.TOP|Gravity.LEFT);noteEditor.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,18);noteEditor.setPadding(dp(12),dp(12),dp(12),dp(12));noteEditor.setBackgroundColor(themeSurface);noteEditor.setText(pref.getString("note",""));LayoutParams lp=new LayoutParams(-1,0,1);lp.topMargin=dp(5);addView(noteEditor,lp);noteEditor.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int count,int after){}public void onTextChanged(CharSequence s,int st,int before,int count){pref.edit().putString("note",s.toString()).apply();}public void afterTextChanged(android.text.Editable e){}});}
  private void persistNote(){context.getSharedPreferences("belle_notes",Context.MODE_PRIVATE).edit().putString("note",noteEditor.getText().toString()).apply();noteEditor.clearFocus();}
     private void buildUtilities(){TextView desc=label("触屏工具",20,themeText);addView(desc,new LayoutParams(-1,dp(90)));for(String app:new String[]{"日历","计算器","时钟","闹钟","备忘录"})addView(button(app,()->{if(host!=null)host.onAction(app);}),new LayoutParams(-1,dp(50)));}
   private static final class BigDecimalFormat{static String format(double n){if(n==Math.rint(n)&&Math.abs(n)<1e15)return String.format(Locale.US,"%.0f",n);return String.format(Locale.US,"%.8f",n).replaceAll("0+$","").replaceAll("\\.$","");}}
  private static final class Expression {
    final String s;int i;Expression(String s){this.s=s==null?"":s;}
    double parse(){double v=sum();spaces();if(i!=s.length())throw new IllegalArgumentException();return v;}
    double sum(){double x=product();for(;;){spaces();if(take('+'))x+=product();else if(take('-'))x-=product();else return x;}}
    double product(){double x=atom();for(;;){spaces();if(take('*'))x*=atom();else if(take('/')){double d=atom();if(d==0)throw new ArithmeticException();x/=d;}else return x;}}
    double atom(){spaces();if(take('+'))return atom();if(take('-'))return -atom();if(take('(')){double x=sum();spaces();if(!take(')'))throw new IllegalArgumentException();return x;}int start=i;while(i<s.length()&&(Character.isDigit(s.charAt(i))||s.charAt(i)=='.'))i++;if(start==i)throw new IllegalArgumentException();return Double.parseDouble(s.substring(start,i));}
    void spaces(){while(i<s.length()&&Character.isWhitespace(s.charAt(i)))i++;}boolean take(char c){if(i<s.length()&&s.charAt(i)==c){i++;return true;}return false;}
  }
}
