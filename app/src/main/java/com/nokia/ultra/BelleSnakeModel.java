package com.nokia.ultra;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Deterministic-grid snake engine. Directions are clockwise from up. */
public final class BelleSnakeModel {
  public static final int UP=0, RIGHT=1, DOWN=2, LEFT=3;
  public static final class Cell { public final int x,y; Cell(int x,int y){this.x=x;this.y=y;}
    @Override public boolean equals(Object o){return o instanceof Cell&&((Cell)o).x==x&&((Cell)o).y==y;}
    @Override public int hashCode(){return 31*x+y;}}
  private int width,height; private final Random random; private final ArrayDeque<Cell> body=new ArrayDeque<>();
  private Cell food; private int direction=RIGHT,next=RIGHT,score; private boolean over;
  public BelleSnakeModel(int width,int height,long seed){if(width<6||height<6)throw new IllegalArgumentException("board too small");this.width=width;this.height=height;random=new Random(seed);reset();}
  public void reset(){body.clear();int x=width/2,y=height/2;body.addFirst(new Cell(x,y));body.addLast(new Cell(x-1,y));body.addLast(new Cell(x-2,y));direction=next=RIGHT;score=0;over=false;spawnFood();}
  public void steer(int d){if(d<0||d>3)return;if((d+2)%4!=direction)next=d;}
  public boolean step(){if(over)return false;direction=next;Cell h=body.peekFirst();int x=h.x+(direction==RIGHT?1:direction==LEFT?-1:0),y=h.y+(direction==DOWN?1:direction==UP?-1:0);Cell n=new Cell(x,y);boolean eat=n.equals(food);
    if(x<0||x>=width||y<0||y>=height){over=true;return false;}
    List<Cell> cells=new ArrayList<>(body);int limit=eat?cells.size():cells.size()-1;for(int i=0;i<limit;i++)if(cells.get(i).equals(n)){over=true;return false;}
    body.addFirst(n);if(eat){score+=10;if(body.size()==width*height){over=true;food=null;}else spawnFood();}else body.removeLast();return true;}
  private void spawnFood(){List<Cell> free=new ArrayList<>();for(int y=0;y<height;y++)for(int x=0;x<width;x++){Cell c=new Cell(x,y);if(!body.contains(c))free.add(c);}food=free.isEmpty()?null:free.get(random.nextInt(free.size()));}
  /** Rotate every board coordinate while preserving body order, food, and score. */
  public void rotateClockwise(){ rotate(true); }
  public void rotateCounterClockwise(){ rotate(false); }
  private void rotate(boolean clockwise){
    int oldWidth=width,oldHeight=height;
    ArrayDeque<Cell> rotated=new ArrayDeque<>();
    for(Cell cell:body)rotated.addLast(clockwise
        ?new Cell(oldHeight-1-cell.y,cell.x):new Cell(cell.y,oldWidth-1-cell.x));
    body.clear();body.addAll(rotated);
    if(food!=null)food=clockwise
        ?new Cell(oldHeight-1-food.y,food.x):new Cell(food.y,oldWidth-1-food.x);
    width=oldHeight;height=oldWidth;
    direction=(direction+(clockwise?1:3))%4;
    next=(next+(clockwise?1:3))%4;
  }
  public List<Cell> body(){return new ArrayList<>(body);} public Cell food(){return food;} public int score(){return score;} public int direction(){return direction;} public boolean isOver(){return over;} public int width(){return width;} public int height(){return height;}
}
