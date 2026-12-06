package com.nokia.ultra;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.util.AttributeSet;
import android.util.Log;
import android.util.SparseBooleanArray;
import android.view.KeyEvent;
import android.view.View;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * The supplied Brick Game Simulator's LCD only, without its handset, ad or Activity.
 * The host supplies handset key down/up events and calls the three lifecycle methods.
 */
public final class BrickGameView extends View {
    private static final String ASSETS="brick-game/";
    private static final float SCREEN_WIDTH=172f, SCREEN_HEIGHT=220f;
    private static final int LCD_COLOR=0xffb1c2b1;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF target=new RectF();
    private final SharedPreferences preferences;
    private final SparseBooleanArray keyStates=new SparseBooleanArray();
    private final SoundPool soundPool;
    private final int[] soundIds=new int[11];
    private final Bitmap cell,empty,scoreLabel,highScoreLabel,speedLabel,levelLabel,musicIcon,pauseIcon;
    private final Typeface digits;
    private final BrickCore core;
    private volatile BrickCore.Frame frame;
    private volatile boolean released;
    private boolean independentSound;
    private volatile String failure;

    public BrickGameView(Context context) { this(context,null); }
    public BrickGameView(Context context,AttributeSet attrs) {
        super(context,attrs);
        setFocusable(true); setFocusableInTouchMode(true);
        setContentDescription("砖块游戏原版显示屏；方向键移动，5动作，0或左软键开始和暂停");
        preferences=context.getSharedPreferences("brick_original_1_12",Context.MODE_PRIVATE);
        independentSound=preferences.getBoolean("sound",true);
        cell=bitmap("cell.png"); empty=bitmap("empty.png");
        scoreLabel=bitmap("score.png"); highScoreLabel=bitmap("hiscore.png");
        speedLabel=bitmap("speed.png"); levelLabel=bitmap("level.png");
        musicIcon=bitmap("music.png"); pauseIcon=bitmap("pause.png");
        Typeface digital;
        try { digital=Typeface.createFromAsset(context.getAssets(),ASSETS+"DSDigital.ttf"); }
        catch(RuntimeException unavailable) { digital=Typeface.MONOSPACE; }
        digits=digital;
        AudioAttributes attributes=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
        soundPool=new SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attributes).build();
        String[] sounds={null,"change.mp3","change2.mp3","pause.mp3","sndon.mp3","sndoff.mp3",
                "bigboom.mp3","delete.mp3","add.mp3","wall.mp3","next.mp3"};
        for(int i=1;i<sounds.length;i++) {
            try(AssetFileDescriptor descriptor=context.getAssets().openFd(ASSETS+sounds[i])) {
                soundIds[i]=soundPool.load(descriptor,1);
            } catch(IOException | RuntimeException unavailable) {
                Log.w("BrickGame","Cannot load original sound "+sounds[i],unavailable);
            }
        }
        core=new BrickCore(new BrickCore.Host() {
            public String readImage(String name) throws IOException {
                try(InputStream stream=getContext().getAssets().open(ASSETS+name);
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream()) {
                    byte[] buffer=new byte[1024]; int count;
                    while((count=stream.read(buffer))!=-1) bytes.write(buffer,0,count);
                    return new String(bytes.toByteArray(),StandardCharsets.UTF_8);
                }
            }
            public int loadHighScore(String game) { return preferences.getInt("high_"+game,0); }
            public void saveHighScore(String game,int value) { preferences.edit().putInt("high_"+game,value).apply(); }
            public void frame(BrickCore.Frame value) {
                if(released) return;
                frame=value; postInvalidateOnAnimation();
            }
            public void sound(int id) {
                if(!released && id>0 && id<soundIds.length && soundIds[id]!=0)
                    soundPool.play(soundIds[id],1f,1f,1,0,1f);
            }
            public void error(Throwable value) {
                failure=value.getClass().getSimpleName();
                Log.e("BrickGame","Original engine paused after an error",value);
                postInvalidateOnAnimation();
            }
        });
        core.setSoundEnabled(independentSound);
    }
    private Bitmap bitmap(String name) {
        try(InputStream input=getContext().getAssets().open(ASSETS+name)) {
            Bitmap result=BitmapFactory.decodeStream(input);
            if(result==null) throw new IOException("Invalid bitmap "+name);
            return result;
        } catch(IOException error) { throw new IllegalStateException("Missing original brick asset "+name,error); }
    }

    /** Freeze all game timers and held keys; a live game needs an explicit Start to continue. */
    public void onHostPause() { keyStates.clear(); if(!released) core.setHostPaused(true); }
    /** Restore the display; this does not clear an existing manual pause or start a game. */
    public void onHostResume() { if(!released) core.setHostPaused(false); }
    /** Release engine and audio once the host leaves this entry permanently. */
    public void release() {
        if(released) return;
        released=true; keyStates.clear(); core.close(); soundPool.release();
    }
    /** The application-wide sound gate, independent from the simulator's own sound switch. */
    public void setMuted(boolean muted) { if(!released) core.setMuted(muted); }
    public void toggleSound() {
        if(released) return;
        independentSound=!independentSound;
        preferences.edit().putBoolean("sound",independentSound).apply();
        core.setSoundEnabled(independentSound);
    }
    public boolean isSoundEnabled() { return independentSound; }
    public void resetToMenu() { failure=null; keyStates.clear(); if(!released) core.resetToMenu(); }

    /** Send each physical down once and the matching up; original engines repeat held actions. */
    public boolean keyDown(int keyCode) {
        BrickCore.Key key=translate(keyCode);
        boolean extra=keyCode==KeyEvent.KEYCODE_3 || keyCode==KeyEvent.KEYCODE_7 || keyCode==KeyEvent.KEYCODE_9;
        if(key==null && !extra) return false;
        if(released || keyStates.get(keyCode)) return true;
        keyStates.put(keyCode,true);
        if(keyCode==KeyEvent.KEYCODE_3) toggleSound();
        else if(keyCode==KeyEvent.KEYCODE_7 || keyCode==KeyEvent.KEYCODE_9) resetToMenu();
        else core.key(key,true);
        return true;
    }
    public boolean keyUp(int keyCode) {
        BrickCore.Key key=translate(keyCode);
        boolean extra=keyCode==KeyEvent.KEYCODE_3 || keyCode==KeyEvent.KEYCODE_7 || keyCode==KeyEvent.KEYCODE_9;
        if(key==null && !extra) return false;
        keyStates.delete(keyCode);
        if(!released && key!=null) core.key(key,false);
        return true;
    }
    private static BrickCore.Key translate(int code) {
        switch(code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_4: return BrickCore.Key.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_6: return BrickCore.Key.RIGHT;
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_2: return BrickCore.Key.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_8: return BrickCore.Key.DOWN;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_5:
                return BrickCore.Key.ACTION;
            case KeyEvent.KEYCODE_SOFT_LEFT: case KeyEvent.KEYCODE_CALL: case KeyEvent.KEYCODE_0:
                return BrickCore.Key.START;
            default: return null;
        }
    }
    @Override public boolean onKeyDown(int code,KeyEvent event) { return keyDown(code) || super.onKeyDown(code,event); }
    @Override public boolean onKeyUp(int code,KeyEvent event) { return keyUp(code) || super.onKeyUp(code,event); }
    @Override protected void onDetachedFromWindow() { onHostPause(); super.onDetachedFromWindow(); }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(LCD_COLOR);
        float scale=Math.min(getWidth()/SCREEN_WIDTH,getHeight()/SCREEN_HEIGHT);
        if(scale<=0) return;
        int save=canvas.save();
        canvas.translate((getWidth()-SCREEN_WIDTH*scale)/2f,(getHeight()-SCREEN_HEIGHT*scale)/2f);
        canvas.scale(scale,scale);
        BrickCore.Frame image=frame;
        for(int y=0;y<20;y++) for(int x=0;x<10;x++) {
            boolean active=image!=null && image.cells[y*10+x];
            drawBitmap(canvas,active?cell:empty,x*11f,y*11f,10f,10f);
        }
        for(int y=0;y<4;y++) for(int x=0;x<4;x++) {
            boolean active=image!=null && image.preview[y*4+x];
            drawBitmap(canvas,active?cell:empty,121f+x*11f/1.3f,66f+y*11f/1.3f,10f/1.3f,10f/1.3f);
        }
        label(canvas,scoreLabel,121f,0,45f);
        label(canvas,highScoreLabel,121f,33f,45f);
        label(canvas,speedLabel,121f,104.5f,45f);
        label(canvas,levelLabel,121f,148.5f,45f);
        paint.setColor(Color.BLACK); paint.setTypeface(digits); paint.setTextSize(17f);
        canvas.drawText(number(image==null?0:image.score),115.5f,27f,paint);
        canvas.drawText(number(image==null?0:image.highScore),115.5f,60f,paint);
        canvas.drawText(String.valueOf(image==null?0:image.speed),143f,132f,paint);
        canvas.drawText(String.valueOf(image==null?0:image.level),143f,148f,paint);
        if(image!=null && image.sound) label(canvas,musicIcon,132f,165f,10f);
        if(image!=null && image.paused) drawBitmap(canvas,pauseIcon,121f,176f,40f,40f);
        if(failure!=null) {
            paint.setTypeface(Typeface.DEFAULT); paint.setTextSize(8f);
            canvas.drawText("7 / 9: RESET",113f,218f,paint);
        }
        canvas.restoreToCount(save);
    }
    private static String number(int value) { return String.format(Locale.US,"%06d",Math.max(0,Math.min(999900,value))); }
    private void label(Canvas canvas,Bitmap bitmap,float x,float y,float width) {
        drawBitmap(canvas,bitmap,x,y,width,width*bitmap.getHeight()/bitmap.getWidth());
    }
    private void drawBitmap(Canvas canvas,Bitmap bitmap,float x,float y,float width,float height) {
        target.set(x,y,x+width,y+height); paint.setFilterBitmap(false);
        canvas.drawBitmap(bitmap,null,target,paint);
    }
}
