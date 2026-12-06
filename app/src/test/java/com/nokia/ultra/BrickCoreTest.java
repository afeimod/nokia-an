package com.nokia.ultra;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

/** Exercises the APK-derived rules with a deterministic virtual clock, without Android. */
public final class BrickCoreTest {
    static final class Clock implements BrickCore.Scheduler {
        static final class Job {
            final Runnable action; final long period; long due; boolean cancelled;
            Job(Runnable action,long due,long period) { this.action=action;this.due=due;this.period=period; }
        }
        long now; boolean closed; final ArrayList<Job> jobs=new ArrayList<>();
        public void execute(Runnable action) { if(!closed) action.run(); }
        public BrickCore.Cancellation repeat(Runnable action,long delay,long period) {
            Job job=new Job(action,now+delay,period); jobs.add(job); return () -> job.cancelled=true;
        }
        public void close() { closed=true; jobs.clear(); }
        void advance(long amount) {
            long end=now+amount;
            while(!closed) {
                Job next=null;
                for(Job job:jobs) if(!job.cancelled && job.due<=end && (next==null || job.due<next.due)) next=job;
                if(next==null) break;
                now=next.due; next.due+=next.period; next.action.run();
            }
            now=end;
        }
    }
    static final class Harness implements BrickCore.Host, AutoCloseable {
        final Clock clock=new Clock(); final BrickCore core;
        final Map<String,Integer> scores=new HashMap<>();
        BrickCore.Frame image; Throwable error; int sounds,frames;
        Harness() { core=new BrickCore(this,clock); }
        public String readImage(String name)throws IOException {
            Path path=Paths.get("app/src/main/assets/brick-game",name);
            if(!Files.exists(path)) path=Paths.get("src/main/assets/brick-game",name);
            return new String(Files.readAllBytes(path),StandardCharsets.UTF_8);
        }
        public int loadHighScore(String game) { return scores.getOrDefault(game,0); }
        public void saveHighScore(String game,int score) { scores.put(game,score); }
        public void frame(BrickCore.Frame frame) { image=frame; frames++; }
        public void sound(int id) { sounds++; }
        public void error(Throwable failure) { error=failure; }
        void tap(BrickCore.Key key) { core.key(key,true);core.key(key,false); }
        void choose(int choice) { core.resetToMenu(); while(image.choice!=choice) tap(BrickCore.Key.ACTION); tap(BrickCore.Key.START); }
        public void close() { core.close(); }
        void healthy() { if(error!=null) throw new AssertionError("Original engine failed",error); }
    }
    private static Object field(Object target,String name)throws Exception {
        Class<?> type=target.getClass();
        while(type!=null) {
            try { Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(target); }
            catch(NoSuchFieldException missing) { type=type.getSuperclass(); }
        }
        throw new NoSuchFieldException(name);
    }
    private static void set(Object target,String name,Object value)throws Exception {
        Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);f.set(target,value);
    }
    private static Object call(Object target,String name,Class<?>[] types,Object...args)throws Exception {
        Method method=target.getClass().getDeclaredMethod(name,types);method.setAccessible(true);return method.invoke(target,args);
    }
    private static Object game(Harness h)throws Exception { return field(h.core,"mGame"); }

    @Test public void opensOriginalMenuWithoutStartingAndUsesApkPixels()throws Exception {
        try(Harness h=new Harness()) {
            assertEquals("CHOOSE",h.image.mode);assertEquals(1,h.image.choice);
            String original=h.readImage("a1_1.txt").replaceAll("\\s","");
            for(int i=0;i<200;i++) assertEquals(original.charAt(i)=='0',h.image.cells[i]);
            h.clock.advance(5000); assertEquals("CHOOSE",h.image.mode);h.healthy();
        }
    }
    @Test public void originalFiveGameOrderAndWrapArePreserved() {
        try(Harness h=new Harness()) {
            for(int choice=1;choice<=5;choice++) { assertEquals(choice,h.image.choice);h.tap(BrickCore.Key.ACTION); }
            assertEquals(1,h.image.choice);
            String[] names={"TETRIS","RACING","SNAKE","ARKANOID","FROGGER"};
            for(int i=0;i<5;i++) { h.choose(i+1);assertEquals(names[i],h.image.mode);h.healthy(); }
        }
    }
    @Test public void originalMenuSpeedAndLevelRangeIsZeroThroughTen() {
        try(Harness h=new Harness()) {
            h.tap(BrickCore.Key.LEFT);assertEquals(10,h.image.level);
            h.tap(BrickCore.Key.RIGHT);assertEquals(0,h.image.level);
            h.tap(BrickCore.Key.DOWN);assertEquals(10,h.image.speed);
            h.tap(BrickCore.Key.UP);assertEquals(0,h.image.speed);
        }
    }
    @Test public void duplicateDownDoesNotRepeatMenuChoice() {
        try(Harness h=new Harness()) {
            h.core.key(BrickCore.Key.ACTION,true);h.core.key(BrickCore.Key.ACTION,true);
            assertEquals(2,h.image.choice);h.core.key(BrickCore.Key.ACTION,false);
            h.tap(BrickCore.Key.ACTION);assertEquals(3,h.image.choice);
        }
    }
    @Test public void hostPauseAndResumeRequireExplicitStartAndClearHeldKeys()throws Exception {
        try(Harness h=new Harness()) {
            h.choose(1);h.core.key(BrickCore.Key.LEFT,true);
            h.core.setHostPaused(true);boolean[] before=h.image.cells.clone();
            h.clock.advance(2500);assertArrayEquals(before,h.image.cells);
            h.core.setHostPaused(false);assertTrue(h.image.paused);
            h.clock.advance(2500);assertArrayEquals(before,h.image.cells);
            Object figure=field(game(h),"figure");int x=(Integer)field(figure,"posX");
            h.tap(BrickCore.Key.START);assertFalse(h.image.paused);h.clock.advance(400);
            assertEquals(x,field(figure,"posX"));h.healthy();
        }
    }
    @Test public void pauseResetResumeShowsMenuAndStartIsNeverSwallowed() {
        try(Harness h=new Harness()) {
            h.choose(1);
            h.core.setHostPaused(true);h.core.resetToMenu();h.core.setHostPaused(false);
            assertEquals("CHOOSE",h.image.mode);assertFalse(h.image.paused);
            h.clock.advance(2500);assertEquals("CHOOSE",h.image.mode);
            h.tap(BrickCore.Key.START);assertEquals("TETRIS",h.image.mode);assertFalse(h.image.paused);
            h.healthy();
        }
    }
    @Test public void tetrisRepeatsOneHeldLeftAndStopsOnRelease()throws Exception {
        try(Harness h=new Harness()) {
            h.choose(1);Object figure=field(game(h),"figure");
            h.core.key(BrickCore.Key.LEFT,true);int first=(Integer)field(figure,"posX");
            h.clock.advance(400);int held=(Integer)field(figure,"posX");assertTrue(held<first);
            h.core.key(BrickCore.Key.LEFT,false);h.clock.advance(600);
            assertEquals(held,field(figure,"posX"));h.healthy();
        }
    }
    @Test public void allTwentyEightOriginalTetrisShapesHaveFourCellsAndSevenFamilies()throws Exception {
        try(Harness h=new Harness()) {
            h.choose(1);Object figure=field(game(h),"figure");HashSet<String> families=new HashSet<>();
            for(int shape=0;shape<7;shape++) for(int rotation=1;rotation<=4;rotation++) {
                int[][] coords=(int[][])call(figure,"drawFigure",new Class[]{int.class,int.class},shape,rotation);
                HashSet<String> points=new HashSet<>();
                for(int block=1;block<=4;block++) {
                    assertTrue(coords[1][block]>=0 && coords[1][block]<4);
                    assertTrue(coords[2][block]>=0 && coords[2][block]<4);
                    points.add(coords[1][block]+","+coords[2][block]);
                }
                assertEquals(4,points.size());if(rotation==1) families.add(points.toString());
            }
            assertEquals(7,families.size());
        }
    }
    @Test public void twoOriginalTetrisLinesScoreThreeHundredAndPersistHighScore()throws Exception {
        try(Harness h=new Harness()) {
            h.choose(1);Object game=game(h),figure=field(game,"figure");
            boolean[][] board=(boolean[][])field(game,"mField");
            for(int x=0;x<10;x++) for(int y=0;y<20;y++) board[x][y]=y>=18 && x!=5 && x!=6;
            set(figure,"fCoords",call(figure,"drawFigure",new Class[]{int.class,int.class},5,1));
            set(figure,"posX",4);set(figure,"posY",18);
            call(game,"reDraw",new Class[]{});call(game,"next",new Class[]{});
            h.core.setMuted(false);assertEquals(300,h.image.score);assertEquals(Integer.valueOf(300),h.scores.get("TETRIS"));
            h.clock.advance(550);h.healthy();
        }
    }
    @Test public void tetrisRotationAtFloorCannotLeaveTheOriginalBoard()throws Exception {
        try(Harness h=new Harness()) {
            h.choose(1);Object game=game(h),figure=field(game,"figure");
            set(figure,"type",6);set(figure,"rotate",1);set(figure,"posX",3);set(figure,"posY",18);
            set(figure,"fCoords",call(figure,"drawFigure",new Class[]{int.class,int.class},6,1));
            call(game,"reDraw",new Class[]{});h.tap(BrickCore.Key.ACTION);h.healthy();
            assertEquals(1,field(figure,"rotate"));
        }
    }
    @Test public void froggerCannotJumpAboveGoalWhileWaitingForNextTick()throws Exception {
        try(Harness h=new Harness()) {
            h.choose(5);Object game=game(h);int[] man=(int[])field(game,"man");man[1]=7;
            h.tap(BrickCore.Key.UP);h.healthy();assertEquals(7,man[1]);
            h.clock.advance(0);assertEquals(19,man[1]);assertEquals(300,h.image.score);h.healthy();
        }
    }
    @Test public void globalMuteAndOriginalSoundSwitchAreIndependent() {
        try(Harness h=new Harness()) {
            h.core.setMuted(true);int sounds=h.sounds;h.tap(BrickCore.Key.RIGHT);assertEquals(sounds,h.sounds);
            h.core.setSoundEnabled(false);h.core.setMuted(false);h.tap(BrickCore.Key.LEFT);assertEquals(sounds,h.sounds);
            h.core.setSoundEnabled(true);h.tap(BrickCore.Key.LEFT);assertTrue(h.sounds>sounds);
        }
    }
    @Test public void instancesDoNotShareChoiceOrTimersAndReleaseStopsCallbacks() {
        try(Harness first=new Harness();Harness second=new Harness()) {
            first.tap(BrickCore.Key.ACTION);assertEquals(2,first.image.choice);assertEquals(1,second.image.choice);
            first.core.close();int frames=first.frames;first.clock.advance(5000);assertEquals(frames,first.frames);
            second.clock.advance(1500);assertEquals(1,second.image.choice);second.healthy();
        }
    }
    @Test public void everyOriginalGameAcceptsMovementActionPauseAndReset() {
        try(Harness h=new Harness()) {
            for(int choice=1;choice<=5;choice++) {
                h.choose(choice);h.clock.advance(0);
                for(int i=0;i<8;i++) {
                    h.tap(BrickCore.Key.LEFT);h.tap(BrickCore.Key.RIGHT);
                    h.tap(BrickCore.Key.DOWN);h.tap(BrickCore.Key.UP);
                    h.core.key(BrickCore.Key.ACTION,true);h.clock.advance(100);h.core.key(BrickCore.Key.ACTION,false);
                }
                h.healthy();
                if(!"GAMEOVER".equals(h.image.mode) && !"CHOOSE".equals(h.image.mode)) {
                    h.tap(BrickCore.Key.START);assertTrue(h.image.paused);h.tap(BrickCore.Key.START);
                }
                h.core.resetToMenu();assertEquals("CHOOSE",h.image.mode);h.healthy();
            }
        }
    }
}
