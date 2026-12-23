package com.nokia.ultra;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Full-container swipe Snake game with responsive portrait and landscape board. */
public final class BelleSnakeView extends View {
  public interface Host { void onClose(); }
  private final Host host; private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
  private BelleSnakeModel game; private boolean paused=true,tracking,landscape,swipeSteered; private float downX,downY,cell,left,top,boardW,boardH; private long lastStep; private static final float LOGICAL_SWIPE_SLOP=8f;
  private int background=0xff07181c, accent=0xff38b9d4, foreground=Color.WHITE;
  private final Runnable ticker=new Runnable(){@Override public void run(){if(!isAttachedToWindow())return;long now=android.os.SystemClock.uptimeMillis();if(!paused&&!game.isOver()&&now-lastStep>=145){game.step();lastStep=now;}invalidate();postDelayed(this,35);}};
  public BelleSnakeView(Context context,Host host){super(context);this.host=host;setFocusable(true);setClickable(true);setContentDescription("触屏贪吃蛇，滑动改变方向，点按暂停或继续");newGame();}
  public void setThemeColors(int background,int accent,int foreground){this.background=background;this.accent=accent;this.foreground=foreground;invalidate();}
  public void pauseGame(){paused=true;removeCallbacks(ticker);invalidate();}
  public void resumeGame(){if(!game.isOver())paused=false;lastStep=android.os.SystemClock.uptimeMillis();removeCallbacks(ticker);post(ticker);invalidate();}
  public void closeGame(){pauseGame();if(host!=null)host.onClose();}
  public void newGame(){landscape=getWidth()>getHeight();int cols=landscape?28:20,rows=landscape?20:28;game=new BelleSnakeModel(cols,rows,System.nanoTime());paused=false;lastStep=android.os.SystemClock.uptimeMillis();invalidate();}
  @Override protected void onAttachedToWindow(){super.onAttachedToWindow();removeCallbacks(ticker);post(ticker);}
  @Override protected void onDetachedFromWindow(){removeCallbacks(ticker);tracking=false;super.onDetachedFromWindow();}
  @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);boolean nextLandscape=w>h;if(game==null){landscape=nextLandscape;game=new BelleSnakeModel(landscape?28:20,landscape?20:28,System.nanoTime());}else if(nextLandscape!=landscape){if(nextLandscape)game.rotateClockwise();else game.rotateCounterClockwise();landscape=nextLandscape;}}
  private void geometry(){int cols=game.width(),rows=game.height();float availableW=getWidth()-24,availableH=getHeight()-110;cell=Math.min(availableW/cols,availableH/rows);if(cell<1)cell=1;boardW=cell*cols;boardH=cell*rows;left=(getWidth()-boardW)/2;top=72+(availableH-boardH)/2;}
  @Override protected void onDraw(Canvas c){super.onDraw(c);if(getWidth()==0||getHeight()==0)return;geometry();p.setStyle(Paint.Style.FILL);p.setColor(background);c.drawColor(background);
    p.setColor(0xff111f23);c.drawRect(0,0,getWidth(),54,p);p.setColor(foreground);p.setTextSize(21);p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);c.drawText("贪吃蛇",18,35,p);p.setTextSize(15);p.setTextAlign(Paint.Align.RIGHT);c.drawText("得分  "+game.score(),getWidth()-18,34,p);p.setTextAlign(Paint.Align.LEFT);
    p.setColor(0xff20363b);c.drawRoundRect(new RectF(left-4,top-4,left+boardW+4,top+boardH+4),12,12,p);p.setColor(0xff0c252a);c.drawRect(left,top,left+boardW,top+boardH,p);
    p.setColor(0x1828b9d4);p.setStrokeWidth(1);for(int x=1;x<game.width();x++)c.drawLine(left+x*cell,top,left+x*cell,top+boardH,p);for(int y=1;y<game.height();y++)c.drawLine(left,top+y*cell,left+boardW,top+y*cell,p);
    BelleSnakeModel.Cell food=game.food();if(food!=null){p.setColor(0xffff6b59);c.drawCircle(left+(food.x+.5f)*cell,top+(food.y+.5f)*cell,cell*.36f,p);p.setColor(0xffffc2a7);c.drawCircle(left+(food.x+.38f)*cell,top+(food.y+.36f)*cell,cell*.1f,p);}
    java.util.List<BelleSnakeModel.Cell> body=game.body();for(int i=body.size()-1;i>=0;i--){BelleSnakeModel.Cell b=body.get(i);p.setColor(i==0?0xffadf26f:accent);float pad=Math.max(1,cell*.07f);c.drawRoundRect(left+b.x*cell+pad,top+b.y*cell+pad,left+(b.x+1)*cell-pad,top+(b.y+1)*cell-pad,cell*.2f,cell*.2f,p);}
    if(paused||game.isOver()){p.setColor(0xb8000000);c.drawRect(0,0,getWidth(),getHeight(),p);float cy=getHeight()*.48f;p.setColor(foreground);p.setTextAlign(Paint.Align.CENTER);p.setTextSize(Math.min(28,getWidth()/12f));p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);c.drawText(game.isOver()?"游戏结束":"已暂停",getWidth()/2f,cy,p);p.setTextSize(15);p.setTypeface(android.graphics.Typeface.DEFAULT);c.drawText(game.isOver()?"点按重新开始":"点按继续 · 滑动转向",getWidth()/2f,cy+32,p);p.setTextAlign(Paint.Align.LEFT);}
    p.setColor(0x99253237);c.drawRect(0,getHeight()-38,getWidth(),getHeight(),p);p.setColor(0xffc4d2d6);p.setTextSize(13);p.setTextAlign(Paint.Align.CENTER);c.drawText("滑动控制方向     点按暂停 / 继续     返回键退出",getWidth()/2f,getHeight()-14,p);p.setTextAlign(Paint.Align.LEFT);
  }
  private void direction(float dx,float dy){if(Math.max(Math.abs(dx),Math.abs(dy))<LOGICAL_SWIPE_SLOP)return;game.steer(Math.abs(dx)>Math.abs(dy)?(dx>0?BelleSnakeModel.RIGHT:BelleSnakeModel.LEFT):(dy>0?BelleSnakeModel.DOWN:BelleSnakeModel.UP));lastStep=Math.min(lastStep,android.os.SystemClock.uptimeMillis()-110);}
  @Override public boolean onTouchEvent(MotionEvent e){switch(e.getActionMasked()){case MotionEvent.ACTION_DOWN:tracking=true;swipeSteered=false;downX=e.getX();downY=e.getY();return true;case MotionEvent.ACTION_MOVE:if(!tracking)return false;if(!swipeSteered&&Math.max(Math.abs(e.getX()-downX),Math.abs(e.getY()-downY))>=LOGICAL_SWIPE_SLOP){direction(e.getX()-downX,e.getY()-downY);swipeSteered=true;}return true;case MotionEvent.ACTION_UP:if(!tracking)return false;tracking=false;float total=Math.max(Math.abs(e.getX()-downX),Math.abs(e.getY()-downY));if(total<LOGICAL_SWIPE_SLOP){if(game.isOver())newGame();else paused=!paused;lastStep=android.os.SystemClock.uptimeMillis();}else if(!swipeSteered)direction(e.getX()-downX,e.getY()-downY);performClick();invalidate();return true;case MotionEvent.ACTION_CANCEL:tracking=false;return true;default:return tracking;}}
  @Override public boolean performClick(){super.performClick();return true;}
}
