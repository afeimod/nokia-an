package com.nokia.ultra;

import java.io.IOException;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Random;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Original five game engines recovered from the supplied Brick Game Simulator 1.12 APK.
 * See NOTICE-brick-game.md. Imported rules are below the adaptation boundary.
 * All mutable engine state belongs to this instance and runs on one scheduler.
 */
final class BrickCore implements AutoCloseable {
    enum Key { LEFT, RIGHT, UP, DOWN, ACTION, START }
    interface Host {
        String readImage(String name) throws IOException;
        int loadHighScore(String game);
        void saveHighScore(String game, int score);
        void frame(Frame frame);
        void sound(int id);
        void error(Throwable failure);
    }
    interface Cancellation { void cancel(); }
    interface Scheduler {
        void execute(Runnable action);
        Cancellation repeat(Runnable action, long delayMs, long periodMs);
        void close();
    }
    static final class Frame {
        final boolean[] cells, preview;
        final int score, highScore, speed, level, choice;
        final String mode;
        final boolean paused, sound;
        Frame(boolean[][] board, boolean[][] small, int score, int highScore,
              int speed, int level, int choice, String mode, boolean paused, boolean sound) {
            cells = new boolean[200]; preview = new boolean[16];
            for (int x=0;x<10;x++) for(int y=0;y<20;y++) cells[y*10+x]=board[x][y];
            for (int x=0;x<4;x++) for(int y=0;y<4;y++) preview[y*4+x]=small[x][y];
            this.score=score; this.highScore=highScore; this.speed=speed; this.level=level;
            this.choice=choice; this.mode=mode; this.paused=paused; this.sound=sound;
        }
    }
    static final class ExecutorScheduler implements Scheduler {
        private final ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, runnable -> {
            Thread thread=new Thread(runnable,"Brick-original-engine");
            thread.setDaemon(true); return thread;
        });
        ExecutorScheduler() { executor.setRemoveOnCancelPolicy(true); }
        public void execute(Runnable action) { if(!executor.isShutdown()) executor.execute(action); }
        public Cancellation repeat(Runnable action,long delay,long period) {
            ScheduledFuture<?> future=executor.scheduleAtFixedRate(action,delay,period,TimeUnit.MILLISECONDS);
            return () -> future.cancel(false);
        }
        public void close() { executor.shutdownNow(); }
    }

    private final Host host;
    private final Scheduler scheduler;
    private final Display display = new Display();
    private final ArrayList<Timer> timers = new ArrayList<>();
    private final HashSet<Key> held = new HashSet<>();
    private volatile boolean closed, hostPaused;
    private boolean paused, muted, soundEnabled = true;
    private boolean longPressedLeft, longPressedRight, longPressedDown, longPressedUp, longPressedRotate;
    private int generation, choice = 1, ourScores, ourHiScores, lives = 3, arkanoidLives = 3;
    private Game mGame;

    BrickCore(Host host) { this(host, new ExecutorScheduler()); }
    BrickCore(Host host, Scheduler scheduler) {
        this.host=host; this.scheduler=scheduler;
        dispatch(() -> startGame("CHOOSE"));
    }
    private void dispatch(Runnable action) {
        if(!closed) scheduler.execute(() -> guarded(action));
    }
    private void guarded(Runnable action) {
        if(closed) return;
        try { action.run(); publish(); }
        catch (RuntimeException failure) { paused=true; clearHeld(); host.error(failure); publish(); }
    }
    void key(Key key, boolean down) {
        dispatch(() -> {
            if(!down) { held.remove(key); setHeld(key,false); return; }
            if(hostPaused || !held.add(key) || mGame==null) return;
            setHeld(key,true);
            if(key==Key.START) { mGame.pause(); playSound(3,true); return; }
            if(paused) return;
            switch(key) {
                case LEFT: mGame.left(); break;
                case RIGHT: mGame.right(); break;
                case UP: mGame.up(); break;
                case DOWN: mGame.down(); break;
                case ACTION: mGame.rotate(); break;
                default: break;
            }
            playSound(2,true);
        });
    }
    private void setHeld(Key key,boolean value) {
        switch(key) {
            case LEFT: longPressedLeft=value; break;
            case RIGHT: longPressedRight=value; break;
            case UP: longPressedUp=value; break;
            case DOWN: longPressedDown=value; break;
            case ACTION: longPressedRotate=value; break;
            default: break;
        }
    }
    private void clearHeld() {
        held.clear(); longPressedLeft=false; longPressedRight=false;
        longPressedUp=false; longPressedDown=false; longPressedRotate=false;
    }
    void setHostPaused(boolean value) {
        hostPaused=value;
        dispatch(() -> {
            if(value) { clearHeld(); if(mGame!=null && isPlaying()) paused=true; }
        });
    }
    private boolean isPlaying() {
        return mGame!=null && !"CHOOSE".equals(mGame.getType()) && !"GAMEOVER".equals(mGame.getType());
    }
    void resetToMenu() {
        dispatch(() -> { clearHeld(); lives=3; arkanoidLives=3; ourScores=0; paused=false; startGame("CHOOSE"); });
    }
    void setSoundEnabled(boolean value) { dispatch(() -> soundEnabled=value); }
    void setMuted(boolean value) { dispatch(() -> muted=value); }
    private void publish() {
        if(closed || mGame==null) return;
        host.frame(new Frame(display.screen,display.small,ourScores,ourHiScores,
                mGame.speed,mGame.level,choice,mGame.getType(),paused || hostPaused,soundEnabled && !muted));
    }
    private void cancelTimers() {
        for(Timer timer:new ArrayList<>(timers)) timer.cancel();
        timers.clear();
    }
    public void close() {
        if(closed) return;
        closed=true; hostPaused=true; scheduler.close();
    }
    private void startGame(String type) { startGame(type,0,0); }
    private void startGame(String type,int level,int speed) {
        if(closed) return;
        if(mGame!=null) mGame.setEnd();
        cancelTimers(); generation++; display.clearSmallScreen();
        level=Math.max(0,Math.min(10,level)); speed=Math.max(0,Math.min(10,speed));
        if("CHOOSE".equals(type)) {
            paused=false;
            mGame=new ChooseGame();
            ((ChooseGame)mGame).showFrame(1);
        } else if("GAMEOVER".equals(type)) {
            paused=false; mGame=new GameOver(10,20);
        } else {
            paused=false; setGameHiScores(type);
            switch(type) {
                case "TETRIS": mGame=new Tetris(10,20,level,speed); break;
                case "RACING": mGame=new Racing(10,20,level,speed); break;
                case "SNAKE": mGame=new Snake(10,20,level,speed); break;
                case "ARKANOID": mGame=new Arkanoid(10,20,level,speed); break;
                case "FROGGER": mGame=new Frogger(10,20,level,speed); break;
                default: throw new IllegalArgumentException(type);
            }
            mGame.reDraw();
        }
    }
    private void gameOver() { ourScores=0; startGame("GAMEOVER"); }
    private void setPaused() { paused=!paused; if(paused) clearHeld(); }
    private void playSound(int id,boolean vibration) {
        if(soundEnabled && !muted && !hostPaused && !closed) host.sound(id);
    }
    private void addScores(int amount) {
        ourScores=Math.min(999900,ourScores+amount);
        if(ourScores>ourHiScores && mGame!=null) {
            ourHiScores=ourScores; host.saveHighScore(mGame.getType(),ourHiScores);
        }
    }
    private void setGameHiScores(String game) { ourHiScores=host.loadHighScore(game); }

    private abstract class TimerTask implements Runnable {
        boolean cancelled;
        public boolean cancel() { cancelled=true; return true; }
    }
    private final class Timer {
        private final ArrayList<Cancellation> pending=new ArrayList<>();
        private final int owner=generation;
        private boolean cancelled;
        Timer() { timers.add(this); }
        void scheduleAtFixedRate(TimerTask task,long delay,long period) {
            if(cancelled) return;
            pending.add(scheduler.repeat(() -> {
                if(closed || cancelled || task.cancelled || generation!=owner || hostPaused) return;
                if(paused && isPlaying()) return;
                guarded(task);
            },Math.max(0,delay),Math.max(1,period)));
        }
        void cancel() { cancelled=true; for(Cancellation c:pending) c.cancel(); pending.clear(); timers.remove(this); }
        int purge() { return 0; }
    }
    private final class Display {
        final boolean[][] screen=new boolean[10][20],small=new boolean[4][4];
        void clearScreen() { for(boolean[] col:screen) Arrays.fill(col,false); }
        void clearSmallScreen() { for(boolean[] col:small) Arrays.fill(col,false); }
        void fillScreen() { for(boolean[] col:screen) Arrays.fill(col,true); }
        void paintImage(boolean[][] image) { for(int x=0;x<10;x++) System.arraycopy(image[x],0,screen[x],0,20); }
        void paintSmallImage(boolean[][] image) { for(int x=0;x<4;x++) System.arraycopy(image[x],0,small[x],0,4); }
        void smallToTrue(int x,int y) { small[x][y]=true; }
        void toTrue(int x,int y) { screen[x][y]=true; }
        void toFalse(int x,int y) { screen[x][y]=false; }
        void refreshUI() { }
        void loadImage(String name) {
            try {
                String image=host.readImage(name).replace("\n", "").replace("\r", "")
                        .replace("\t", "").replace("\f", "").replace("\b", "");
                if(image.length()<200) throw new IOException("Short brick image: "+name);
                for(int i=0;i<200;i++) screen[i%10][i/10]=image.charAt(i)=='0';
            } catch(IOException failure) { throw new IllegalStateException(failure); }
        }
        void gameOver(int x,int y) {
            x=Math.max(0,Math.min(6,x)); y=Math.max(0,Math.min(16,y));
            for(int frame=0;frame<7 && !closed;frame++) {
                for(int i=0;i<4;i++) for(int j=0;j<4;j++) toFalse(x+i,y+j);
                publish(); if(!sleep(50)) return;
                for(int i=0;i<4;i++) for(int j=0;j<4;j++) if(i==j || i==Math.abs(j-3)) toTrue(x+i,y+j);
                publish(); if(frame!=6 && !sleep(80)) return;
            }
        }
        private boolean sleep(long ms) {
            try { Thread.sleep(ms); return !closed; }
            catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); return false; }
        }
    }

    // BEGIN IMPORTED GAME RULES -- original class/method names retained for traceability.

    // Original Game
    private abstract class Game {
        public int level;
        public int speed;

        public abstract void down();

        public abstract String getType();

        abstract boolean isGameOver();

        public abstract void left();

        public abstract void next();

        public abstract void pause();

        public abstract void right();

        public abstract void rotate();

        public abstract void setEnd();

        public abstract void up();

        public void reDraw() {
        }

        public void end() { setEnd(); }
    }

    // Original ChooseGame
    private class ChooseGame extends Game {
        private static final int GAMES_NUMBER = 5;
        public String TYPE;
        public boolean end;
        private int i = 1;
        private Timer timer;

        public ChooseGame() {
            this.TYPE = "CHOOSE";
            this.TYPE = "CHOOSE";
            animateFrame();
            this.end = false;
        }

        @Override
        public void left() {
            if (this.level > 0) {
                this.level--;
            } else {
                this.level = 10;
            }
            display.refreshUI();
        }

        @Override
        public void right() {
            if (this.level < 10) {
                this.level++;
            } else {
                this.level = 0;
            }
            display.refreshUI();
        }

        @Override
        public void up() {
            if (this.speed < 10) {
                this.speed++;
            } else {
                this.speed = 0;
            }
            display.refreshUI();
        }

        @Override
        public void down() {
            if (this.speed > 0) {
                this.speed--;
            } else {
                this.speed = 10;
            }
            display.refreshUI();
        }

        @Override
        public void rotate() {
            nextGame();
        }

        @Override
        public void next() {
        }

        @Override
        public String getType() {
            return this.TYPE;
        }

        private void nextGame() {
            if (choice + 1 > 5) {
                choice = 1;
            } else {
                choice++;
            }
            this.timer.cancel();
            animateFrame();
        }

        public void showFrame(int frame) {
            switch (choice) {
                case 1:
                    switch (frame) {
                        case 1:
                            display.loadImage("a1_1.txt");
                            break;
                        case 2:
                            display.loadImage("a1_2.txt");
                            break;
                        case 3:
                            display.loadImage("a1_3.txt");
                            break;
                        case 4:
                            display.loadImage("a1_4.txt");
                            break;
                    }
                    BrickCore.this.setGameHiScores("TETRIS");
                    break;
                case 2:
                    switch (frame) {
                        case 1:
                            display.loadImage("b1_1.txt");
                            break;
                        case 2:
                            display.loadImage("b1_2.txt");
                            break;
                        case 3:
                            display.loadImage("b1_3.txt");
                            break;
                        case 4:
                            display.loadImage("b1_4.txt");
                            break;
                    }
                    BrickCore.this.setGameHiScores("RACING");
                    break;
                case 3:
                    switch (frame) {
                        case 1:
                            display.loadImage("c1_1.txt");
                            break;
                        case 2:
                            display.loadImage("c1_2.txt");
                            break;
                        case 3:
                            display.loadImage("c1_3.txt");
                            break;
                        case 4:
                            display.loadImage("c1_4.txt");
                            break;
                    }
                    BrickCore.this.setGameHiScores("SNAKE");
                    break;
                case 4:
                    switch (frame) {
                        case 1:
                            display.loadImage("d1_1.txt");
                            break;
                        case 2:
                            display.loadImage("d1_2.txt");
                            break;
                        case 3:
                            display.loadImage("d1_3.txt");
                            break;
                        case 4:
                            display.loadImage("d1_4.txt");
                            break;
                    }
                    BrickCore.this.setGameHiScores("ARKANOID");
                    break;
                case 5:
                    switch (frame) {
                        case 1:
                            display.loadImage("e1_1.txt");
                            break;
                        case 2:
                            display.loadImage("e1_2.txt");
                            break;
                        case 3:
                            display.loadImage("e1_3.txt");
                            break;
                        case 4:
                            display.loadImage("e1_4.txt");
                            break;
                    }
                    BrickCore.this.setGameHiScores("FROGGER");
                    break;
            }
            display.refreshUI();
        }

        private void animateFrame() {
            TimerTask task = new TimerTask() { 
                @Override
                public void run() {
                    if (BrickCore.this.mGame != null) {
                        if (BrickCore.this.mGame.getType() != "CHOOSE" || ChooseGame.this.end) {
                            if (ChooseGame.this.timer != null) {
                                ChooseGame.this.timer.cancel();
                                ChooseGame.this.timer.purge();
                                return;
                            }
                            return;
                        }
                        if (ChooseGame.this.i > 3) {
                            ChooseGame.this.i = 1;
                        } else {
                            ChooseGame.this.i++;
                        }
                        ChooseGame.this.showFrame(ChooseGame.this.i);
                    }
                }
            };
            this.timer = new Timer();
            this.timer.scheduleAtFixedRate(task, 0L, 1200L);
        }

        @Override
        public void setEnd() {
            this.timer.cancel();
            this.end = true;
        }

        @Override
        boolean isGameOver() {
            return false;
        }

        @Override
        public void pause() throws IllegalStateException {
            switch (choice) {
                case 1:
                    BrickCore.this.startGame("TETRIS", this.level, this.speed);
                    break;
                case 2:
                    BrickCore.this.startGame("RACING", this.level, this.speed);
                    break;
                case 3:
                    BrickCore.this.startGame("SNAKE", this.level, this.speed);
                    break;
                case 4:
                    BrickCore.this.startGame("ARKANOID", this.level, this.speed);
                    break;
                case 5:
                    BrickCore.this.startGame("FROGGER", this.level, this.speed);
                    break;
            }
        }
    }

    // Original Tetris
    private class Tetris extends Game {
        private Timer accelerationTimer;
        private Timer accelerationTimer2;
        private int count;
        private boolean[][] curField;
        private Figure figure;
        private int mCols;
        private boolean[][] mField;
        private int mRows;
        private int nextFigure;
        private TimerTask task;
        private Timer timer;
        public final String TYPE = "TETRIS";
        public boolean end = false;
        private boolean deleting = false;
        private int herCount = 0;

        public Tetris(int columns, int rows, int nLevel, int nSpeed) {
            this.mCols = columns;
            this.mRows = rows;
            Random generator = new Random();
            this.nextFigure = generator.nextInt(7);
            this.mField = (boolean[][]) Array.newInstance((Class<?>) Boolean.TYPE, columns, rows + 1);
            this.curField = (boolean[][]) Array.newInstance((Class<?>) Boolean.TYPE, columns, rows + 1);
            for (int i = 0; i < this.mCols; i++) {
                this.mField[i][rows] = true;
                this.curField[i][rows] = true;
            }
            this.level = nLevel;
            this.speed = nSpeed;
            this.figure = new Figure();
            reDraw();
            this.task = new TimerTask() { 
                @Override
                public void run() {
                    if (BrickCore.this.mGame != null && !BrickCore.this.paused && !Tetris.this.deleting) {
                        if (BrickCore.this.mGame.getType() != "TETRIS" || Tetris.this.end) {
                            Tetris.this.timer.cancel();
                            Tetris.this.timer.purge();
                        } else {
                            Tetris.this.next();
                        }
                    }
                }
            };
            this.timer = new Timer();
            this.timer.scheduleAtFixedRate(this.task, 0L, 500 - (this.speed * 40));
        }

        @Override
        public void reDraw() {
            for (int i = 0; i < this.mCols; i++) {
                for (int j = 0; j < this.mRows; j++) {
                    this.curField[i][j] = this.mField[i][j];
                }
            }
            if (this.figure != null) {
                for (int i2 = 1; i2 < 5; i2++) {
                    if (this.figure.fCoords[2][i2] + this.figure.posY >= 0) {
                        this.curField[this.figure.posX + this.figure.fCoords[1][i2]][this.figure.posY + this.figure.fCoords[2][i2]] = true;
                    }
                }
            }
            display.paintImage(this.curField);
        }

        public void deleteRows() {
            this.deleting = true;
            int oCount = 0;
            final int[] blinkLines = new int[4];
            for (int i = 0; i < this.mRows; i++) {
                boolean flag = true;
                for (int j = 0; j < this.mCols; j++) {
                    if (!this.mField[j][i]) {
                        flag = false;
                    }
                }
                if (flag) {
                    blinkLines[oCount] = i;
                    oCount++;
                }
            }
            if (oCount > 0) {
                final int count = oCount;
                TimerTask task = new TimerTask() { 
                    int iterCount = 0;

                    @Override
                    public void run() {
                        if (this.iterCount > 9) {
                            for (int i2 = 0; i2 < count; i2++) {
                                for (int j2 = blinkLines[i2]; j2 > 0; j2--) {
                                    for (int n = 0; n < Tetris.this.mCols; n++) {
                                        Tetris.this.mField[n][j2] = Tetris.this.mField[n][j2 - 1];
                                    }
                                }
                            }
                            Tetris.this.deleting = false;
                            this.iterCount = 0;
                            Tetris.this.accelerationTimer2.cancel();
                            Tetris.this.accelerationTimer2.purge();
                            return;
                        }
                        if (this.iterCount == 1) {
                            BrickCore.this.playSound(7, true);
                        }
                        Tetris.this.deleting = true;
                        for (int i3 = 0; i3 < count; i3++) {
                            if (i3 % 2 != 0) {
                                display.toFalse((Tetris.this.mCols - this.iterCount) - 1, blinkLines[i3]);
                            } else {
                                display.toFalse(this.iterCount, blinkLines[i3]);
                            }
                        }
                        this.iterCount++;
                    }
                };
                if (this.accelerationTimer2 != null) {
                    this.accelerationTimer2.cancel();
                    this.accelerationTimer2.purge();
                }
                this.accelerationTimer2 = new Timer();
                this.accelerationTimer2.scheduleAtFixedRate(task, 0L, 50L);
            } else {
                this.deleting = false;
            }
            switch (oCount) {
                case 0:
                    oCount = 0;
                    break;
                case 1:
                    oCount = 100;
                    this.count++;
                    break;
                case 2:
                    oCount = 300;
                    this.count += 2;
                    break;
                case 3:
                    oCount = 600;
                    this.count += 3;
                    break;
                case 4:
                    oCount = 1000;
                    this.count += 4;
                    break;
            }
            if (oCount != 0) {
                BrickCore.this.addScores(oCount);
            }
        }

        @Override
        public void next() {
            if (!isGameOver() && !this.end) {
                if (this.count >= 30 && this.speed != 10) {
                    if (this.herCount < 10) {
                        BrickCore.this.addScores(100);
                        this.herCount++;
                        BrickCore.this.playSound(8, true);
                    } else {
                        this.speed++;
                        this.timer.cancel();
                        this.timer.purge();
                        this.herCount = 0;
                        this.task.cancel();
                        this.task = new TimerTask() { 
                            @Override
                            public void run() {
                                if (BrickCore.this.mGame != null && !BrickCore.this.paused && !Tetris.this.deleting) {
                                    if (BrickCore.this.mGame.getType() != "TETRIS" || Tetris.this.end) {
                                        Tetris.this.timer.cancel();
                                    } else {
                                        Tetris.this.next();
                                    }
                                }
                            }
                        };
                        this.timer = new Timer();
                        this.timer.scheduleAtFixedRate(this.task, 0L, 500 - (this.speed * 40));
                        this.count = 0;
                    }
                } else {
                    boolean flag = true;
                    for (int i = 1; i < 5; i++) {
                        if (this.figure.fCoords[2][i] + this.figure.posY >= 0 && this.mField[this.figure.posX + this.figure.fCoords[1][i]][this.figure.posY + this.figure.fCoords[2][i] + 1]) {
                            flag = false;
                        }
                    }
                    if (flag) {
                        this.figure.down();
                        reDraw();
                        display.paintImage(this.curField);
                    } else {
                        for (int i2 = 0; i2 < this.mCols; i2++) {
                            for (int j = 0; j < this.mRows; j++) {
                                this.mField[i2][j] = this.curField[i2][j];
                            }
                        }
                        display.paintImage(this.curField);
                        deleteRows();
                        this.figure = new Figure();
                        reDraw();
                    }
                }
                display.refreshUI();
                return;
            }
            BrickCore.this.gameOver();
        }

        @Override
        public boolean isGameOver() {
            boolean flag = false;
            for (int i = 0; i < this.mCols; i++) {
                if (this.mField[i][0]) {
                    flag = true;
                }
            }
            if (flag) {
                this.end = true;
            }
            return flag;
        }

        @Override
        public void left() {
            this.figure.left();
            reDraw();
            if (BrickCore.this.longPressedLeft) {
                TimerTask task = new TimerTask() { 
                    @Override
                    public void run() {
                        if (BrickCore.this.longPressedLeft && !Tetris.this.end) {
                            if (!Tetris.this.deleting) {
                                Tetris.this.figure.left();
                                Tetris.this.reDraw();
                                return;
                            }
                            return;
                        }
                        Tetris.this.accelerationTimer.cancel();
                        Tetris.this.accelerationTimer.purge();
                    }
                };
                if (this.accelerationTimer != null) {
                    this.accelerationTimer.cancel();
                    this.accelerationTimer.purge();
                }
                this.accelerationTimer = new Timer();
                this.accelerationTimer.scheduleAtFixedRate(task, 170L, 100L);
            }
        }

        @Override
        public void right() {
            this.figure.right();
            reDraw();
            if (BrickCore.this.longPressedRight) {
                TimerTask task = new TimerTask() { 
                    @Override
                    public void run() {
                        if (BrickCore.this.longPressedRight && !Tetris.this.end) {
                            if (!Tetris.this.deleting) {
                                Tetris.this.figure.right();
                                Tetris.this.reDraw();
                                return;
                            }
                            return;
                        }
                        Tetris.this.accelerationTimer.cancel();
                        Tetris.this.accelerationTimer.purge();
                    }
                };
                if (this.accelerationTimer != null) {
                    this.accelerationTimer.cancel();
                    this.accelerationTimer.purge();
                }
                this.accelerationTimer = new Timer();
                this.accelerationTimer.scheduleAtFixedRate(task, 170L, 100L);
            }
        }

        @Override
        public void rotate() {
            this.figure.rotate();
            reDraw();
        }

        @Override
        public void down() {
            if (BrickCore.this.longPressedDown) {
                TimerTask task = new TimerTask() { 
                    @Override
                    public void run() {
                        if (BrickCore.this.longPressedDown && !Tetris.this.end) {
                            if (!Tetris.this.deleting) {
                                Tetris.this.next();
                            }
                        } else {
                            Tetris.this.accelerationTimer.cancel();
                            Tetris.this.accelerationTimer.purge();
                        }
                    }
                };
                if (this.accelerationTimer != null) {
                    this.accelerationTimer.cancel();
                    this.accelerationTimer.purge();
                }
                this.accelerationTimer = new Timer();
                this.accelerationTimer.scheduleAtFixedRate(task, 0L, 55L);
            }
        }

        public class Figure {
            public int[][] fCoords;
            public int posX;
            public int posY;
            public int rotate;
            private int type;

            Figure() {
                this.type = Tetris.this.nextFigure;
                Random generator = new Random();
                this.rotate = generator.nextInt(3) + 1;
                this.fCoords = (int[][]) Array.newInstance((Class<?>) Integer.TYPE, 3, 5);
                System.arraycopy(drawFigure(this.type, this.rotate), 0, this.fCoords, 0, this.fCoords.length);
                int counter = 0;
                for (int i = 1; i < 5; i++) {
                    if (this.fCoords[2][i] > counter) {
                        counter = this.fCoords[2][i];
                    }
                }
                this.posX = 4;
                this.posY = 0 - counter;
                for (int i2 = 1; i2 < 5; i2++) {
                    if (this.fCoords[2][i2] + this.posY >= 0) {
                        Tetris.this.curField[this.fCoords[1][i2] + this.posX][this.fCoords[2][i2] + this.posY] = true;
                    }
                }
                Tetris.this.nextFigure = generator.nextInt(7);
                boolean[][] addDisplay = (boolean[][]) Array.newInstance((Class<?>) Boolean.TYPE, 4, 4);
                int[][] nCoords = drawFigure(Tetris.this.nextFigure, 1);
                for (int i3 = 1; i3 < 5; i3++) {
                    addDisplay[nCoords[1][i3]][nCoords[2][i3]] = true;
                }
                display.paintSmallImage(addDisplay);
            }

            private int[][] drawFigure(int fType, int mRotate) {
                int[][] retCoords = (int[][]) Array.newInstance((Class<?>) Integer.TYPE, 3, 5);
                switch (fType) {
                    case 0:
                        switch (mRotate) {
                            case 1:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 0;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 1;
                                retCoords[2][3] = 1;
                                retCoords[1][4] = 1;
                                retCoords[2][4] = 2;
                                break;
                            case 2:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 0;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 1;
                                retCoords[2][3] = 1;
                                retCoords[1][4] = 2;
                                retCoords[2][4] = 1;
                                break;
                            case 3:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 2;
                                retCoords[1][3] = 1;
                                retCoords[2][3] = 1;
                                retCoords[1][4] = 2;
                                retCoords[2][4] = 1;
                                break;
                            case 4:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 2;
                                retCoords[1][2] = 0;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 1;
                                retCoords[2][3] = 1;
                                retCoords[1][4] = 2;
                                retCoords[2][4] = 1;
                                break;
                        }
                        return retCoords;
                    case 1:
                        switch (mRotate) {
                            case 1:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 1;
                                retCoords[1][2] = 2;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 1;
                                retCoords[2][3] = 2;
                                retCoords[1][4] = 0;
                                retCoords[2][4] = 2;
                                break;
                            case 2:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 2;
                                retCoords[2][3] = 1;
                                retCoords[1][4] = 2;
                                retCoords[2][4] = 2;
                                break;
                            case 3:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 1;
                                retCoords[1][2] = 2;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 1;
                                retCoords[2][3] = 2;
                                retCoords[1][4] = 0;
                                retCoords[2][4] = 2;
                                break;
                            case 4:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 2;
                                retCoords[2][3] = 1;
                                retCoords[1][4] = 2;
                                retCoords[2][4] = 2;
                                break;
                        }
                        return retCoords;
                    case 2:
                        switch (mRotate) {
                            case 1:
                                retCoords[1][1] = 0;
                                retCoords[2][1] = 1;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 1;
                                retCoords[2][3] = 2;
                                retCoords[1][4] = 2;
                                retCoords[2][4] = 2;
                                break;
                            case 2:
                                retCoords[1][1] = 2;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 2;
                                retCoords[2][3] = 1;
                                retCoords[1][4] = 1;
                                retCoords[2][4] = 2;
                                break;
                            case 3:
                                retCoords[1][1] = 0;
                                retCoords[2][1] = 1;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 1;
                                retCoords[2][3] = 2;
                                retCoords[1][4] = 2;
                                retCoords[2][4] = 2;
                                break;
                            case 4:
                                retCoords[1][1] = 2;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 2;
                                retCoords[2][3] = 1;
                                retCoords[1][4] = 1;
                                retCoords[2][4] = 2;
                                break;
                        }
                        return retCoords;
                    case 3:
                        switch (mRotate) {
                            case 1:
                                retCoords[1][1] = 0;
                                retCoords[2][1] = 1;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 2;
                                retCoords[2][3] = 1;
                                retCoords[1][4] = 2;
                                retCoords[2][4] = 0;
                                break;
                            case 2:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 1;
                                retCoords[2][3] = 2;
                                retCoords[1][4] = 2;
                                retCoords[2][4] = 2;
                                break;
                            case 3:
                                retCoords[1][1] = 0;
                                retCoords[2][1] = 1;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 2;
                                retCoords[2][3] = 1;
                                retCoords[1][4] = 0;
                                retCoords[2][4] = 2;
                                break;
                            case 4:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 0;
                                retCoords[2][2] = 0;
                                retCoords[1][3] = 1;
                                retCoords[2][3] = 1;
                                retCoords[1][4] = 1;
                                retCoords[2][4] = 2;
                                break;
                        }
                        return retCoords;
                    case 4:
                        switch (mRotate) {
                            case 1:
                                retCoords[1][1] = 0;
                                retCoords[2][1] = 1;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 2;
                                retCoords[2][3] = 1;
                                retCoords[1][4] = 2;
                                retCoords[2][4] = 2;
                                break;
                            case 2:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 1;
                                retCoords[2][3] = 2;
                                retCoords[1][4] = 0;
                                retCoords[2][4] = 2;
                                break;
                            case 3:
                                retCoords[1][1] = 0;
                                retCoords[2][1] = 1;
                                retCoords[1][2] = 0;
                                retCoords[2][2] = 2;
                                retCoords[1][3] = 1;
                                retCoords[2][3] = 2;
                                retCoords[1][4] = 2;
                                retCoords[2][4] = 2;
                                break;
                            case 4:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 2;
                                retCoords[2][2] = 0;
                                retCoords[1][3] = 1;
                                retCoords[2][3] = 1;
                                retCoords[1][4] = 1;
                                retCoords[2][4] = 2;
                                break;
                        }
                        return retCoords;
                    case 5:
                        switch (mRotate) {
                            case 1:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 2;
                                retCoords[2][3] = 0;
                                retCoords[1][4] = 2;
                                retCoords[2][4] = 1;
                                break;
                            case 2:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 2;
                                retCoords[2][3] = 0;
                                retCoords[1][4] = 2;
                                retCoords[2][4] = 1;
                                break;
                            case 3:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 2;
                                retCoords[2][3] = 0;
                                retCoords[1][4] = 2;
                                retCoords[2][4] = 1;
                                break;
                            case 4:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 2;
                                retCoords[2][3] = 0;
                                retCoords[1][4] = 2;
                                retCoords[2][4] = 1;
                                break;
                        }
                        return retCoords;
                    case 6:
                        switch (mRotate) {
                            case 1:
                                retCoords[1][1] = 0;
                                retCoords[2][1] = 1;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 2;
                                retCoords[2][3] = 1;
                                retCoords[1][4] = 3;
                                retCoords[2][4] = 1;
                                break;
                            case 2:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 1;
                                retCoords[2][3] = 2;
                                retCoords[1][4] = 1;
                                retCoords[2][4] = 3;
                                break;
                            case 3:
                                retCoords[1][1] = 0;
                                retCoords[2][1] = 1;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 2;
                                retCoords[2][3] = 1;
                                retCoords[1][4] = 3;
                                retCoords[2][4] = 1;
                                break;
                            case 4:
                                retCoords[1][1] = 1;
                                retCoords[2][1] = 0;
                                retCoords[1][2] = 1;
                                retCoords[2][2] = 1;
                                retCoords[1][3] = 1;
                                retCoords[2][3] = 2;
                                retCoords[1][4] = 1;
                                retCoords[2][4] = 3;
                                break;
                        }
                        return retCoords;
                    default:
                        return retCoords;
                }
            }

            public void rotate() {
                int mRotate;
                int[][] virtCoords = (int[][]) Array.newInstance((Class<?>) Integer.TYPE, 3, 5);
                if (this.rotate == 4) {
                    mRotate = 1;
                } else {
                    mRotate = this.rotate + 1;
                }
                boolean flag = true;
                System.arraycopy(drawFigure(this.type, mRotate), 0, virtCoords, 0, virtCoords.length);
                for (int i = 1; i < 5; i++) {
                    if (virtCoords[1][i] + this.posX > Tetris.this.mCols - 1) {
                        for (int j = 1; j < 5; j++) {
                            virtCoords[1][j] = virtCoords[1][j] - 1;
                        }
                    }
                    if (virtCoords[1][i] + this.posX < 0) {
                        for (int j2 = 1; j2 < 5; j2++) {
                            int[] iArr = virtCoords[1];
                            iArr[j2] = iArr[j2] + 1;
                        }
                    }
                    // Port safety: the old APK skipped collision checks below the floor.
                    if (virtCoords[2][i] + this.posY >= Tetris.this.mRows) {
                        flag = false;
                    }
                    if (virtCoords[2][i] + this.posY >= 0 && virtCoords[1][i] + this.posX < 10 && virtCoords[2][i] + this.posY < 20 && Tetris.this.mField[virtCoords[1][i] + this.posX][virtCoords[2][i] + this.posY]) {
                        flag = false;
                    }
                }
                if (flag) {
                    System.arraycopy(virtCoords, 0, this.fCoords, 0, this.fCoords.length);
                    this.rotate = mRotate;
                }
            }

            public void down() {
                this.posY++;
            }

            public void left() {
                boolean flag = true;
                for (int i = 1; i < 5; i++) {
                    if ((this.fCoords[1][i] + this.posX) - 1 > Tetris.this.mCols - 1 || (this.fCoords[1][i] + this.posX) - 1 < 0) {
                        flag = false;
                    } else if (this.fCoords[2][i] + this.posY >= 0 && Tetris.this.mField[(this.fCoords[1][i] + this.posX) - 1][this.fCoords[2][i] + this.posY]) {
                        flag = false;
                    }
                }
                if (flag) {
                    this.posX--;
                }
            }

            public void right() {
                boolean flag = true;
                for (int i = 1; i < 5; i++) {
                    if (this.fCoords[1][i] + this.posX + 1 > Tetris.this.mCols - 1 || this.fCoords[1][i] + this.posX + 1 < 0) {
                        flag = false;
                    } else if (this.fCoords[2][i] + this.posY >= 0 && Tetris.this.mField[this.fCoords[1][i] + this.posX + 1][this.fCoords[2][i] + this.posY]) {
                        flag = false;
                    }
                }
                if (flag) {
                    this.posX++;
                }
            }
        }

        @Override
        public void up() {
        }

        @Override
        public String getType() {
            return "TETRIS";
        }

        @Override
        public void setEnd() {
            this.end = true;
            if (this.accelerationTimer != null) {
                this.accelerationTimer.cancel();
            }
            if (this.accelerationTimer2 != null) {
                this.accelerationTimer2.cancel();
            }
            this.timer.cancel();
        }

        @Override
        public void pause() {
            BrickCore.this.setPaused();
        }
    }

    // Original Racing
    private class Racing extends Game {
        private static final int NEXT_SPEED = 200;
        private Timer accelerationTimer;
        private int FIELD_X;
        private int FIELD_Y;
        private boolean[][] curField;
        private boolean[][] mField;
        private Timer timer;
        public String TYPE = "RACING";
        public boolean end = false;
        private int carPos = 1;
        private int count = 0;
        private int herCount = 0;

        public Racing(int fieldX, int fieldY, int startLevel, int startSpeed) {
            this.level = startLevel;
            this.speed = startSpeed;
            this.FIELD_X = fieldX;
            this.FIELD_Y = fieldY;
            this.mField = (boolean[][]) Array.newInstance((Class<?>) Boolean.TYPE, this.FIELD_X, this.FIELD_Y);
            this.curField = (boolean[][]) Array.newInstance((Class<?>) Boolean.TYPE, this.FIELD_X, this.FIELD_Y);
            TimerTask task = new TimerTask() { 
                @Override
                public void run() throws IllegalStateException {
                    if (BrickCore.this.mGame != null && !BrickCore.this.paused) {
                        if (BrickCore.this.mGame.getType() == "RACING" && !Racing.this.end) {
                            Racing.this.next();
                        } else {
                            Racing.this.setEnd();
                        }
                    }
                }
            };
            this.timer = new Timer();
            this.timer.scheduleAtFixedRate(task, 0L, 160 - (this.speed * 13));
            display.clearSmallScreen();
            for (int i = 0; i < lives; i++) {
                display.smallToTrue(i, 0);
            }
        }

        @Override
        public void left() {
            if (this.carPos - 1 >= 0 && !isGameOver()) {
                this.carPos--;
            }
            reDraw();
        }

        @Override
        public void right() {
            if (this.carPos + 1 <= 2 && !isGameOver()) {
                this.carPos++;
            }
            reDraw();
        }

        @Override
        public void up() {
        }

        @Override
        public void down() {
        }

        @Override
        public void rotate() {
            if (BrickCore.this.longPressedRotate) {
                TimerTask task = new TimerTask() { 
                    @Override
                    public void run() throws IllegalStateException {
                        if (!BrickCore.this.longPressedRotate || Racing.this.end) {
                            Racing.this.accelerationTimer.cancel();
                        } else {
                            Racing.this.next();
                            Racing.this.reDraw();
                        }
                    }
                };
                accelerationTimer = new Timer();
                accelerationTimer.scheduleAtFixedRate(task, 0L, 100L);
            } else if (accelerationTimer != null) {
                accelerationTimer.cancel();
            }
        }

        @Override
        public void next() throws IllegalStateException {
            if (!isGameOver()) {
                if (this.count >= NEXT_SPEED && this.speed != 10) {
                    if (this.herCount < 10) {
                        BrickCore.this.addScores(100);
                        this.herCount++;
                        BrickCore.this.playSound(8, true);
                    } else {
                        this.end = true;
                        BrickCore.this.startGame("RACING", this.level, this.speed + 1);
                    }
                } else {
                    for (int i = 0; i < this.FIELD_X; i++) {
                        for (int j = this.FIELD_Y - 2; j >= 0; j--) {
                            this.mField[i][j + 1] = this.mField[i][j];
                        }
                        this.mField[i][0] = false;
                    }
                    if (this.count % 3 != 0) {
                        this.mField[this.FIELD_X - 1][0] = true;
                    }
                    if (this.count % 12 == 0) {
                        Random generator = new Random();
                        int randNumber = generator.nextInt(2);
                        int randPos = generator.nextInt(3);
                        if (randNumber == 0) {
                            drawCar(randPos * 3, 0, false);
                        } else {
                            for (int j2 = 0; j2 < 3; j2++) {
                                if (randPos != j2) {
                                    drawCar(j2 * 3, 0, false);
                                }
                            }
                        }
                    }
                    if (this.count > 19 && (this.count + 4) % 12 == 0) {
                        BrickCore.this.addScores(100);
                        BrickCore.this.playSound(8, true);
                    }
                    for (int i2 = 0; i2 < this.FIELD_X; i2++) {
                        for (int j3 = 0; j3 < this.FIELD_Y; j3++) {
                            this.curField[i2][j3] = this.mField[i2][j3];
                        }
                    }
                    drawCar(this.carPos * 3, 16, true);
                    display.paintImage(this.curField);
                    this.count++;
                }
                display.refreshUI();
                return;
            }
            lives--;
            this.end = true;
            BrickCore.this.playSound(6, true);
            display.gameOver(this.carPos * 3, 16);
            if (lives > 0) {
                BrickCore.this.startGame("RACING", this.level, this.speed);
            } else {
                lives = 3;
                BrickCore.this.gameOver();
            }
        }

        private void drawCar(int posX, int posY, boolean where) {
            if (where) {
                this.curField[posX + 1][posY] = true;
                this.curField[posX][posY + 1] = true;
                this.curField[posX + 1][posY + 1] = true;
                this.curField[posX + 2][posY + 1] = true;
                this.curField[posX + 1][posY + 2] = true;
                this.curField[posX][posY + 3] = true;
                this.curField[posX + 2][posY + 3] = true;
                return;
            }
            this.mField[posX + 1][posY] = true;
            this.mField[posX][posY + 1] = true;
            this.mField[posX + 1][posY + 1] = true;
            this.mField[posX + 2][posY + 1] = true;
            this.mField[posX + 1][posY + 2] = true;
            this.mField[posX][posY + 3] = true;
            this.mField[posX + 2][posY + 3] = true;
        }

        @Override
        public String getType() {
            return this.TYPE;
        }

        @Override
        public void setEnd() {
            if (this.timer != null) {
                this.timer.cancel();
                this.timer.purge();
            }
            if (accelerationTimer != null) {
                accelerationTimer.cancel();
                accelerationTimer.purge();
            }
            this.end = true;
        }

        @Override
        public boolean isGameOver() {
            boolean flag = false;
            if (this.curField[(this.carPos * 3) + 1][16] && this.curField[(this.carPos * 3) + 1][15]) {
                flag = true;
            }
            if (this.mField[(this.carPos * 3) + 1][18] && this.curField[(this.carPos * 3) + 1][18]) {
                return true;
            }
            return flag;
        }

        @Override
        public void reDraw() {
            for (int i = 0; i < this.FIELD_X; i++) {
                for (int j = 0; j < this.FIELD_Y; j++) {
                    this.curField[i][j] = this.mField[i][j];
                }
            }
            drawCar(this.carPos * 3, 16, true);
            display.paintImage(this.curField);
        }

        @Override
        public void pause() {
            BrickCore.this.setPaused();
        }
    }

    // Original Snake
    private class Snake extends Game {
        private static final int NEXT_SPEED = 15;
        private Timer accelerationTimer;
        private Timer blinkTimer;
        private boolean[][] curField;
        private int[] food;
        private int herCount;
        private int mCols;
        private int mRows;
        public ArrayList<int[]> snakeCoords;
        private Timer timer;
        public final String TYPE = "SNAKE";
        public boolean end = false;
        private boolean started = false;
        private boolean rotated = false;
        private boolean blinks = false;
        private int count = 0;
        private short rateX = 1;
        private short rateY = 0;

        public Snake(int columns, int rows, int startLevel, int startSpeed) {
            this.mCols = columns;
            this.mRows = rows;
            this.level = startLevel;
            this.speed = startSpeed;
            this.herCount = 0;
            this.curField = (boolean[][]) Array.newInstance((Class<?>) Boolean.TYPE, columns, rows);
            this.food = new int[2];
            this.snakeCoords = new ArrayList<>();
            int[] co1 = {2, 0};
            this.snakeCoords.add(co1);
            int[] co2 = {1, 0};
            this.snakeCoords.add(co2);
            int[] co3 = new int[2];
            this.snakeCoords.add(co3);
            for (int i = 0; i < this.snakeCoords.size(); i++) {
                this.curField[this.snakeCoords.get(i)[0]][this.snakeCoords.get(i)[1]] = true;
            }
            drawFood();
            TimerTask task = new TimerTask() { 
                @Override
                public void run() throws IllegalStateException {
                    if (BrickCore.this.mGame != null && !BrickCore.this.paused) {
                        if (BrickCore.this.mGame.getType() != "SNAKE" || Snake.this.end) {
                            Snake.this.timer.cancel();
                            Snake.this.timer.purge();
                        } else if (Snake.this.rotated) {
                            Snake.this.rotated = false;
                        } else {
                            Snake.this.next();
                        }
                    }
                }
            };
            this.timer = new Timer();
            this.timer.scheduleAtFixedRate(task, 0L, 500 - (this.speed * 30));
            TimerTask task2 = new TimerTask() { 
                @Override
                public void run() {
                    if (BrickCore.this.mGame == null) {
                        Snake.this.blinkTimer.cancel();
                        Snake.this.blinkTimer.purge();
                        return;
                    }
                    if (BrickCore.this.mGame.getType() == "SNAKE" && !Snake.this.end) {
                        if (Snake.this.blinks) {
                            Snake.this.curField[Snake.this.food[0]][Snake.this.food[1]] = true;
                            Snake.this.blinks = false;
                        } else {
                            Snake.this.curField[Snake.this.food[0]][Snake.this.food[1]] = false;
                            Snake.this.blinks = true;
                        }
                        display.paintImage(Snake.this.curField);
                        return;
                    }
                    Snake.this.blinkTimer.cancel();
                    Snake.this.blinkTimer.purge();
                }
            };
            blinkTimer = new Timer();
            blinkTimer.scheduleAtFixedRate(task2, 0L, 5L);
            display.clearSmallScreen();
            for (int i2 = 0; i2 < lives; i2++) {
                display.smallToTrue(i2, 0);
            }
            reDraw();
        }

        @Override
        public void left() throws IllegalStateException {
            if (!this.started) {
                this.started = true;
                return;
            }
            if (this.rateX != 1 && this.rateX != -1) {
                this.rateX = (short) -1;
                this.rateY = (short) 0;
                this.rotated = true;
                next();
            }
        }

        @Override
        public void right() throws IllegalStateException {
            if (!this.started) {
                this.started = true;
                return;
            }
            if (this.rateX != -1 && this.rateX != 1) {
                this.rateX = (short) 1;
                this.rateY = (short) 0;
                this.rotated = true;
                next();
            }
        }

        @Override
        public void up() throws IllegalStateException {
            if (!this.started) {
                this.started = true;
                return;
            }
            if (this.rateY != 1 && this.rateY != -1) {
                this.rateY = (short) -1;
                this.rateX = (short) 0;
                this.rotated = true;
                next();
            }
        }

        @Override
        public void down() throws IllegalStateException {
            if (!this.started) {
                this.started = true;
                return;
            }
            if (this.rateY != -1 && this.rateY != 1) {
                this.rateY = (short) 1;
                this.rateX = (short) 0;
                this.rotated = true;
                next();
            }
        }

        private void drawFood() {
            Random generator1 = new Random();
            int x = generator1.nextInt(this.mCols);
            int y = generator1.nextInt(this.mRows);
            while (this.curField[x][y]) {
                x = generator1.nextInt(this.mCols);
                y = generator1.nextInt(this.mRows);
            }
            this.food[0] = x;
            this.food[1] = y;
        }

        @Override
        public void rotate() {
            if (!this.started) {
                this.started = true;
            }
            if (BrickCore.this.longPressedRotate) {
                TimerTask task = new TimerTask() { 
                    @Override
                    public void run() throws IllegalStateException {
                        if (!BrickCore.this.longPressedRotate || Snake.this.end) {
                            Snake.this.accelerationTimer.cancel();
                            Snake.this.accelerationTimer.purge();
                        } else {
                            Snake.this.next();
                        }
                    }
                };
                accelerationTimer = new Timer();
                accelerationTimer.scheduleAtFixedRate(task, 0L, 100L);
            } else if (accelerationTimer != null) {
                accelerationTimer.cancel();
                accelerationTimer.purge();
            }
        }

        @Override
        public void next() throws IllegalStateException {
            if (!isGameOver()) {
                if (this.started) {
                    if (this.count >= NEXT_SPEED) {
                        if (this.herCount < 10) {
                            BrickCore.this.addScores(100);
                            this.herCount++;
                            BrickCore.this.playSound(8, true);
                        } else {
                            this.end = true;
                            if (this.speed != 10) {
                                BrickCore.this.startGame("SNAKE", this.level, this.speed + 1);
                            } else {
                                BrickCore.this.startGame("SNAKE", this.level, this.speed);
                            }
                        }
                    } else {
                        if (this.snakeCoords.get(0)[0] + this.rateX == this.food[0] && this.snakeCoords.get(0)[1] + this.rateY == this.food[1]) {
                            this.count++;
                            BrickCore.this.playSound(8, true);
                            BrickCore.this.addScores(100);
                            display.refreshUI();
                            int[] newAss = {this.snakeCoords.get(this.snakeCoords.size() - 1)[0], this.snakeCoords.get(this.snakeCoords.size() - 1)[1]};
                            this.snakeCoords.add(newAss);
                            moveSnake();
                            reDraw();
                            drawFood();
                        } else {
                            moveSnake();
                        }
                        reDraw();
                        BrickCore.this.playSound(10, false);
                    }
                    display.refreshUI();
                    return;
                }
                return;
            }
            lives--;
            this.end = true;
            BrickCore.this.playSound(6, true);
            display.gameOver(this.snakeCoords.get(0)[0], this.snakeCoords.get(0)[1]);
            if (lives > 0) {
                BrickCore.this.startGame("SNAKE", this.level, this.speed);
            } else {
                lives = 3;
                BrickCore.this.gameOver();
            }
        }

        private void moveSnake() {
            for (int i = this.snakeCoords.size() - 1; i > 0; i--) {
                this.snakeCoords.set(i, this.snakeCoords.get(i - 1));
            }
            int[] newHead = {this.snakeCoords.get(0)[0] + this.rateX, this.snakeCoords.get(0)[1] + this.rateY};
            this.snakeCoords.set(0, newHead);
        }

        @Override
        public void reDraw() {
            for (int i = 0; i < this.mCols; i++) {
                for (int j = 0; j < this.mRows; j++) {
                    this.curField[i][j] = false;
                }
            }
            for (int i2 = 0; i2 < this.snakeCoords.size(); i2++) {
                this.curField[this.snakeCoords.get(i2)[0]][this.snakeCoords.get(i2)[1]] = true;
            }
            display.paintImage(this.curField);
        }

        @Override
        public String getType() {
            return "SNAKE";
        }

        @Override
        public void setEnd() {
            if (this.timer != null) {
                this.timer.cancel();
                this.timer.purge();
            }
            if (blinkTimer != null) {
                blinkTimer.cancel();
                blinkTimer.purge();
            }
            if (accelerationTimer != null) {
                accelerationTimer.cancel();
                accelerationTimer.purge();
            }
            this.end = true;
        }

        @Override
        boolean isGameOver() {
            boolean flag = false;
            if (this.snakeCoords.get(0)[0] + this.rateX < 0 || this.snakeCoords.get(0)[0] + this.rateX > this.mCols - 1 || this.snakeCoords.get(0)[1] + this.rateY < 0 || this.snakeCoords.get(0)[1] + this.rateY > this.mRows - 1) {
                flag = true;
            }
            for (int i = 1; i < this.snakeCoords.size(); i++) {
                if (this.rateX + this.snakeCoords.get(0)[0] == this.snakeCoords.get(i)[0]) {
                    if (this.rateY + this.snakeCoords.get(0)[1] == this.snakeCoords.get(i)[1]) {
                        return true;
                    }
                }
            }
            return flag;
        }

        @Override
        public void pause() {
            BrickCore.this.setPaused();
        }
    }

    // Original Arkanoid
    private class Arkanoid extends Game {
        private Timer accelerationTimer;
        private int FIELD_X;
        private int FIELD_Y;
        private int[] ball;
        private boolean[][] curField;
        private int herCount;
        private boolean hitted;
        private boolean[][] quads;
        private int racketPos;
        private int rateX;
        private int rateY;
        private Timer timer;
        public String TYPE = "ARKANOID";
        public boolean end = false;
        private boolean started = false;
        private boolean leave = true;
        private boolean nextRun = false;

        public Arkanoid(int fieldX, int fieldY, int startLevel, int startSpeed) {
            this.level = startLevel;
            this.speed = startSpeed;
            this.racketPos = 4;
            this.herCount = 0;
            this.FIELD_X = fieldX;
            this.FIELD_Y = fieldY;
            this.ball = new int[2];
            this.ball[0] = 5;
            this.ball[1] = 18;
            this.rateX = 1;
            this.rateY = -1;
            this.curField = (boolean[][]) Array.newInstance((Class<?>) Boolean.TYPE, this.FIELD_X, this.FIELD_Y);
            this.quads = (boolean[][]) Array.newInstance((Class<?>) Boolean.TYPE, this.FIELD_X, this.FIELD_Y);
            for (int i = 1; i < 9; i++) {
                this.quads[i][4] = true;
            }
            for (int i2 = 2; i2 < 8; i2++) {
                this.quads[i2][5] = true;
            }
            for (int i3 = 1; i3 < 9; i3++) {
                this.quads[i3][6] = true;
            }
            for (int i4 = 2; i4 < 8; i4++) {
                this.quads[i4][7] = true;
            }
            for (int i5 = 1; i5 < 9; i5++) {
                this.quads[i5][8] = true;
            }
            for (int i6 = this.racketPos; i6 < this.racketPos + 4; i6++) {
                this.curField[i6][19] = true;
            }
            this.curField[this.ball[0]][this.ball[1]] = true;
            TimerTask task = new TimerTask() { 
                @Override
                public void run() throws IllegalStateException {
                    if (BrickCore.this.mGame != null && !BrickCore.this.paused) {
                        if (BrickCore.this.mGame.getType() == "ARKANOID" && !Arkanoid.this.end) {
                            if (!Arkanoid.this.nextRun) {
                                Arkanoid.this.next();
                            }
                        } else {
                            Arkanoid.this.timer.cancel();
                            Arkanoid.this.timer.purge();
                        }
                    }
                }
            };
            this.timer = new Timer();
            this.timer.scheduleAtFixedRate(task, 0L, 150 - (this.speed * 13));
            display.clearSmallScreen();
            for (int i7 = 0; i7 < arkanoidLives; i7++) {
                display.smallToTrue(i7, 0);
            }
        }

        @Override
        public void left() {
            if (this.racketPos > 0) {
                this.racketPos--;
            }
            reDraw();
            if (BrickCore.this.longPressedLeft) {
                TimerTask task = new TimerTask() { 
                    @Override
                    public void run() {
                        if (BrickCore.this.longPressedLeft && !Arkanoid.this.end) {
                            if (Arkanoid.this.racketPos > 0) {
                                Arkanoid arkanoid = Arkanoid.this;
                                arkanoid.racketPos--;
                                Arkanoid.this.reDraw();
                                return;
                            }
                            return;
                        }
                        Arkanoid.this.accelerationTimer.cancel();
                        Arkanoid.this.accelerationTimer.purge();
                    }
                };
                if (accelerationTimer != null) {
                    accelerationTimer.cancel();
                    accelerationTimer.purge();
                }
                accelerationTimer = new Timer();
                accelerationTimer.scheduleAtFixedRate(task, 100L, 60L);
            }
        }

        @Override
        public void right() {
            if (this.racketPos < this.FIELD_X - 4) {
                this.racketPos++;
            }
            reDraw();
            if (BrickCore.this.longPressedRight) {
                TimerTask task = new TimerTask() { 
                    @Override
                    public void run() {
                        if (BrickCore.this.longPressedRight && !Arkanoid.this.end) {
                            if (Arkanoid.this.racketPos < Arkanoid.this.FIELD_X - 4) {
                                Arkanoid.this.racketPos++;
                                Arkanoid.this.reDraw();
                                return;
                            }
                            return;
                        }
                        Arkanoid.this.accelerationTimer.cancel();
                        Arkanoid.this.accelerationTimer.purge();
                    }
                };
                if (accelerationTimer != null) {
                    accelerationTimer.cancel();
                    accelerationTimer.purge();
                }
                accelerationTimer = new Timer();
                accelerationTimer.scheduleAtFixedRate(task, 100L, 60L);
            }
        }

        @Override
        public void up() {
        }

        @Override
        public void down() {
        }

        @Override
        public void rotate() {
            if (!this.started) {
                this.started = true;
            }
            if (BrickCore.this.longPressedRotate) {
                TimerTask task = new TimerTask() { 
                    @Override
                    public void run() throws IllegalStateException {
                        if (BrickCore.this.longPressedRotate && !Arkanoid.this.end) {
                            if (!Arkanoid.this.nextRun) {
                                Arkanoid.this.next();
                            }
                            Arkanoid.this.reDraw();
                        } else {
                            Arkanoid.this.accelerationTimer.cancel();
                            Arkanoid.this.accelerationTimer.purge();
                            Arkanoid.this.nextRun = false;
                        }
                    }
                };
                if (accelerationTimer != null) {
                    accelerationTimer.cancel();
                    accelerationTimer.purge();
                }
                accelerationTimer = new Timer();
                accelerationTimer.scheduleAtFixedRate(task, 0L, 100L);
                return;
            }
            if (accelerationTimer != null) {
                accelerationTimer.cancel();
                accelerationTimer.purge();
            }
        }

        @Override
        public void pause() {
            BrickCore.this.setPaused();
        }

        @Override
        public void next() throws IllegalStateException {
            if (!isGameOver()) {
                this.nextRun = true;
                if (this.started) {
                    if (ckeckQuads()) {
                        if (this.herCount < 10) {
                            BrickCore.this.addScores(100);
                            this.herCount++;
                            BrickCore.this.playSound(8, true);
                        } else {
                            this.end = true;
                            if (this.speed != 10) {
                                BrickCore.this.startGame("ARKANOID", this.level, this.speed + 1);
                            } else {
                                BrickCore.this.startGame("ARKANOID", this.level, this.speed);
                            }
                        }
                    } else {
                        this.hitted = false;
                        if (this.ball[0] + this.rateX >= 0 && this.ball[0] + this.rateX <= 9 && this.ball[1] + this.rateY < 0) {
                            this.rateY = -this.rateY;
                            BrickCore.this.playSound(9, true);
                        } else if ((this.ball[0] + this.rateX < 0 || this.ball[0] + this.rateX > 9) && this.ball[1] + this.rateY < 0) {
                            this.rateY = -this.rateY;
                            this.rateX = -this.rateX;
                            BrickCore.this.playSound(9, true);
                        } else if (this.curField[this.ball[0]][this.ball[1] + this.rateY] && (this.ball[0] + this.rateX < 0 || this.ball[0] + this.rateX > 9)) {
                            if (this.quads[this.ball[0]][this.ball[1] + this.rateY]) {
                                this.quads[this.ball[0]][this.ball[1] + this.rateY] = false;
                                BrickCore.this.addScores(100);
                            } else {
                                this.hitted = true;
                            }
                            this.rateY = -this.rateY;
                            this.rateX = -this.rateX;
                            BrickCore.this.playSound(10, true);
                        } else if (!this.curField[this.ball[0] - this.rateX][this.ball[1] + this.rateY] && !this.curField[this.ball[0]][this.ball[1] + this.rateY] && (this.ball[0] + this.rateX < 0 || this.ball[0] + this.rateX > 9)) {
                            this.rateX = -this.rateX;
                            BrickCore.this.playSound(9, true);
                        } else if (!this.curField[this.ball[0]][this.ball[1] + this.rateY] && this.curField[this.ball[0] - this.rateX][this.ball[1] + this.rateY] && (this.ball[0] + this.rateX < 0 || this.ball[0] + this.rateX > 9)) {
                            if (this.quads[this.ball[0] - this.rateX][this.ball[1] + this.rateY]) {
                                this.quads[this.ball[0] - this.rateX][this.ball[1] + this.rateY] = false;
                                BrickCore.this.addScores(100);
                            } else {
                                this.hitted = true;
                            }
                            this.rateY = -this.rateY;
                            this.rateX = -this.rateX;
                            BrickCore.this.playSound(10, true);
                        } else if (this.curField[this.ball[0]][this.ball[1] + this.rateY] && this.curField[this.ball[0] + this.rateX][this.ball[1]]) {
                            this.quads[this.ball[0]][this.ball[1] + this.rateY] = false;
                            this.quads[this.ball[0] + this.rateX][this.ball[1]] = false;
                            BrickCore.this.addScores(200);
                            this.rateY = -this.rateY;
                            this.rateX = -this.rateX;
                            BrickCore.this.playSound(10, true);
                        } else if (!this.curField[this.ball[0]][this.ball[1] + this.rateY] && !this.curField[this.ball[0] + this.rateX][this.ball[1]] && this.curField[this.ball[0] + this.rateX][this.ball[1] + this.rateY]) {
                            if (this.quads[this.ball[0] + this.rateX][this.ball[1] + this.rateY]) {
                                this.quads[this.ball[0] + this.rateX][this.ball[1] + this.rateY] = false;
                                BrickCore.this.addScores(100);
                            } else {
                                this.hitted = true;
                            }
                            this.rateY = -this.rateY;
                            this.rateX = -this.rateX;
                            BrickCore.this.playSound(10, true);
                        } else if (this.curField[this.ball[0]][this.ball[1] + this.rateY] && !this.curField[this.ball[0] + this.rateX][this.ball[1]]) {
                            if (this.quads[this.ball[0]][this.ball[1] + this.rateY]) {
                                this.quads[this.ball[0]][this.ball[1] + this.rateY] = false;
                                BrickCore.this.addScores(100);
                            } else {
                                this.hitted = true;
                            }
                            this.rateY = -this.rateY;
                            BrickCore.this.playSound(10, true);
                        } else if (!this.curField[this.ball[0]][this.ball[1] + this.rateY] && this.curField[this.ball[0] + this.rateX][this.ball[1]]) {
                            if (this.quads[this.ball[0] + this.rateX][this.ball[1]]) {
                                this.quads[this.ball[0] + this.rateX][this.ball[1]] = false;
                                BrickCore.this.addScores(100);
                            }
                            this.rateX = -this.rateX;
                            BrickCore.this.playSound(10, true);
                        }
                        shiftBall();
                    }
                }
                display.refreshUI();
                reDraw();
            } else {
                arkanoidLives--;
                this.end = true;
                BrickCore.this.playSound(6, true);
                display.gameOver(this.racketPos, 16);
                if (arkanoidLives > 0) {
                    BrickCore.this.startGame("ARKANOID", this.level, this.speed);
                } else {
                    arkanoidLives = 3;
                    BrickCore.this.gameOver();
                }
            }
            this.nextRun = false;
        }

        @Override
        public String getType() {
            return this.TYPE;
        }

        @Override
        public void setEnd() {
            if (accelerationTimer != null) {
                accelerationTimer.cancel();
                accelerationTimer.purge();
            }
            this.timer.cancel();
            this.timer.purge();
            this.end = true;
        }

        @Override
        boolean isGameOver() {
            return this.ball[1] >= 19;
        }

        @Override
        public void reDraw() {
            for (int i = 0; i < this.FIELD_X; i++) {
                for (int j = 0; j < this.FIELD_Y; j++) {
                    this.curField[i][j] = false;
                }
            }
            for (int i2 = 0; i2 < 10; i2++) {
                for (int j2 = 0; j2 < 20; j2++) {
                    this.curField[i2][j2] = this.quads[i2][j2];
                }
            }
            for (int i3 = this.racketPos; i3 < this.racketPos + 4; i3++) {
                this.curField[i3][19] = true;
            }
            this.curField[this.ball[0]][this.ball[1]] = true;
            display.paintImage(this.curField);
        }

        private boolean ckeckQuads() {
            int count = 0;
            for (int i = 0; i < 10; i++) {
                for (int j = 0; j < 19; j++) {
                    if (!this.quads[i][j]) {
                        count++;
                    }
                }
            }
            if (count == 190) {
                return true;
            }
            return false;
        }

        private void shiftBall() {
            if (BrickCore.this.longPressedLeft && this.ball[1] == 18 && this.ball[0] > 0 && this.leave && this.hitted) {
                this.ball[0] = this.ball[0] - 1;
                this.rateX = -1;
                this.leave = false;
                return;
            }
            if (BrickCore.this.longPressedRight && this.ball[1] == 18 && this.ball[0] < 9 && this.leave && this.hitted) {
                this.ball[0] = this.ball[0] + 1;
                this.rateX = 1;
                this.leave = false;
                return;
            }
            this.leave = true;
            if (this.ball[0] + this.rateX < 10 && this.ball[1] + this.rateY < 20 && !this.curField[this.ball[0] + this.rateX][this.ball[1] + this.rateY]) {
                this.ball[0] = this.ball[0] + this.rateX;
                this.ball[1] = this.ball[1] + this.rateY;
            }
        }
    }

    // Original Frogger
    private class Frogger extends Game {
        private Timer blinkTimer;
        private boolean blinks;
        private boolean[][] curField;
        private boolean[][] helpField;
        private int mCols;
        private int mRows;
        private int[] man;
        private Timer timer;
        public final String TYPE = "FROGGER";
        private int manCount = 0;
        public boolean end = false;

        public Frogger(int columns, int rows, int startLevel, int startSpeed) {
            this.mCols = columns;
            this.mRows = rows;
            this.level = startLevel;
            this.speed = startSpeed;
            this.curField = (boolean[][]) Array.newInstance((Class<?>) Boolean.TYPE, columns, rows);
            this.helpField = (boolean[][]) Array.newInstance((Class<?>) Boolean.TYPE, columns, rows);
            this.man = new int[2];
            this.man[0] = 4;
            this.man[1] = 19;
            for (int i = 0; i < this.mCols; i++) {
                for (int j = 8; j < this.mRows; j += 2) {
                    this.curField[i][j] = true;
                }
            }
            for (int i2 = 2; i2 < 5; i2++) {
                this.curField[i2][17] = true;
            }
            for (int i3 = 4; i3 < 8; i3++) {
                this.curField[i3][15] = true;
            }
            for (int i4 = 2; i4 < 5; i4++) {
                this.curField[i4][13] = true;
            }
            this.curField[7][13] = true;
            this.curField[8][13] = true;
            for (int i5 = 0; i5 < 3; i5++) {
                this.curField[i5][11] = true;
            }
            this.curField[8][11] = true;
            this.curField[9][11] = true;
            for (int i6 = 1; i6 < 4; i6++) {
                this.curField[i6][9] = true;
            }
            for (int i7 = 6; i7 < 9; i7++) {
                this.curField[i7][9] = true;
            }
            for (int i8 = 0; i8 < 9; i8++) {
                for (int j2 = 0; j2 < 19; j2++) {
                    this.helpField[i8][j2] = this.curField[i8][j2];
                }
            }
            this.curField[this.man[0]][this.man[1]] = true;
            display.paintImage(this.curField);
            TimerTask task = new TimerTask() { 
                @Override
                public void run() throws IllegalStateException {
                    if (BrickCore.this.mGame != null && !BrickCore.this.paused) {
                        if (BrickCore.this.mGame.getType() != "FROGGER" || Frogger.this.end) {
                            Frogger.this.timer.cancel();
                            Frogger.this.timer.purge();
                        } else {
                            Frogger.this.next();
                            display.paintImage(Frogger.this.curField);
                        }
                    }
                }
            };
            this.timer = new Timer();
            this.timer.scheduleAtFixedRate(task, 0L, 700 - (this.speed * 30));
            TimerTask task2 = new TimerTask() { 
                @Override
                public void run() {
                    if (BrickCore.this.mGame == null) {
                        Frogger.this.blinkTimer.cancel();
                        Frogger.this.blinkTimer.purge();
                        return;
                    }
                    if (BrickCore.this.mGame.getType() == "FROGGER" && !Frogger.this.end) {
                        if (Frogger.this.blinks || Frogger.this.man[0] == 7) {
                            Frogger.this.curField[Frogger.this.man[0]][Frogger.this.man[1]] = true;
                            Frogger.this.blinks = false;
                        } else {
                            Frogger.this.curField[Frogger.this.man[0]][Frogger.this.man[1]] = false;
                            Frogger.this.blinks = true;
                        }
                        display.paintImage(Frogger.this.curField);
                        return;
                    }
                    Frogger.this.blinkTimer.cancel();
                    Frogger.this.blinkTimer.purge();
                }
            };
            blinkTimer = new Timer();
            blinkTimer.scheduleAtFixedRate(task2, 0L, 5L);
            display.clearSmallScreen();
            for (int i9 = 0; i9 < lives; i9++) {
                display.smallToTrue(i9, 0);
            }
        }

        @Override
        public void left() throws IllegalStateException {
            this.curField[this.man[0]][this.man[1]] = false;
            if (this.man[0] != 0) {
                this.man[0] = this.man[0] - 1;
            }
            checkCrash();
            drawMan();
        }

        @Override
        public void right() throws IllegalStateException {
            this.curField[this.man[0]][this.man[1]] = false;
            if (this.man[0] != 9) {
                this.man[0] = this.man[0] + 1;
            }
            checkCrash();
            drawMan();
        }

        @Override
        public void up() throws IllegalStateException {
            this.curField[this.man[0]][this.man[1]] = false;
            // Port safety: row 7 is the goal; extra keys must wait for its award tick.
            if (this.man[1] > 7) this.man[1] = this.man[1] - 2;
            checkCrash();
            drawMan();
        }

        @Override
        public void down() throws IllegalStateException {
            this.curField[this.man[0]][this.man[1]] = false;
            if (this.man[1] != 19) {
                this.man[1] = this.man[1] + 2;
            }
            checkCrash();
            drawMan();
        }

        @Override
        public void rotate() throws IllegalStateException {
            up();
        }

        @Override
        public void pause() {
            BrickCore.this.setPaused();
        }

        @Override
        public void next() throws IllegalStateException {
            this.curField[this.man[0]][this.man[1]] = false;
            checkCrash();
            roadMove();
            drawMan();
            checkNumbMan();
            display.paintImage(this.curField);
        }

        @Override
        public String getType() {
            return "FROGGER";
        }

        @Override
        public void setEnd() {
            if (this.timer != null) {
                this.timer.cancel();
                this.timer.purge();
            }
            if (blinkTimer != null) {
                blinkTimer.cancel();
                blinkTimer.purge();
            }
            this.end = true;
        }

        @Override
        boolean isGameOver() {
            return false;
        }

        public void roadMove() {
            Random generator1 = new Random();
            int x = generator1.nextInt(3) + 2;
            boolean[] roads = new boolean[5];
            for (int i = 0; i < 5; i++) {
                roads[i] = false;
            }
            Random generator2 = new Random();
            int y = generator2.nextInt(5);
            while (x != 0) {
                if (!roads[y]) {
                    x--;
                    roads[y] = true;
                    y = generator2.nextInt(5);
                } else {
                    y = generator2.nextInt(5);
                }
            }
            if (roads[0]) {
                boolean pervel = this.curField[0][17];
                for (int i2 = 0; i2 < 9; i2++) {
                    this.curField[i2][17] = this.curField[i2 + 1][17];
                }
                this.curField[9][17] = pervel;
            }
            if (roads[1]) {
                boolean pervel2 = this.curField[9][15];
                for (int i3 = 9; i3 > 0; i3--) {
                    this.curField[i3][15] = this.curField[i3 - 1][15];
                }
                this.curField[0][15] = pervel2;
            }
            if (roads[2]) {
                boolean pervel3 = this.curField[0][13];
                for (int i4 = 0; i4 < 9; i4++) {
                    this.curField[i4][13] = this.curField[i4 + 1][13];
                }
                this.curField[9][13] = pervel3;
            }
            if (roads[3]) {
                boolean pervel4 = this.curField[9][11];
                for (int i5 = 9; i5 > 0; i5--) {
                    this.curField[i5][11] = this.curField[i5 - 1][11];
                }
                this.curField[0][11] = pervel4;
            }
            if (roads[4]) {
                boolean pervel5 = this.curField[0][9];
                for (int i6 = 0; i6 < 9; i6++) {
                    this.curField[i6][9] = this.curField[i6 + 1][9];
                }
                this.curField[9][9] = pervel5;
            }
            for (int i7 = 0; i7 < 9; i7++) {
                for (int j = 0; j < 19; j++) {
                    this.helpField[i7][j] = this.curField[i7][j];
                }
            }
        }

        public void drawMan() {
            this.curField[this.man[0]][this.man[1]] = true;
        }

        public void checkNumbMan() throws IllegalStateException {
            if (this.man[1] == 7) {
                BrickCore.this.playSound(8, true);
                BrickCore.this.addScores(300);
                display.refreshUI();
                this.man[1] = 19;
                this.man[0] = 4;
                this.manCount++;
            }
            if (this.manCount == 5) {
                this.end = true;
                BrickCore.this.startGame("FROGGER", this.level, this.speed + 1);
                for (int i = 0; i < 5; i++) {
                    BrickCore.this.addScores(100);
                    display.refreshUI();
                }
            }
        }

        public void checkCrash() throws IllegalStateException {
            if (this.helpField[this.man[0]][this.man[1]]) {
                lives--;
                this.end = true;
                BrickCore.this.playSound(6, true);
                display.gameOver(this.man[0], this.man[1]);
                if (lives > 0) {
                    BrickCore.this.startGame("FROGGER", this.level, this.speed);
                } else {
                    lives = 3;
                    BrickCore.this.gameOver();
                }
            }
        }
    }

    // Original GameOver
    private class GameOver extends Game {
        private int FIELD_X;
        private int FIELD_Y;
        private int endLimitX;
        private int endLimitY;
        private Timer timer;
        public String TYPE = "GAMEOVER";
        private int beginLimitX = -1;
        private int beginLimitY = 0;
        private int countX = 0;
        private int countY = 0;
        private int count = 0;
        private int rate = 1;
        public boolean end = false;

        public GameOver(int fieldX, int fieldY) {
            this.FIELD_X = fieldX;
            this.FIELD_Y = fieldY;
            this.endLimitX = this.FIELD_X - 1;
            this.endLimitY = this.FIELD_Y - 1;
            TimerTask task = new TimerTask() { 
                @Override
                public void run() {
                    if (BrickCore.this.mGame != null) {
                        if (BrickCore.this.mGame.getType() != "GAMEOVER" || GameOver.this.end) {
                            if (GameOver.this.timer != null) {
                                GameOver.this.timer.cancel();
                                return;
                            }
                            return;
                        }
                        GameOver.this.next();
                    }
                }
            };
            this.timer = new Timer();
            this.timer.scheduleAtFixedRate(task, 0L, 20L);
            display.clearSmallScreen();
        }

        @Override
        public void left() {
            BrickCore.this.startGame("CHOOSE");
        }

        @Override
        public void right() {
            BrickCore.this.startGame("CHOOSE");
        }

        @Override
        public void up() {
            BrickCore.this.startGame("CHOOSE");
        }

        @Override
        public void down() {
            BrickCore.this.startGame("CHOOSE");
        }

        @Override
        public void rotate() {
            BrickCore.this.startGame("CHOOSE");
        }

        @Override
        public void next() {
            this.count++;
            if (this.count == this.FIELD_X * this.FIELD_Y) {
                BrickCore.this.startGame("CHOOSE");
            }
            display.toTrue(this.countX, this.countY);
            if (this.countX == this.endLimitX && this.countY == this.beginLimitY) {
                this.rate = 2;
                this.beginLimitX++;
            } else if (this.countX == this.endLimitX && this.countY == this.endLimitY) {
                this.beginLimitY++;
                this.rate = 3;
            } else if (this.countX == this.beginLimitX && this.countY == this.endLimitY) {
                this.endLimitX--;
                this.rate = 4;
            } else if (this.countX == this.beginLimitX && this.countY == this.beginLimitY) {
                this.endLimitY--;
                this.rate = 1;
            }
            switch (this.rate) {
                case 1:
                    this.countX++;
                    break;
                case 2:
                    this.countY++;
                    break;
                case 3:
                    this.countX--;
                    break;
                case 4:
                    this.countY--;
                    break;
            }
        }

        @Override
        public String getType() {
            return this.TYPE;
        }

        @Override
        public void setEnd() {
            this.timer.cancel();
            this.end = true;
        }

        @Override
        boolean isGameOver() {
            return false;
        }

        @Override
        public void pause() {
            BrickCore.this.mGame.setEnd();
            BrickCore.this.startGame("CHOOSE");
        }
    }

}
