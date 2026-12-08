package com.nokia.ultra;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** The started service owns music, its queue and focus; an Activity only observes it. */
public final class MusicPlaybackService extends Service {
  private static final String CHANNEL = "music-playback";
  private static final int NOTIFICATION = 4107;
  private static final String PLAY = "com.nokia.ultra.music.PLAY";
  private static final String PAUSE = "com.nokia.ultra.music.PAUSE";
  private static final String NEXT = "com.nokia.ultra.music.NEXT";
  private static final String PREVIOUS = "com.nokia.ultra.music.PREVIOUS";
  private static final String STOP = "com.nokia.ultra.music.STOP";
  private static final long PAUSED_GRACE_MS = 5 * 60_000L;
  public interface Listener { void onMusicChanged(MusicPlaybackService service); }
  public final class LocalBinder extends Binder {
    public MusicPlaybackService service() { return MusicPlaybackService.this; }
  }
  private final LocalBinder binder = new LocalBinder();
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ArrayList<MediaPlayerPanel.Track> queue = new ArrayList<>();
  private final ArrayList<Listener> listeners = new ArrayList<>();
  private final Random random = new Random();
  private MediaPlayer player;
  private AudioManager audio;
  private AudioFocusRequest focusRequest;
  private MediaSession session;
  private boolean prepared, wantedPlaying, focusHeld, pausedForFocus, ducked, muted, foreground;
  private int index = -1, generation;
  private float volume = 1f;
  private long duration = -1;
  private PlaybackPolicy.Mode mode = PlaybackPolicy.Mode.LIST_LOOP;
  private MediaPlayerPanel.State state = MediaPlayerPanel.State.IDLE;
  private String error = "";
  private final Runnable expirePaused = () -> {
    if (!wantedPlaying) {
      // A bound panel retains its paused queue; an unbound service is now free to be destroyed.
      stopForeground(true);
      foreground = false;
      getSystemService(NotificationManager.class).cancel(NOTIFICATION);
      session.setActive(false);
      stopSelf();
    }
  };
  private final AudioManager.OnAudioFocusChangeListener focusListener = this::onFocus;
  private final BroadcastReceiver noisy = new BroadcastReceiver() {
    @Override public void onReceive(Context context, Intent intent) {
      if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) pause();
    }
  };

  @Override public void onCreate() {
    super.onCreate();
    audio = (AudioManager) getSystemService(AUDIO_SERVICE);
    if (Build.VERSION.SDK_INT >= 26) {
      NotificationChannel channel = new NotificationChannel(CHANNEL, "音乐播放", NotificationManager.IMPORTANCE_LOW);
      channel.setSound(null, null);
      getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }
    session = new MediaSession(this, "NokiaMusic");
    session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
    session.setCallback(new MediaSession.Callback() {
      @Override public void onPlay() { play(); }
      @Override public void onPause() { pause(); }
      @Override public void onStop() { stopPlayback(); }
      @Override public void onSkipToNext() { next(); }
      @Override public void onSkipToPrevious() { previous(); }
      @Override public void onSeekTo(long position) { seekTo(position); }
    }, main);
    IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
    if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, filter, Context.RECEIVER_NOT_EXPORTED);
    else registerReceiver(noisy, filter);
  }

  @Override public IBinder onBind(Intent intent) { return binder; }

  @Override public int onStartCommand(Intent intent, int flags, int startId) {
    // A notification PendingIntent may start us via startForegroundService, even for pause/stop.
    if (!ensureForeground()) { stopPlayback(); return START_NOT_STICKY; }
    String action = intent == null ? null : intent.getAction();
    if (PLAY.equals(action)) play();
    else if (PAUSE.equals(action)) pause();
    else if (NEXT.equals(action)) next();
    else if (PREVIOUS.equals(action)) previous();
    else if (STOP.equals(action)) stopPlayback();
    else if (queue.isEmpty()) stopPlayback();
    else publish();
    return START_NOT_STICKY;
  }

  public void addListener(Listener listener) {
    if (!listeners.contains(listener)) listeners.add(listener);
    listener.onMusicChanged(this);
  }
  public void removeListener(Listener listener) { listeners.remove(listener); }
  public List<MediaPlayerPanel.Track> tracks() { return Collections.unmodifiableList(new ArrayList<>(queue)); }
  public int queueIndex() { return index; }
  public MediaPlayerPanel.Track currentTrack() { return index >= 0 && index < queue.size() ? queue.get(index) : null; }
  public MediaPlayerPanel.State state() { return state; }
  public PlaybackPolicy.Mode mode() { return mode; }
  public boolean muted() { return muted; }
  public float volume() { return volume; }
  public String error() { return error; }
  public long duration() { return duration; }
  public long position() {
    try { return prepared && player != null ? player.getCurrentPosition() : 0; }
    catch (IllegalStateException ignored) { return 0; }
  }
  public void setQueue(List<MediaPlayerPanel.Track> tracks, int selected, boolean autoplay) {
    releasePlayer();
    queue.clear();
    if (tracks != null) for (MediaPlayerPanel.Track track : tracks)
      if (track != null && !track.isVideo()) queue.add(track);
    index = queue.isEmpty() ? -1 : Math.max(0, Math.min(queue.size() - 1, selected));
    wantedPlaying = autoplay;
    pausedForFocus = false;
    if (!autoplay) abandonFocus();
    if (index < 0) { stopPlayback(); return; }
    startTrack(index);
  }
  public void play(int selected) {
    if (selected < 0 || selected >= queue.size()) return;
    if (selected == index && player != null && state != MediaPlayerPanel.State.ERROR) { play(); return; }
    wantedPlaying = true;
    pausedForFocus = false;
    startTrack(selected);
  }
  public void toggle() { if (wantedPlaying) pause(); else play(); }
  public void play() {
    if (queue.isEmpty()) return;
    wantedPlaying = true;
    pausedForFocus = false;
    main.removeCallbacks(expirePaused);
    if (player == null) startTrack(Math.max(0, index));
    else if (prepared) startPreparedPlayer();
  }
  public void pause() {
    wantedPlaying = false;
    pausedForFocus = false;
    if (prepared && player != null) try { player.pause(); } catch (IllegalStateException ignored) {}
    abandonFocus();
    if (currentTrack() != null) state = MediaPlayerPanel.State.PAUSED;
    publish();
  }
  public void seekTo(long position) {
    if (!prepared || player == null) return;
    try { player.seekTo((int) Math.min(Integer.MAX_VALUE, PlaybackPolicy.clampPosition(position, duration))); publish(); }
    catch (IllegalStateException ignored) {}
  }
  public void seekBy(long delta) { seekTo(PlaybackPolicy.seekTarget(position(), duration, delta)); }
  public void previous() {
    if (queue.isEmpty()) return;
    if (position() > 3000) { seekTo(0); return; }
    play(PlaybackPolicy.previousIndex(index, queue.size(), mode, random));
  }
  public void next() {
    if (!queue.isEmpty()) play(PlaybackPolicy.manualNextIndex(index, queue.size(), mode, random));
  }
  public void setMode(PlaybackPolicy.Mode value) { mode = value == null ? PlaybackPolicy.Mode.LIST_LOOP : value; publish(); }
  public void setGain(float value, boolean silence) {
    volume = Math.max(0, Math.min(1, value)); muted = silence; applyVolume(); publish();
  }

  private void startTrack(int selected) {
    releasePlayer();
    index = selected;
    error = "";
    state = MediaPlayerPanel.State.LOADING;
    final int token = generation;
    final MediaPlayer created = new MediaPlayer();
    player = created;
    try {
      // Keep CPU running only while the real player is started, including with the screen locked.
      created.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
      created.setAudioAttributes(attributes());
      MediaPlayerPanel.Track track = currentTrack();
      Uri uri = track.uri;
      if (uri == null && !track.key.isEmpty())
        uri = track.key.startsWith("/") ? Uri.fromFile(new File(track.key)) : Uri.parse(track.key);
      if (uri == null) throw new IllegalArgumentException("媒体文件地址无效");
      created.setDataSource(getApplicationContext(), uri);
      created.setOnPreparedListener(mp -> {
        if (!current(mp, token)) return;
        prepared = true;
        duration = mp.getDuration();
        state = MediaPlayerPanel.State.PAUSED;
        if (wantedPlaying) startPreparedPlayer(); else publish();
      });
      created.setOnCompletionListener(mp -> {
        if (!current(mp, token)) return;
        int next = PlaybackPolicy.nextIndex(index, queue.size(), mode, random);
        if (next >= 0 && wantedPlaying) startTrack(next);
        else { wantedPlaying = false; state = MediaPlayerPanel.State.COMPLETED; abandonFocus(); publish(); }
      });
      created.setOnErrorListener((mp, what, extra) -> {
        if (current(mp, token)) fail("MediaPlayer error " + what + "/" + extra);
        return true;
      });
      created.setOnInfoListener((mp, what, extra) -> {
        if (!current(mp, token)) return true;
        if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START && wantedPlaying) state = MediaPlayerPanel.State.BUFFERING;
        else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) state = wantedPlaying ? MediaPlayerPanel.State.PLAYING : MediaPlayerPanel.State.PAUSED;
        publish(); return true;
      });
      if (wantedPlaying && !startLifetime()) { fail("无法启动音乐前台服务"); return; }
      created.prepareAsync();
      publish();
    } catch (Exception failure) { if (current(created, token)) fail(failure.getMessage()); }
  }
  private boolean current(MediaPlayer candidate, int token) { return player == candidate && generation == token; }
  private void startPreparedPlayer() {
    if (!wantedPlaying || pausedForFocus || !prepared || player == null) return;
    // targetSdk 35 requires a top app or an already running foreground service to acquire focus.
    if (!startLifetime() || !requestFocus()) { wantedPlaying = false; state = MediaPlayerPanel.State.PAUSED; publish(); return; }
    try {
      if (state == MediaPlayerPanel.State.COMPLETED) player.seekTo(0);
      applyVolume(); player.start(); state = MediaPlayerPanel.State.PLAYING; publish();
    } catch (IllegalStateException failure) { fail(failure.getMessage()); }
  }
  private boolean startLifetime() {
    main.removeCallbacks(expirePaused);
    if (foreground) return true;
    try {
      Intent intent = new Intent(this, MusicPlaybackService.class);
      if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent); else startService(intent);
      return ensureForeground();
    } catch (RuntimeException failure) { return false; }
  }
  private boolean ensureForeground() {
    if (foreground) return true;
    try {
      if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
      else startForeground(NOTIFICATION, notification());
      foreground = true; return true;
    } catch (RuntimeException failure) { return false; }
  }
  private AudioAttributes attributes() {
    return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
  }
  private boolean requestFocus() {
    if (focusHeld) return true;
    if (audio == null) return false;
    int result;
    if (Build.VERSION.SDK_INT >= 26) {
      focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes())
          .setOnAudioFocusChangeListener(focusListener, main).setWillPauseWhenDucked(false).build();
      result = audio.requestAudioFocus(focusRequest);
    } else result = audio.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
    return focusHeld = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
  }
  private void onFocus(int change) {
    if (change == AudioManager.AUDIOFOCUS_GAIN) {
      ducked = false; applyVolume();
      if (pausedForFocus && wantedPlaying) { pausedForFocus = false; startPreparedPlayer(); }
    } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
      ducked = true; applyVolume();
    } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
      pausedForFocus = wantedPlaying;
      if (prepared && player != null) try { player.pause(); } catch (IllegalStateException ignored) {}
      state = MediaPlayerPanel.State.PAUSED; publish();
    } else if (change == AudioManager.AUDIOFOCUS_LOSS) pause();
  }
  private void abandonFocus() {
    if (audio != null && focusHeld) {
      if (Build.VERSION.SDK_INT >= 26 && focusRequest != null) audio.abandonAudioFocusRequest(focusRequest);
      else audio.abandonAudioFocus(focusListener);
    }
    focusHeld = false; focusRequest = null; ducked = false; applyVolume();
  }
  private void applyVolume() {
    float gain = muted ? 0f : volume * (ducked ? 0.25f : 1f);
    if (player != null) try { player.setVolume(gain, gain); } catch (IllegalStateException ignored) {}
  }
  private void fail(String message) {
    wantedPlaying = false; pausedForFocus = false;
    releasePlayer(); abandonFocus();
    error = message == null ? "无法解码或读取此本地媒体文件" : message;
    state = MediaPlayerPanel.State.ERROR; publish();
  }
  private void releasePlayer() {
    generation++; prepared = false; duration = -1;
    MediaPlayer old = player; player = null;
    if (old != null) { old.setOnPreparedListener(null); old.setOnCompletionListener(null); old.setOnErrorListener(null); old.setOnInfoListener(null); old.release(); }
  }
  public void stopPlayback() {
    wantedPlaying = false; pausedForFocus = false;
    main.removeCallbacks(expirePaused); releasePlayer(); abandonFocus();
    queue.clear(); index = -1; state = MediaPlayerPanel.State.IDLE;
    publish();
    stopForeground(true); foreground = false;
    getSystemService(NotificationManager.class).cancel(NOTIFICATION);
    session.setActive(false); stopSelf();
  }
  private void publish() {
    MediaPlayerPanel.Track track = currentTrack();
    int transport = PlaybackState.STATE_PAUSED;
    if (state == MediaPlayerPanel.State.PLAYING) transport = PlaybackState.STATE_PLAYING;
    else if (state == MediaPlayerPanel.State.LOADING || state == MediaPlayerPanel.State.BUFFERING) transport = PlaybackState.STATE_BUFFERING;
    else if (state == MediaPlayerPanel.State.COMPLETED) transport = PlaybackState.STATE_STOPPED;
    else if (state == MediaPlayerPanel.State.ERROR) transport = PlaybackState.STATE_ERROR;
    else if (state == MediaPlayerPanel.State.IDLE) transport = PlaybackState.STATE_NONE;
    session.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
        | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
        | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_STOP).setState(transport, position(), state == MediaPlayerPanel.State.PLAYING ? 1f : 0f)
        .setErrorMessage(error.isEmpty() ? null : error).build());
    if (track != null) {
      session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, track.title)
          .putString(MediaMetadata.METADATA_KEY_ARTIST, track.artist).putString(MediaMetadata.METADATA_KEY_ALBUM, track.album)
          .putLong(MediaMetadata.METADATA_KEY_DURATION, duration).build());
      session.setActive(true);
      if (foreground) getSystemService(NotificationManager.class).notify(NOTIFICATION, notification());
    }
    // Paused playback has a bounded foreground grace period; no wake lock is held while paused.
    main.removeCallbacks(expirePaused);
    if (!wantedPlaying && track != null) main.postDelayed(expirePaused, PAUSED_GRACE_MS);
    for (Listener listener : new ArrayList<>(listeners)) listener.onMusicChanged(this);
  }
  private PendingIntent command(String action, int request) {
    Intent intent = new Intent(this, MusicPlaybackService.class).setAction(action);
    int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
    return Build.VERSION.SDK_INT >= 26 ? PendingIntent.getForegroundService(this, request, intent, flags) : PendingIntent.getService(this, request, intent, flags);
  }
  private Notification notification() {
    MediaPlayerPanel.Track track = currentTrack();
    Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
    PendingIntent open = launch == null ? null : PendingIntent.getActivity(this, 40, launch, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    Notification.Builder builder = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
    boolean playing = wantedPlaying;
    return builder.setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(track == null ? "天天动听" : track.title)
        .setContentText(track == null ? "正在准备音乐" : track.artist).setContentIntent(open).setVisibility(Notification.VISIBILITY_PUBLIC)
        .setCategory(Notification.CATEGORY_TRANSPORT).setOnlyAlertOnce(true).setOngoing(playing)
        .addAction(android.R.drawable.ic_media_previous, "上一首", command(PREVIOUS, 1))
        .addAction(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play, playing ? "暂停" : "播放", command(playing ? PAUSE : PLAY, 2))
        .addAction(android.R.drawable.ic_media_next, "下一首", command(NEXT, 3))
        .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止", command(STOP, 4))
        .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2)).build();
  }
  @Override public void onDestroy() {
    main.removeCallbacksAndMessages(null);
    releasePlayer(); abandonFocus();
    unregisterReceiver(noisy);
    session.setActive(false); session.release(); listeners.clear();
    getSystemService(NotificationManager.class).cancel(NOTIFICATION);
    super.onDestroy();
  }
}
