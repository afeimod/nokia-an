package com.nokia.ultra;

import static org.junit.Assert.*;
import org.junit.Test;

public class BelleSnakeModelTest {
  @Test public void rejectsReverseAndMovesInChosenDirection(){
    BelleSnakeModel m=new BelleSnakeModel(12,10,1);BelleSnakeModel.Cell h=m.body().get(0);m.steer(BelleSnakeModel.LEFT);m.step();
    assertEquals(h.x+1,m.body().get(0).x);m.steer(BelleSnakeModel.DOWN);m.step();assertEquals(h.y+1,m.body().get(0).y);
  }
  @Test public void wallCollisionEndsGame(){
    BelleSnakeModel m=new BelleSnakeModel(6,6,2);for(int i=0;i<20&&!m.isOver();i++)m.step();assertTrue(m.isOver());assertFalse(m.step());
  }
  @Test public void fourClockwiseRotationsPreserveGameStateAndScore(){
    BelleSnakeModel m=null;
    for(long seed=0;seed<10000;seed++){BelleSnakeModel candidate=new BelleSnakeModel(12,10,seed);BelleSnakeModel.Cell head=candidate.body().get(0);if(candidate.food().x==head.x+1&&candidate.food().y==head.y){m=candidate;break;}}
    assertNotNull("find deterministic seed with food directly ahead",m);assertTrue(m.step());assertEquals(10,m.score());
    int width=m.width(),height=m.height(),score=m.score(),direction=m.direction();
    java.util.List<BelleSnakeModel.Cell> body=m.body();BelleSnakeModel.Cell food=m.food();
    for(int i=0;i<4;i++)m.rotateClockwise();
    assertEquals(width,m.width());assertEquals(height,m.height());assertEquals(score,m.score());
    assertEquals(direction,m.direction());assertEquals(body,m.body());assertEquals(food,m.food());
  }
  @Test public void clockwiseThenCounterClockwiseRestoresEveryGameCoordinate(){
    BelleSnakeModel m=null;
    for(long seed=0;seed<10000;seed++){BelleSnakeModel candidate=new BelleSnakeModel(12,10,seed);BelleSnakeModel.Cell head=candidate.body().get(0);if(candidate.food().x==head.x+1&&candidate.food().y==head.y){m=candidate;break;}}
    assertNotNull(m);assertTrue(m.step());
    java.util.List<BelleSnakeModel.Cell> body=m.body();BelleSnakeModel.Cell food=m.food();int direction=m.direction(),score=m.score();
    m.rotateClockwise();m.rotateCounterClockwise();
    assertEquals(body,m.body());assertEquals(food,m.food());assertEquals(direction,m.direction());assertEquals(score,m.score());
  }
  @Test public void clockwiseRotationSwapsDimensionsAndKeepsSegmentsAndFoodInBounds(){
    BelleSnakeModel m=new BelleSnakeModel(12,10,14);int size=m.body().size();BelleSnakeModel.Cell food=m.food();
    m.rotateClockwise();assertEquals(10,m.width());assertEquals(12,m.height());assertEquals(size,m.body().size());
    assertEquals(9-food.y,m.food().x);assertEquals(food.x,m.food().y);
    for(BelleSnakeModel.Cell c:m.body()){assertTrue(c.x>=0&&c.x<m.width());assertTrue(c.y>=0&&c.y<m.height());}
  }

  @Test public void resetRestoresThreeSegmentsAndScore(){
    BelleSnakeModel m=new BelleSnakeModel(8,8,3);assertEquals(3,m.body().size());assertEquals(0,m.score());m.step();m.reset();assertEquals(3,m.body().size());assertFalse(m.isOver());
  }
}
