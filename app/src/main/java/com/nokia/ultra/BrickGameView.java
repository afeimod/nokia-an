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
    private static final String HANDHELD_ASSETS="brick-original/";
    private static final float SCREEN_WIDTH=172f, SCREEN_HEIGHT=220f;
    private static final int LCD_COLOR=0xffb1c2b1;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF target=new RectF();
    private final SharedPreferences preferences;
    private final SparseBooleanArray keyStates=new SparseBooleanArray();
    private final android.util.SparseIntArray handheldPointers=new android.util.SparseIntArray();
    private final SoundPool soundPool;
    private final int[] soundIds=new int[11];
    private final Bitmap cell,empty,scoreLabel,highScoreLabel,speedLabel,levelLabel,musicIcon,pauseIcon;
    private final Typeface digits;
    private final BrickCore core;
    private Bitmap handheldBackground, handheldLeft, handheldLeftUp, handheldDown, handheldDownUp;
    private Bitmap handheldUp, handheldUpUp, handheldRight, handheldRightUp;
    private Bitmap handheldAction, handheldActionUp, handheldPause, handheldPauseUp;
    private Bitmap handheldSound, handheldSoundUp, handheldReset, handheldResetUp;
    private Bitmap handheldPower, handheldPowerUp;
    private boolean originalHandheldPresentation;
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

    /** Enable the original V5 handheld artwork and its matching multitouch hit map. */
    public void setOriginalHandheldPresentation(boolean enabled) {
        if (originalHandheldPresentation == enabled) return;
        if (enabled && handheldBackground == null) loadHandheldArtwork();
        if (!enabled) releaseHandheldKeys();
        originalHandheldPresentation=enabled;
        handheldPointers.clear();
        setContentDescription(enabled
                ? "原版掌上砖块机；触摸方向键、旋转、开始暂停、声音或重选键"
                : "砖块游戏原版显示屏；方向键移动，5动作，0或左软键开始和暂停");
        invalidate();
    }
    public boolean isOriginalHandheldPresentation() { return originalHandheldPresentation; }
    private void loadHandheldArtwork() {
        handheldBackground=handheldBitmap("back.png");
        handheldLeft=handheldBitmap("leftbutton.png"); handheldLeftUp=handheldBitmap("leftbutton_up.png");
        handheldDown=handheldBitmap("downbutton.png"); handheldDownUp=handheldBitmap("downbutton_up.png");
        handheldUp=handheldBitmap("button.png"); handheldUpUp=handheldBitmap("button_up.png");
        handheldRight=handheldBitmap("rightbutton.png"); handheldRightUp=handheldBitmap("rightbutton_up.png");
        handheldAction=handheldBitmap("rotatebutton.png"); handheldActionUp=handheldBitmap("rotatebutton_up.png");
        handheldPause=handheldBitmap("pausebutton.png"); handheldPauseUp=handheldBitmap("pausebutton_up.png");
        handheldSound=handheldBitmap("soundbutton.png"); handheldSoundUp=handheldBitmap("soundbutton_up.png");
        handheldReset=handheldBitmap("resetbutton.png"); handheldResetUp=handheldBitmap("resetbutton_up.png");
        handheldPower=handheldBitmap("onoffbutton.png"); handheldPowerUp=handheldBitmap("onoffbutton_up.png");
    }
    private Bitmap handheldBitmap(String name) {
        try(InputStream input=getContext().getAssets().open(HANDHELD_ASSETS+name)) {
            Bitmap result=BitmapFactory.decodeStream(input);
            if(result==null) throw new IOException("Invalid original handheld bitmap "+name);
            return result;
        } catch(IOException error) {
            throw new IllegalStateException("Missing original V5 handheld asset "+name,error);
        }
    }

    /** Freeze all game timers and held keys; a live game needs an explicit Start to continue. */
    public void onHostPause() { releaseHandheldKeys(); keyStates.clear(); if(!released) core.setHostPaused(true); }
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

    @Override public boolean onTouchEvent(android.view.MotionEvent event) {
        if (!originalHandheldPresentation) return super.onTouchEvent(event);
        if (released || getWidth() <= 0 || getHeight() <= 0) return true;
        int action=event.getActionMasked();
        if(action==android.view.MotionEvent.ACTION_DOWN || action==android.view.MotionEvent.ACTION_POINTER_DOWN) {
            int index=event.getActionIndex();
            int pointer=event.getPointerId(index);
            int key=handheldKeyAt(event.getX(index),event.getY(index));
            handheldPointers.put(pointer,key);
            pressHandheld(key);
        } else if(action==android.view.MotionEvent.ACTION_MOVE) {
            for(int i=0;i<event.getPointerCount();i++) {
                int pointer=event.getPointerId(i), old=handheldPointers.get(pointer,0);
                int next=handheldKeyAt(event.getX(i),event.getY(i));
                if(old!=next) {
                    handheldPointers.delete(pointer);
                    if(!isHandheldKeyHeld(old)) releaseHandheld(old);
                    handheldPointers.put(pointer,next);
                    pressHandheld(next);
                }
            }
        } else if(action==android.view.MotionEvent.ACTION_UP || action==android.view.MotionEvent.ACTION_POINTER_UP) {
            int pointer=event.getPointerId(event.getActionIndex());
            int old=handheldPointers.get(pointer,0); handheldPointers.delete(pointer);
            if(!isHandheldKeyHeld(old)) releaseHandheld(old);
        } else if(action==android.view.MotionEvent.ACTION_CANCEL) releaseHandheldKeys();
        invalidate();
        return true;
    }
    private int handheldKeyAt(float x,float y) {
        float nx=x/getWidth(), ny=y/getHeight();
        if(nx<0 || nx>1 || ny<0 || ny>1) return 0;
        if(in(nx,ny,0f,1026f/1282f,120f/720f,1206f/1282f)) return KeyEvent.KEYCODE_DPAD_LEFT;
        if(in(nx,ny,120f/720f,1106f/1282f,240f/720f,1f)) return KeyEvent.KEYCODE_DPAD_DOWN;
        if(in(nx,ny,120f/720f,928f/1282f,240f/720f,1104f/1282f)) return KeyEvent.KEYCODE_DPAD_UP;
        if(in(nx,ny,240f/720f,1026f/1282f,360f/720f,1206f/1282f)) return KeyEvent.KEYCODE_DPAD_RIGHT;
        if(in(nx,ny,520f/720f,1019f/1282f,1f,1f)) return KeyEvent.KEYCODE_5;
        if(in(nx,ny,624f/720f,941f/1282f,1f,1019f/1282f)) return KeyEvent.KEYCODE_7;
        if(in(nx,ny,528f/720f,941f/1282f,624f/720f,1019f/1282f)) return KeyEvent.KEYCODE_3;
        if(in(nx,ny,432f/720f,941f/1282f,528f/720f,1019f/1282f)) return KeyEvent.KEYCODE_0;
        if(in(nx,ny,336f/720f,941f/1282f,432f/720f,1019f/1282f)) return KeyEvent.KEYCODE_0;
        return 0;
    }
    private static boolean in(float x,float y,float left,float top,float right,float bottom) {
        return x>=left && x<=right && y>=top && y<=bottom;
    }
    private boolean isHandheldKeyHeld(int code) {
        if(code==0) return false;
        for(int i=0;i<handheldPointers.size();i++) if(handheldPointers.valueAt(i)==code) return true;
        return false;
    }
    private void pressHandheld(int code) {
        if(code!=0 && !keyStates.get(code)) keyDown(code);
    }
    private void releaseHandheld(int code) { if(code!=0) keyUp(code); }
    private void releaseHandheldKeys() {
        for(int i=0;i<handheldPointers.size();i++) {
            int code=handheldPointers.valueAt(i);
            boolean seen=false;
            for(int j=0;j<i;j++) if(handheldPointers.valueAt(j)==code) { seen=true; break; }
            if(!seen) releaseHandheld(code);
        }
        handheldPointers.clear();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if(originalHandheldPresentation) { drawOriginalHandheld(canvas); return; }
        canvas.drawColor(LCD_COLOR);
        drawGameScreen(canvas,0,0,getWidth(),getHeight());
    }
    private void drawOriginalHandheld(Canvas canvas) {
        canvas.drawColor(Color.BLACK);
        canvas.save(); canvas.scale(getWidth()/720f,getHeight()/1282f);
        drawBitmap(canvas,handheldBackground,0,0,720,1282);
        // The LCD glass opening in the supplied bitmap is x=134..590, y=47..660.
        int save=canvas.save();
        canvas.clipRect(134,47,590,660);
        drawGameScreen(canvas,134,47,456,613);
        canvas.restoreToCount(save);
        boolean left=pressed(KeyEvent.KEYCODE_DPAD_LEFT), down=pressed(KeyEvent.KEYCODE_DPAD_DOWN);
        boolean up=pressed(KeyEvent.KEYCODE_DPAD_UP), right=pressed(KeyEvent.KEYCODE_DPAD_RIGHT);
        boolean action=pressed(KeyEvent.KEYCODE_5), start=pressed(KeyEvent.KEYCODE_0);
        boolean reset=keyStates.get(KeyEvent.KEYCODE_7), sound=keyStates.get(KeyEvent.KEYCODE_3);
        drawBitmap(canvas,left?handheldLeft:handheldLeftUp,0,1026,120,180);
        drawBitmap(canvas,down?handheldDown:handheldDownUp,120,1106,120,176);
        drawBitmap(canvas,up?handheldUp:handheldUpUp,120,928,120,176);
        drawBitmap(canvas,right?handheldRight:handheldRightUp,240,1026,120,180);
        drawBitmap(canvas,action?handheldAction:handheldActionUp,520,1019,200,259);
        drawBitmap(canvas,reset?handheldReset:handheldResetUp,624,941,96,78);
        drawBitmap(canvas,sound?handheldSound:handheldSoundUp,528,941,96,78);
        drawBitmap(canvas,start?handheldPower:handheldPowerUp,432,941,96,78);
        drawBitmap(canvas,start?handheldPause:handheldPauseUp,336,941,96,78);
        canvas.restore();
    }
    private boolean pressed(int code) { return keyStates.get(code); }
    private void drawGameScreen(Canvas canvas,float left,float top,float width,float height) {
        float scale=Math.min(width/SCREEN_WIDTH,height/SCREEN_HEIGHT);
        if(scale<=0) return;
        int save=canvas.save();
        canvas.translate(left+(width-SCREEN_WIDTH*scale)/2f,top+(height-SCREEN_HEIGHT*scale)/2f);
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
