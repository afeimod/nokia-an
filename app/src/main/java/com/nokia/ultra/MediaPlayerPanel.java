package com.nokia.ultra;

import android.content.Context;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Small, embeddable local audio/video player for the LCD body. All dimensions and text sizes here
 * are logical pixels; the owning shell is responsible for scaling the containing view. This class
 * keeps video scoped to the window while service-owned music can continue in the background.
 */
public final class MediaPlayerPanel extends FrameLayout
    implements TextureView.SurfaceTextureListener {
  public enum State {
    IDLE,
    LOADING,
    BUFFERING,
    PLAYING,
    PAUSED,
    COMPLETED,
    ERROR
  }

  /** Immutable description of one local item supplied by the host's library/file picker. */
  public static final class Track {
    public final String title;
    public final String key;
    public final Uri uri;
    public final String mime;
    public final Uri artworkUri;
    public final String artist;
    public final String album;

    public Track(String title, String key, Uri uri, String mime) {
      this(title, key, uri, mime, null, "", "");
    }

    public Track(String title, String key, Uri uri, String mime, Uri artworkUri) {
      this(title, key, uri, mime, artworkUri, "", "");
    }

    public Track(
        String title,
        String key,
        Uri uri,
        String mime,
        Uri artworkUri,
        String artist,
        String album) {
      this.title = clean(title, "未命名媒体");
      this.key = key == null ? "" : key;
      this.uri = uri;
      this.mime = clean(mime, "application/octet-stream");
      this.artworkUri = artworkUri;
      this.artist = cleanMetadata(artist);
      this.album = cleanMetadata(album);
    }

    public boolean isVideo() {
      return mime.toLowerCase(Locale.ROOT).startsWith("video/");
    }

    private static String clean(String value, String fallback) {
      return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    private static String cleanMetadata(String value) {
      if (value == null || value.trim().isEmpty() || "<unknown>".equalsIgnoreCase(value.trim()))
        return "";
      return value.trim();
    }
  }

  /** Host navigation, feedback, and optional event hooks. Calls arrive on the UI thread. */
  public interface Host {
    void onOpenLibrary();

    void onOpenList();

    void onPlaybackState(Track track, State state, long positionMs, long durationMs);

    void onError(Track track, String message);

    void onUserOperation();

    /** Optional host menu callback used by the player soft key and MENU key. */
    default void onOptions() {}

    /** Optional host navigation callback used by the player back soft key. */
    default void onBack() {}

    default void onToggleFullscreen() {}

    default void onToggleOrientation() {}

    default void onEditText(android.widget.EditText field, Runnable onDone) {}
  }

  private static final int BG = 0xe90a0d12;
  private static final int PANEL = 0xd91a222c;
  private static final int ACCENT = 0xff31c5d8;
  private static final int FG = 0xffeef6f8;
  private static final int MUTED_FG = 0xffaab9c1;
  private static final long SEEK_STEP_MS = 10_000L;
  private static final long TICK_MS = 250L;
  private static final long SEEK_HOLD_MS = 420L;
  private static final long SEEK_REPEAT_MS = 180L;
  private final Context context;
  private final Host host;
  private final MediaPresentationPolicy presentation;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService metadataWorker = Executors.newSingleThreadExecutor();
  private final ExecutorService lyricWorker = Executors.newSingleThreadExecutor();
  private TextView lyricText;
  private List<TtpodLyrics.Line> lyricLines = Collections.emptyList();
  private String lyricPlain = "", lyricStatus = "暂无歌词";
  private int lyricGeneration, lyricIndex = -2;
  private boolean fullscreen, videoLandscape;
  private TextView fullscreenButton, videoRestoreButton;
  private LinearLayout videoScreen;
  private final Runnable hideVideoRestore = () -> {
    if (videoRestoreButton != null) videoRestoreButton.setVisibility(View.GONE);
  };
  private View settingsOverlay;
  private final ArrayList<View> videoHeaderViews = new ArrayList<>();
  private final Random random = new Random();
  private final ArrayList<Track> queue = new ArrayList<>();
  private final AudioManager audioManager;
  private final AudioManager.OnAudioFocusChangeListener audioFocusListener;
  private AudioFocusRequest audioFocusRequest;
  private boolean focusHeld, ducked, pausedForFocus;
  private MediaPlayer player; // Video only. Music's player and queue are owned by the Service.
  private MusicPlaybackService musicService;
  private boolean musicBound, preserveMusicOnDestroy;
  private interface MusicCommand { void accept(MusicPlaybackService service); }
  private final ArrayList<MusicCommand> musicCommands = new ArrayList<>();
  private final MusicPlaybackService.Listener musicListener = this::syncMusic;
  private final ServiceConnection musicConnection = new ServiceConnection() {
    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
      MusicPlaybackService connected = ((MusicPlaybackService.LocalBinder) binder).service();
      if (destroyed) {
        // Explicit exit can precede this callback: finish STOP before releasing the binding.
        if (!preserveMusicOnDestroy) connected.stopPlayback();
        unbindMusicService();
        return;
      }
      musicService = connected;
      ArrayList<MusicCommand> pending = new ArrayList<>(musicCommands);
      musicCommands.clear();
      for (MusicCommand command : pending) command.accept(musicService);
      if (resumed) musicService.addListener(musicListener);
      else syncMusic(musicService);
    }
    @Override public void onServiceDisconnected(ComponentName name) {
      musicService = null;
    }
  };
  private boolean playerPrepared;
  private int playerGeneration;
  private int queueIndex = -1;
  private PlaybackPolicy.Mode mode = PlaybackPolicy.Mode.LIST_LOOP;
  private State state = State.IDLE;
  private boolean resumed, destroyed, wantedPlaying, resumeAfterLifecycle, muted;
  private float volume = 1.0f;
  private long durationMs = -1;
  private int videoWidth, videoHeight;
  private SurfaceTexture activeTexture;
  private Surface activeSurface;

  private final TextureView videoView;
  private final FrameLayout mediaViewport;
  private final LinearLayout audioArt;
  private final VinylView vinylView;
  private final ImageView coverView;
  private final TextView trackTitle;
  private final TextView trackDetail;
  private final TextView statusText;
  private final TextView elapsedText;
  private final TextView durationText;
  private final SeekBar seekBar;
  private final TextView modeText;
  private final TextView volumeText;
  private TextView toggleText;
  private final ArrayList<TextView> playerButtons = new ArrayList<>();
  private int selectedPlayerButton = 2;
  private String heldSeekKey;
  private boolean heldSeekLong;
  private final Runnable heldSeekRunnable =
      new Runnable() {
        @Override
        public void run() {
          if (destroyed || heldSeekKey == null) return;
          boolean backward = "4".equals(heldSeekKey);
          if (!heldSeekLong) {
            heldSeekLong = true;
            focusPlayerButton(backward ? 0 : 4);
            userAction(() -> seekBy(backward ? -SEEK_STEP_MS : SEEK_STEP_MS));
          } else {
            seekBy(backward ? -SEEK_STEP_MS : SEEK_STEP_MS);
          }
          main.postDelayed(this, SEEK_REPEAT_MS);
        }
      };
  private final Runnable ticker =
      new Runnable() {
        @Override
        public void run() {
          if (destroyed) return;
          refreshTimeAndCallback();
          if (state == State.PLAYING || state == State.BUFFERING) main.postDelayed(this, TICK_MS);
        }
      };

  /** Keeps the original music presentation and playback preferences. */
  public MediaPlayerPanel(Context context, Host host) {
    this(context, host, false);
  }

  /** The presentation is fixed for this panel; changing the queue never changes its identity. */
  public MediaPlayerPanel(Context context, Host host, boolean videoMode) {
    super(context);
    if (context == null) throw new IllegalArgumentException("context is required");
    if (host == null) throw new IllegalArgumentException("host is required");
    this.context = context;
    this.host = host;
    presentation = new MediaPresentationPolicy(videoMode);
    mode = presentation.defaultPlaybackMode();
    try {
      mode =
          PlaybackPolicy.Mode.valueOf(
              context
                  .getSharedPreferences("ultra-media-library", Context.MODE_PRIVATE)
                  .getString(presentation.playbackModePreferenceKey(), mode.name()));
    } catch (IllegalArgumentException ignored) {
    }
    audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
    audioFocusListener = this::onAudioFocusChanged;
    setBackgroundColor(BG);
    setSoundEffectsEnabled(false);
    setFocusable(true);

    if (videoMode) {
      mediaViewport = new FrameLayout(context);
      mediaViewport.setBackgroundColor(Color.BLACK);
      mediaViewport.setSoundEffectsEnabled(false);
      videoView = new TextureView(context);
      videoView.setSurfaceTextureListener(this);
      videoView.setSoundEffectsEnabled(false);
      mediaViewport.addView(
          videoView,
          new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
      audioArt = null;
      vinylView = null;
      coverView = null;
      trackTitle = makeText("选择本地视频", 15, FG, Gravity.CENTER_VERTICAL | Gravity.LEFT, false);
      trackTitle.setSingleLine(true);
      trackDetail = makeText("本地视频", 11, MUTED_FG, Gravity.CENTER_VERTICAL | Gravity.RIGHT, false);
      trackDetail.setSingleLine(true);
      statusText = makeText("请从视频媒体库选择文件", 14, FG, Gravity.CENTER, false);
      statusText.setBackgroundColor(0xcc000000);
      FrameLayout.LayoutParams statusParams =
          new FrameLayout.LayoutParams(
              LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER);
      statusParams.leftMargin = 8;
      statusParams.rightMargin = 8;
      mediaViewport.addView(statusText, statusParams);
      mediaViewport.setOnClickListener(v -> userAction(this::onVideoViewportClick));
      elapsedText = makeText("0:00", 12, MUTED_FG, Gravity.CENTER_VERTICAL | Gravity.LEFT, false);
      durationText =
          makeText("--:--", 12, MUTED_FG, Gravity.CENTER_VERTICAL | Gravity.RIGHT, false);
      seekBar = makeSeekBar(context);
      configureSeekBar();
      modeText = controlButton(getModeLabel(), 12, this::cycleMode);
      volumeText = makeText("100%", 11, MUTED_FG, Gravity.CENTER, false);
      buildVideoPlaybackUi();
      return;
    }

    LinearLayout column = new LinearLayout(context);
    column.setOrientation(LinearLayout.VERTICAL);
    column.setPadding(4, 2, 4, 2);
    column.setSoundEffectsEnabled(false);
    addView(
        column, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

    LinearLayout tabs = new LinearLayout(context);
    tabs.setGravity(Gravity.CENTER_VERTICAL);
    tabs.setBackground(roundRect(PANEL, 5));
    TextView playingTab = tabLabel("正在播放", true);
    TextView listTab = tabLabel("播放列表", false);
    tabs.addView(playingTab, new LinearLayout.LayoutParams(0, 26, 1));
    tabs.addView(listTab, new LinearLayout.LayoutParams(0, 26, 1));
    playingTab.setOnClickListener(v -> userAction(null));
    listTab.setOnClickListener(v -> userAction(() -> host.onOpenList()));
    column.addView(tabs, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 28));

    mediaViewport = new FrameLayout(context);
    mediaViewport.setBackground(roundRect(0xff10151b, 4));
    mediaViewport.setClipToPadding(true);
    mediaViewport.setSoundEffectsEnabled(false);
    videoView = new TextureView(context);
    videoView.setSurfaceTextureListener(this);
    videoView.setSoundEffectsEnabled(false);
    videoView.setVisibility(View.GONE);
    mediaViewport.addView(
        videoView,
        new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

    audioArt = new LinearLayout(context);
    audioArt.setOrientation(LinearLayout.VERTICAL);
    audioArt.setGravity(Gravity.CENTER);
    audioArt.setPadding(4, 2, 4, 2);
    audioArt.setSoundEffectsEnabled(false);
    vinylView = new VinylView(context);
    vinylView.setOnClickListener(v -> userAction(this::toggle));
    coverView = new ImageView(context);
    coverView.setOnClickListener(v -> userAction(this::toggle));
    coverView.setScaleType(ImageView.ScaleType.CENTER_CROP);
    coverView.setBackground(roundRect(0xff172932, 48));
    coverView.setClipToOutline(true);
    coverView.setVisibility(View.GONE);
    LinearLayout.LayoutParams artParams = new LinearLayout.LayoutParams(128, 128);
    artParams.gravity = Gravity.CENTER;
    audioArt.addView(vinylView, artParams);
    LinearLayout.LayoutParams coverParams = new LinearLayout.LayoutParams(128, 128);
    coverParams.gravity = Gravity.CENTER;
    audioArt.addView(coverView, coverParams);
    trackTitle = makeText("选择本地音乐或视频", 18, FG, Gravity.CENTER, true);
    trackTitle.setMaxLines(1);
    trackDetail = makeText("本地音乐 · 天天动听", 13, MUTED_FG, Gravity.CENTER, false);
    trackDetail.setMaxLines(1);
    LinearLayout.LayoutParams titleParams =
        new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 22);
    titleParams.topMargin = 3;
    audioArt.addView(trackTitle, titleParams);
    LinearLayout.LayoutParams detailParams =
        new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 18);
    audioArt.addView(trackDetail, detailParams);
    mediaViewport.addView(
        audioArt,
        new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

    statusText = makeText("请从本地媒体库选择文件", 14, ACCENT, Gravity.CENTER, false);
    statusText.setBackground(roundRect(0xaa080b0e, 4));
    FrameLayout.LayoutParams statusParams =
        new FrameLayout.LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER);
    statusParams.leftMargin = 12;
    statusParams.rightMargin = 12;
    mediaViewport.addView(statusText, statusParams);
    mediaViewport.setOnClickListener(v -> userAction(this::toggle));
    LinearLayout.LayoutParams viewportParams =
        new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1);
    viewportParams.topMargin = 3;
    viewportParams.bottomMargin = 2;
    column.addView(mediaViewport, viewportParams);

    LinearLayout timeRow = new LinearLayout(context);
    timeRow.setGravity(Gravity.CENTER_VERTICAL);
    elapsedText = makeText("0:00", 12, MUTED_FG, Gravity.CENTER_VERTICAL | Gravity.LEFT, false);
    durationText = makeText("--:--", 12, MUTED_FG, Gravity.CENTER_VERTICAL | Gravity.RIGHT, false);
    timeRow.addView(elapsedText, new LinearLayout.LayoutParams(52, 16));
    View spacer = new View(context);
    timeRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
    timeRow.addView(durationText, new LinearLayout.LayoutParams(52, 16));
    column.addView(timeRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 16));

    seekBar = makeSeekBar(context);
    configureSeekBar();
    column.addView(seekBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 22));

    LinearLayout transport = new LinearLayout(context);
    transport.setGravity(Gravity.CENTER);
    transport.addView(controlButton("−10", 14, () -> seekBy(-SEEK_STEP_MS)), weightedButton());
    transport.addView(controlButton("上首", 13, this::previous), weightedButton());
    toggleText = controlButton("播放", 14, this::toggle);
    toggleText.setTextColor(ACCENT);
    transport.addView(toggleText, weightedButton());
    transport.addView(controlButton("下首", 13, this::next), weightedButton());
    transport.addView(controlButton("+10", 14, () -> seekBy(SEEK_STEP_MS)), weightedButton());
    LinearLayout.LayoutParams transportParams =
        new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 34);
    transportParams.topMargin = 1;
    column.addView(transport, transportParams);

    LinearLayout options = new LinearLayout(context);
    options.setGravity(Gravity.CENTER_VERTICAL);
    modeText = controlButton(mode.label(), 12, this::cycleMode);
    options.addView(modeText, new LinearLayout.LayoutParams(90, 25));
    View optionSpacer = new View(context);
    options.addView(optionSpacer, new LinearLayout.LayoutParams(0, 1, 1));
    options.addView(
        controlButton("音量−", 11, () -> adjustVolume(-0.1f)), new LinearLayout.LayoutParams(42, 25));
    volumeText = makeText("100%", 11, MUTED_FG, Gravity.CENTER, false);
    options.addView(volumeText, new LinearLayout.LayoutParams(42, 25));
    options.addView(
        controlButton("音量+", 11, () -> adjustVolume(0.1f)), new LinearLayout.LayoutParams(42, 25));
    column.addView(options, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 27));

    LinearLayout softKeys = new LinearLayout(context);
    softKeys.setGravity(Gravity.CENTER_VERTICAL);
    softKeys.setBackground(roundRect(0xff12202a, 4));
    TextView open = tabLabel("打开文件", false);
    TextView list = tabLabel("列表/目录", false);
    open.setOnClickListener(v -> userAction(() -> host.onOpenLibrary()));
    list.setOnClickListener(v -> userAction(() -> host.onOpenList()));
    softKeys.addView(open, new LinearLayout.LayoutParams(0, 27, 1));
    softKeys.addView(list, new LinearLayout.LayoutParams(0, 27, 1));
    LinearLayout.LayoutParams softParams =
        new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 28);
    softParams.topMargin = 1;
    column.addView(softKeys, softParams);

    refreshLabels();
    buildTtpodPlaybackUi();
    bindMusicService();
  }

  private void bindMusicService() {
    if (destroyed || isVideoMode() || musicBound) return;
    Context app = context.getApplicationContext();
    musicBound = app.bindService(new Intent(app, MusicPlaybackService.class), musicConnection, Context.BIND_AUTO_CREATE);
  }

  private void musicCommand(MusicCommand command) {
    if (destroyed || isVideoMode()) return;
    if (musicService != null) command.accept(musicService);
    else { musicCommands.add(command); bindMusicService(); }
  }

  private void syncMusic(MusicPlaybackService service) {
    if (destroyed) return;
    Track before = getCurrentTrack();
    queue.clear();
    queue.addAll(service.tracks());
    queueIndex = service.queueIndex();
    mode = service.mode();
    volume = service.volume();
    muted = service.muted();
    durationMs = service.duration();
    if (before != getCurrentTrack()) {
      playerGeneration++;
      renderTrack();
      Track track = getCurrentTrack();
      if (track != null) loadMetadata(track, playerGeneration);
    }
    State beforeState = state;
    setState(service.state());
    refreshLabels();
    refreshTimeAndCallback();
    if (state == State.ERROR && beforeState != State.ERROR) {
      statusText.setText("播放失败\n" + service.error());
      try { host.onError(getCurrentTrack(), service.error()); } catch (RuntimeException ignored) {}
    }
  }

  /** Reattach the existing service queue after Activity recreation without restarting a song. */
  public void restoreMusicPlayback() {
    ensureAlive();
    musicCommand(service -> syncMusic(service));
  }

  /** Resolve after binding, so a live service queue wins over restored or default tracks. */
  public void restoreMusicPlaybackOrSetQueue(List<Track> tracks, int startIndex, boolean autoplay) {
    ensureAlive();
    if (isVideoMode()) { setQueue(tracks, startIndex, autoplay); return; }
    ArrayList<Track> fallback = new ArrayList<>();
    if (tracks != null) fallback.addAll(tracks);
    final PlaybackPolicy.Mode fallbackMode = mode;
    musicCommand(service -> {
      if (service.currentTrack() == null) {
        service.setMode(fallbackMode);
        service.setQueue(fallback, startIndex, autoplay);
      }
      syncMusic(service);
    });
  }

  private void configureSeekBar() {
    seekBar.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          @Override
          public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
            if (fromUser) elapsedText.setText(PlaybackPolicy.formatTime(progress));
          }

          @Override
          public void onStartTrackingTouch(SeekBar bar) {}

          @Override
          public void onStopTrackingTouch(SeekBar bar) {
            if (!isVideoMode()) {
              musicCommand(service -> service.seekTo(bar.getProgress()));
              return;
            }
            if (player == null || state == State.LOADING || durationMs <= 0) return;
            try {
              player.seekTo((int) PlaybackPolicy.clampPosition(bar.getProgress(), durationMs));
              refreshTimeAndCallback();
            } catch (IllegalStateException ignored) {
            }
          }
        });
  }

  /** A separate video view hierarchy; no music artwork or TTPOD skin is constructed. */
  private void buildVideoPlaybackUi() {
    setBackgroundColor(0xff121a24);
    setFocusableInTouchMode(true);
    LinearLayout screen = new LinearLayout(context);
    videoScreen = screen;
    screen.setOrientation(LinearLayout.VERTICAL);
    screen.setSoundEffectsEnabled(false);
    addView(
        screen, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

    TextView title =
        makeText(presentation.title(), 17, FG, Gravity.CENTER_VERTICAL | Gravity.LEFT, true);
    title.setPadding(9, 0, 9, 0);
    title.setBackgroundColor(0xff34495e);
    screen.addView(title, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 30));
    videoHeaderViews.add(title);

    LinearLayout fileRow = new LinearLayout(context);
    fileRow.setGravity(Gravity.CENTER_VERTICAL);
    fileRow.setPadding(7, 0, 7, 0);
    fileRow.addView(trackTitle, new LinearLayout.LayoutParams(0, 24, 1f));
    fileRow.addView(trackDetail, new LinearLayout.LayoutParams(48, 24));
    screen.addView(fileRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 24));
    videoHeaderViews.add(fileRow);
    screen.addView(mediaViewport, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

    LinearLayout timeRow = new LinearLayout(context);
    timeRow.setPadding(6, 0, 6, 0);
    timeRow.addView(elapsedText, new LinearLayout.LayoutParams(0, 18, 1f));
    timeRow.addView(durationText, new LinearLayout.LayoutParams(0, 18, 1f));
    screen.addView(timeRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 18));
    screen.addView(seekBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 18));

    LinearLayout transport = new LinearLayout(context);
    transport.setGravity(Gravity.CENTER);
    transport.addView(playerButton("−10s", 12, () -> seekBy(-SEEK_STEP_MS)), weightedButton());
    transport.addView(playerButton("上个文件", 12, this::previous), weightedButton());
    toggleText = playerButton("▶", 18, this::toggle);
    toggleText.setContentDescription("播放");
    transport.addView(toggleText, weightedButton());
    transport.addView(playerButton("下个文件", 12, this::next), weightedButton());
    transport.addView(playerButton("+10s", 12, () -> seekBy(SEEK_STEP_MS)), weightedButton());
    screen.addView(transport, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 34));

    LinearLayout options = new LinearLayout(context);
    options.setGravity(Gravity.CENTER_VERTICAL);
    modeText.setFocusable(true);
    modeText.setFocusableInTouchMode(true);
    modeText.setOnClickListener(
        v -> {
          focusPlayerButton(5);
          userAction(this::cycleMode);
        });
    playerButtons.add(modeText);
    options.addView(modeText, new LinearLayout.LayoutParams(0, 26, 1f));
    options.addView(
        playerButton("音量−", 12, () -> adjustVolume(-0.1f)), new LinearLayout.LayoutParams(56, 26));
    options.addView(volumeText, new LinearLayout.LayoutParams(44, 26));
    options.addView(
        playerButton("音量+", 12, () -> adjustVolume(0.1f)), new LinearLayout.LayoutParams(56, 26));
    screen.addView(options, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 26));

    LinearLayout softKeys = new LinearLayout(context);
    softKeys.setBackgroundColor(0xff293a4b);
    softKeys.addView(playerButton("选项", 13, () -> host.onOptions()), weightedButton());
    softKeys.addView(playerButton("返回", 13, this::backFromPlayer), weightedButton());
    fullscreenButton = playerButton("全屏", 13, () -> host.onToggleFullscreen());
    softKeys.addView(fullscreenButton, weightedButton());
    softKeys.addView(playerButton("横/竖屏", 13, () -> host.onToggleOrientation()), weightedButton());
    screen.addView(softKeys, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 28));
    videoRestoreButton = makeText("恢复窗口", 10, FG, Gravity.CENTER, false);
    videoRestoreButton.setMinWidth(0);
    videoRestoreButton.setMinHeight(0);
    videoRestoreButton.setMinimumWidth(0);
    videoRestoreButton.setMinimumHeight(0);
    videoRestoreButton.setSingleLine(true);
    videoRestoreButton.setPadding(4, 2, 4, 2);
    videoRestoreButton.setBackground(videoButtonBackground(false));
    videoRestoreButton.setContentDescription("退出LCD全屏，恢复视频菜单");
    videoRestoreButton.setOnClickListener(v -> userAction(this::backFromPlayer));
    videoRestoreButton.setVisibility(View.GONE);
    FrameLayout.LayoutParams restoreParams = new FrameLayout.LayoutParams(
        LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.RIGHT);
    restoreParams.topMargin = 3;
    restoreParams.rightMargin = 3;
    mediaViewport.addView(videoRestoreButton, restoreParams);
    renderTrack();
    refreshLabels();
    updatePlayerButtonSelection();
    requestFocus();
  }

  /**
   * Replaces the legacy control stack with a 352x416-native TTPOD player screen. The media viewport
   * and state labels are reparented, so the existing MediaPlayer/TextureView engine stays intact.
   */
  private void buildTtpodPlaybackUi() {
    View legacy = getChildAt(0);
    setBackground(TtpodUi.createBackground());
    setFocusableInTouchMode(true);

    LinearLayout screen = new LinearLayout(context);
    screen.setOrientation(LinearLayout.VERTICAL);
    screen.setPadding(0, 0, 0, 0);
    screen.setBackgroundColor(Color.TRANSPARENT);
    screen.setSoundEffectsEnabled(false);
    addView(
        screen, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

    screen.addView(
        TtpodUi.createStatusBar(context, "天天动听"),
        new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 34));

    detach(mediaViewport);
    mediaViewport.setBackgroundColor(Color.TRANSPARENT);
    audioArt.setBackgroundColor(Color.TRANSPARENT);
    mediaViewport.setOnClickListener(v -> userAction(this::toggle));
    LinearLayout.LayoutParams viewportParams =
        new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f);
    viewportParams.topMargin = 2;
    viewportParams.bottomMargin = 1;
    lyricText = makeText("选择歌曲后显示同步歌词", 16, TtpodUi.FG, Gravity.CENTER, false);
    lyricText.setPadding(8, 4, 8, 4);
    lyricText.setBackgroundColor(0xee102632);
    lyricText.setOnClickListener(v -> userAction(this::toggle));
    mediaViewport.addView(lyricText, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    applyLyricPreferences();
    screen.addView(mediaViewport, viewportParams);

    detach(elapsedText);
    detach(durationText);
    LinearLayout timeRow = new LinearLayout(context);
    timeRow.setGravity(Gravity.CENTER_VERTICAL);
    timeRow.setPadding(4, 0, 4, 0);
    elapsedText.setTextColor(TtpodUi.MUTED);
    durationText.setTextColor(TtpodUi.MUTED);
    timeRow.addView(elapsedText, new LinearLayout.LayoutParams(43, 18));
    View gap = new View(context);
    timeRow.addView(gap, new LinearLayout.LayoutParams(0, 1, 1f));
    timeRow.addView(durationText, new LinearLayout.LayoutParams(43, 18));
    screen.addView(timeRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 18));

    detach(seekBar);
    seekBar.setPadding(4, 0, 4, 0);
    screen.addView(seekBar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 18));

    LinearLayout transport = new LinearLayout(context);
    transport.setGravity(Gravity.CENTER);
    transport.setPadding(1, 1, 1, 1);
    transport.addView(playerButton("−10", 11, () -> seekBy(-SEEK_STEP_MS)), weightedButton());
    transport.addView(playerButton("◂|", 14, this::previous), weightedButton());
    TextView play = playerButton("▶", 18, this::toggle);
    toggleText = play;
    transport.addView(play, weightedButton());
    transport.addView(playerButton("|▸", 14, this::next), weightedButton());
    transport.addView(playerButton("+10", 11, () -> seekBy(SEEK_STEP_MS)), weightedButton());
    LinearLayout.LayoutParams transportParams =
        new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 36);
    transportParams.topMargin = 2;
    screen.addView(transport, transportParams);

    detach(modeText);
    detach(volumeText);
    LinearLayout options = new LinearLayout(context);
    options.setGravity(Gravity.CENTER_VERTICAL);
    options.setPadding(2, 0, 2, 0);
    modeText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 12);
    modeText.setSingleLine(true);
    modeText.setBackground(TtpodUi.glass(0x9d101418, 1, 0x00404040));
    modeText.setTextColor(TtpodUi.FG);
    modeText.setOnClickListener(
        v -> {
          focusPlayerButton(5);
          userAction(this::cycleMode);
        });
    playerButtons.add(modeText);
    options.addView(modeText, new LinearLayout.LayoutParams(102, 24));
    View optionGap = new View(context);
    options.addView(optionGap, new LinearLayout.LayoutParams(0, 1, 1f));
    TextView volumeDown = playerButton("−", 16, () -> adjustVolume(-0.1f));
    volumeDown.setText("音量−");
    volumeDown.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 11);
    options.addView(volumeDown, new LinearLayout.LayoutParams(54, 24));
    volumeText.setTextColor(TtpodUi.MUTED);
    options.addView(volumeText, new LinearLayout.LayoutParams(46, 24));
    TextView volumeUp = playerButton("+", 16, () -> adjustVolume(0.1f));
    volumeUp.setText("音量+");
    volumeUp.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 11);
    options.addView(volumeUp, new LinearLayout.LayoutParams(54, 24));
    LinearLayout.LayoutParams optionsParams =
        new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 26);
    optionsParams.topMargin = 1;
    screen.addView(options, optionsParams);

    LinearLayout softKeys =
        TtpodUi.createSoftKeys(
            context,
            "选项",
            "返回",
            () -> userAction(() -> host.onOptions()),
            () -> userAction(() -> host.onBack()));
    TextView optionsSoftKey = (TextView) softKeys.getChildAt(0);
    TextView backSoftKey = (TextView) softKeys.getChildAt(1);
    playerButtons.add(optionsSoftKey);
    playerButtons.add(backSoftKey);
    optionsSoftKey.setOnClickListener(
        v -> {
          focusPlayerButton(8);
          userAction(() -> host.onOptions());
        });
    backSoftKey.setOnClickListener(
        v -> {
          focusPlayerButton(9);
          userAction(() -> host.onBack());
        });
    LinearLayout.LayoutParams softParams =
        new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 28);
    softParams.topMargin = 2;
    screen.addView(softKeys, softParams);
    if (legacy != null) removeView(legacy);
    refreshLabels();
    updatePlayerButtonSelection();
    requestFocus();
  }

  private TextView playerButton(String label, int textSize, Runnable action) {
    TextView button = new TextView(context);
    button.setText(label);
    button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, textSize);
    button.setTextColor(isVideoMode() ? FG : TtpodUi.FG);
    button.setGravity(Gravity.CENTER);
    button.setIncludeFontPadding(false);
    button.setTypeface(isVideoMode() ? Typeface.DEFAULT : Typeface.MONOSPACE, Typeface.BOLD);
    button.setBackground(
        isVideoMode() ? videoButtonBackground(false) : TtpodUi.glass(0x9d101418, 1, 0x00404040));
    button.setFocusable(true);
    button.setFocusableInTouchMode(true);
    button.setSoundEffectsEnabled(false);
    final int index = playerButtons.size();
    playerButtons.add(button);
    button.setOnClickListener(
        v -> {
          focusPlayerButton(index);
          userAction(action);
        });
    return button;
  }

  private void focusPlayerButton(int index) {
    if (playerButtons.isEmpty()) return;
    selectedPlayerButton = Math.max(0, Math.min(playerButtons.size() - 1, index));
    updatePlayerButtonSelection();
  }

  private void updatePlayerButtonSelection() {
    for (int i = 0; i < playerButtons.size(); i++) {
      TextView button = playerButtons.get(i);
      boolean selected = i == selectedPlayerButton;
      if (isVideoMode()) {
        button.setSelected(selected);
        button.setTextColor(selected ? Color.WHITE : FG);
        button.setBackground(videoButtonBackground(selected));
      } else {
        TtpodUi.applySelected(button, selected);
      }
    }
  }

  private static GradientDrawable videoButtonBackground(boolean selected) {
    GradientDrawable background = roundRect(selected ? 0xff496880 : 0xff263646, 2);
    background.setStroke(1, selected ? 0xffc6dbea : 0xff34495e);
    return background;
  }

  private static void detach(View view) {
    if (view == null) return;
    if (view.getParent() instanceof android.view.ViewGroup) {
      ((android.view.ViewGroup) view.getParent()).removeView(view);
    }
  }

  /**
   * Replaces the host-provided queue with a defensive copy and optionally starts its selected item.
   */
  public void setQueue(List<Track> tracks, int startIndex, boolean autoplay) {
    ensureAlive();
    if (!isVideoMode()) {
      List<Track> copy = tracks == null ? Collections.emptyList() : new ArrayList<>(tracks);
      musicCommand(service -> { service.setMode(mode); service.setQueue(copy, startIndex, autoplay); });
      return;
    }
    releasePlayer();
    queue.clear();
    if (tracks != null) for (Track track : tracks) if (track != null) queue.add(track);
    if (queue.isEmpty()) {
      queueIndex = -1;
      wantedPlaying = false;
      resumeAfterLifecycle = false;
      durationMs = -1;
      state = State.IDLE;
      renderTrack();
      notifyState();
      return;
    }
    queueIndex = startIndex < 0 || startIndex >= queue.size() ? 0 : startIndex;
    wantedPlaying = autoplay;
    resumeAfterLifecycle = false;
    startTrack(queueIndex);
  }

  /** Play the supplied item as the sole item in the queue. */
  public void play(Track track) {
    if (track == null) return;
    setQueue(Collections.singletonList(track), 0, true);
  }

  /** Play an entry in the current queue. */
  public void play(int index) {
    ensureAlive();
    if (!isVideoMode()) { musicCommand(service -> service.play(index)); return; }
    if (index < 0 || index >= queue.size()) return;
    if (index == queueIndex && player != null && state != State.ERROR) {
      if (state == State.PAUSED || state == State.COMPLETED) toggle();
      return;
    }
    wantedPlaying = true;
    resumeAfterLifecycle = false;
    startTrack(index);
  }

  public void toggle() {
    ensureAlive();
    if (!isVideoMode()) { musicCommand(MusicPlaybackService::toggle); return; }
    if (player == null) {
      if (!queue.isEmpty() && queueIndex >= 0) {
        wantedPlaying = true;
        startTrack(queueIndex);
      }
      return;
    }
    if (state == State.LOADING || !isPrepared(player)) {
      wantedPlaying = !wantedPlaying;
      if (!wantedPlaying) setState(State.PAUSED);
      return;
    }
    if (state == State.PLAYING || state == State.BUFFERING || isPlaying(player)) {
      wantedPlaying = false;
      pausedForFocus = false;
      try {
        player.pause();
      } catch (IllegalStateException ignored) {
      }
      setState(State.PAUSED);
      abandonAudioFocus();
      return;
    }
    if (state == State.COMPLETED) {
      try {
        player.seekTo(0);
      } catch (IllegalStateException ignored) {
      }
    }
    wantedPlaying = true;
    startPreparedPlayer(player, playerGeneration);
  }

  public void seekBy(long deltaMs) {
    ensureAlive();
    if (!isVideoMode()) { musicCommand(service -> service.seekBy(deltaMs)); return; }
    if (player == null || durationMs <= 0 || state == State.LOADING || state == State.ERROR) return;
    try {
      long target = PlaybackPolicy.seekTarget(player.getCurrentPosition(), durationMs, deltaMs);
      player.seekTo((int) target);
      refreshTimeAndCallback();
    } catch (IllegalStateException ignored) {
    }
  }

  public void previous() {
    ensureAlive();
    if (!isVideoMode()) { musicCommand(MusicPlaybackService::previous); return; }
    if (player == null || queueIndex < 0 || queue.isEmpty()) return;
    long position = safePosition(player);
    if (!isVideoMode() && position > 3000L) {
      seekBy(-position);
      return;
    }
    int index = PlaybackPolicy.previousIndex(queueIndex, queue.size(), mode, random);
    if (index >= 0) play(index);
  }

  public void next() {
    ensureAlive();
    if (!isVideoMode()) { musicCommand(MusicPlaybackService::next); return; }
    if (player == null || queueIndex < 0 || queue.isEmpty()) return;
    int index = PlaybackPolicy.manualNextIndex(queueIndex, queue.size(), mode, random);
    if (index >= 0) play(index);
  }

  public void setMuted(boolean value) {
    muted = value;
    applyVolume();
    refreshLabels();
  }

  public boolean isMuted() {
    return muted;
  }

  /** Set this player's stream gain only; the phone's system media-volume setting is untouched. */
  public void setVolume(float value) {
    if (Float.isNaN(value) || Float.isInfinite(value)) return;
    volume = Math.max(0f, Math.min(1f, value));
    applyVolume();
    refreshLabels();
  }

  public float getVolume() {
    return volume;
  }

  public Track getCurrentTrack() {
    return queueIndex >= 0 && queueIndex < queue.size() ? queue.get(queueIndex) : null;
  }

  public int getQueueIndex() {
    return queueIndex;
  }

  /** Returns the explicit player presentation, independent of the current item or queue. */
  public boolean isVideoMode() {
    return presentation.isVideoMode();
  }

  public PlaybackPolicy.Mode getMode() {
    return mode;
  }

  public void setMode(PlaybackPolicy.Mode mode) {
    PlaybackPolicy.Mode selected = mode == null ? presentation.defaultPlaybackMode() : mode;
    if (this.mode != selected) {
      this.mode = selected;
      context
          .getSharedPreferences("ultra-media-library", Context.MODE_PRIVATE)
          .edit()
          .putString(presentation.playbackModePreferenceKey(), selected.name())
          .apply();
    }
    if (!isVideoMode()) musicCommand(service -> service.setMode(selected));
    refreshLabels();
  }

  public void cycleMode() {
    setMode(mode.next());
  }

  public String getModeLabel() {
    return presentation.modeLabel(mode);
  }

  public State getState() {
    return state;
  }

  /**
   * Handles full-screen player navigation. D-pad moves a persistent cyan selection; keypad aliases
   * retain direct seek/volume controls for the classic numeric-key layout.
   */
  public boolean handleKey(String key, boolean down) {
    if (key == null) return false;
    String normalized = key.trim().toUpperCase(Locale.ROOT);
    if (normalized.isEmpty()) return false;
    if (isVideoMode() && fullscreen) {
      if (normalized.equals("BACK") || normalized.equals("ESC") || normalized.equals("ESCAPE")
          || normalized.equals("CLEAR") || normalized.equals("MENU") || normalized.equals("OPTIONS")) {
        if (down) userAction(this::backFromPlayer);
        return true;
      }
      if (normalized.equals("OK") || normalized.equals("DPAD_CENTER") || normalized.equals("ENTER")
          || normalized.equals("UP") || normalized.equals("DOWN") || normalized.equals("LEFT")
          || normalized.equals("RIGHT") || normalized.startsWith("DPAD_")) {
        if (down) onVideoViewportClick();
        return true;
      }
    }
    if (settingsOverlay != null) {
      if (down) {
        if (normalized.equals("BACK") || normalized.equals("ESC") || normalized.equals("ESCAPE") || normalized.equals("CLEAR")) dismissSettings();
        else TtpodSettings.handleKey(settingsOverlay, normalized);
      }
      return true;
    }
    if (normalized.equals("MENU") || normalized.equals("OPTIONS")) {
      if (down) userAction(() -> host.onOptions());
      return true;
    }
    if (normalized.equals("BACK") || normalized.equals("ESC") || normalized.equals("ESCAPE")) {
      if (down) userAction(this::backFromPlayer);
      return true;
    }
    if (normalized.equals("CLEAR")) {
      if (down) userAction(this::backFromPlayer);
      return true;
    }
    if (normalized.equals("4") || normalized.equals("NUMPAD_4") || normalized.equals("KEYCODE_4")) {
      handleSeekTapKey("4", down);
      return true;
    }
    if (normalized.equals("6") || normalized.equals("NUMPAD_6") || normalized.equals("KEYCODE_6")) {
      handleSeekTapKey("6", down);
      return true;
    }
    switch (normalized) {
      case "LEFT":
      case "DPAD_LEFT":
        if (down) movePlayerSelection(-1, 0);
        return true;
      case "RIGHT":
      case "DPAD_RIGHT":
        if (down) movePlayerSelection(1, 0);
        return true;
      case "UP":
      case "DPAD_UP":
        if (down) movePlayerSelection(0, -1);
        return true;
      case "DOWN":
      case "DPAD_DOWN":
        if (down) movePlayerSelection(0, 1);
        return true;
      case "MEDIA":
      case "5":
        if (down)
          userAction(
              () -> {
                focusPlayerButton(2);
                toggle();
              });
        return true;
      case "OK":
      case "DPAD_CENTER":
      case "ENTER":
        if (down) activatePlayerSelection();
        return true;
      case "2":
        if (down)
          userAction(
              () -> {
                focusPlayerButton(7);
                adjustVolume(0.1f);
              });
        return true;
      case "8":
        if (down)
          userAction(
              () -> {
                focusPlayerButton(6);
                adjustVolume(-0.1f);
              });
        return true;
      case "PREVIOUS":
      case "MEDIA_PREVIOUS":
        if (down)
          userAction(
              () -> {
                focusPlayerButton(1);
                previous();
              });
        return true;
      case "NEXT":
      case "MEDIA_NEXT":
        if (down)
          userAction(
              () -> {
                focusPlayerButton(3);
                next();
              });
        return true;
      default:
        return false;
    }
  }

  private void handleSeekTapKey(String key, boolean down) {
    if (down) {
      if (key.equals(heldSeekKey)) return;
      cancelHeldSeek();
      heldSeekKey = key;
      heldSeekLong = false;
      main.postDelayed(heldSeekRunnable, SEEK_HOLD_MS);
      return;
    }
    if (!key.equals(heldSeekKey)) return;
    main.removeCallbacks(heldSeekRunnable);
    boolean wasLong = heldSeekLong;
    heldSeekKey = null;
    heldSeekLong = false;
    if (!wasLong) {
      if (key.equals("4"))
        userAction(
            () -> {
              focusPlayerButton(1);
              previous();
            });
      else
        userAction(
            () -> {
              focusPlayerButton(3);
              next();
            });
    }
  }

  private void cancelHeldSeek() {
    main.removeCallbacks(heldSeekRunnable);
    heldSeekKey = null;
    heldSeekLong = false;
  }

  private void movePlayerSelection(int horizontal, int vertical) {
    if (playerButtons.isEmpty()) return;
    int current = Math.max(0, Math.min(playerButtons.size() - 1, selectedPlayerButton));
    if (vertical == 0) {
      int first = current <= 4 ? 0 : (current <= 7 ? 5 : 8);
      int count = current <= 4 ? 5 : (current <= 7 ? 3 : playerButtons.size() - 8);
      int offset = current - first;
      focusPlayerButton(first + (offset + horizontal + count) % count);
      return;
    }
    if (vertical > 0) {
      if (current <= 4) focusPlayerButton(5 + Math.round(current * 2f / 4f));
      else if (current <= 7) focusPlayerButton(8 + (current == 5 ? 0 : 1));
      else focusPlayerButton(current == 8 ? 1 : 3);
    } else {
      if (current <= 4) focusPlayerButton(5 + Math.round(current * 2f / 4f));
      else if (current <= 7) focusPlayerButton(Math.round((current - 5) * 4f / 2f));
      else focusPlayerButton(current == 8 ? 5 : 7);
    }
  }

  private void activatePlayerSelection() {
    if (selectedPlayerButton < 0 || selectedPlayerButton >= playerButtons.size()) return;
    View selected = playerButtons.get(selectedPlayerButton);
    if (selected != null) selected.performClick();
  }

  /** Music observes the Service; video resumes only when its Activity is visible. */
  public void onResume() {
    if (destroyed) return;
    resumed = true;
    if (!isVideoMode()) {
      if (musicService != null) musicService.addListener(musicListener);
      else bindMusicService();
      startTicker();
      return;
    }
    if (resumeAfterLifecycle || wantedPlaying) {
      resumeAfterLifecycle = false;
      if (player != null && isPrepared(player)) startPreparedPlayer(player, playerGeneration);
    }
  }

  /** HOME, another Android app and screen lock leave service-owned music playing. */
  public void onPause() {
    if (destroyed) return;
    resumed = false;
    hideVideoRestoreControl();
    cancelHeldSeek();
    main.removeCallbacks(ticker);
    if (!isVideoMode()) {
      if (musicService != null) musicService.removeListener(musicListener);
      return;
    }
    resumeAfterLifecycle = wantedPlaying;
    if (player != null && isPlaying(player)) {
      try {
        player.pause();
      } catch (IllegalStateException ignored) {
      }
      setState(State.PAUSED);
    }
    abandonAudioFocus();
  }

  /** Call before normal host cleanup when Android destroys the Activity, not on user task exit. */
  public void detachForHostDestroy() {
    if (destroyed) return;
    preserveMusicOnDestroy = true;
    destroy();
  }

  /** Explicit task exit stops music; host destruction only detaches its observer. */
  public void destroy() {
    if (destroyed) return;
    destroyed = true;
    resumed = false;
    wantedPlaying = false;
    hideVideoRestoreControl();
    cancelHeldSeek();
    main.removeCallbacks(ticker);
    destroyLyrics();
    metadataWorker.shutdownNow();
    if (!isVideoMode()) {
      if (musicService != null) {
        musicService.removeListener(musicListener);
        if (!preserveMusicOnDestroy) musicService.stopPlayback();
      }
      musicCommands.clear();
      // Keep an outstanding bind only until its callback can stop the existing service.
      if (musicService != null || preserveMusicOnDestroy) unbindMusicService();
      musicService = null;
    } else releasePlayer();
    releaseSurface();
  }

  private void unbindMusicService() {
    if (!musicBound) return;
    context.getApplicationContext().unbindService(musicConnection);
    musicBound = false;
  }

  @Override
  public void onSurfaceTextureAvailable(SurfaceTexture surfaceTexture, int width, int height) {
    if (destroyed) return;
    if (activeSurface != null) releaseSurface();
    activeTexture = surfaceTexture;
    activeSurface = new Surface(surfaceTexture);
    applyVideoTransform(width, height);
    attachSurfaceIfReady(player, playerGeneration);
  }

  @Override
  public void onSurfaceTextureSizeChanged(SurfaceTexture surfaceTexture, int width, int height) {
    if (surfaceTexture == activeTexture) applyVideoTransform(width, height);
  }

  @Override
  public boolean onSurfaceTextureDestroyed(SurfaceTexture surfaceTexture) {
    if (surfaceTexture == activeTexture) {
      detachPlayerSurface(player, playerGeneration);
      releaseSurface();
    }
    return true;
  }

  @Override
  public void onSurfaceTextureUpdated(SurfaceTexture surfaceTexture) {}

  private void startTrack(int index) {
    if (destroyed || !isVideoMode() || index < 0 || index >= queue.size()) return;
    releasePlayer();
    queueIndex = index;
    Track track = queue.get(index);
    durationMs = -1;
    videoWidth = videoHeight = 0;
    state = State.LOADING;
    renderTrack();
    notifyState();
    final int generation = playerGeneration;
    final MediaPlayer created = new MediaPlayer();
    player = created;
    try {
      created.setAudioStreamType(AudioManager.STREAM_MUSIC);
      if (Build.VERSION.SDK_INT >= 21) {
        AudioAttributes attributes =
            new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(
                    presentation.usesVideoSurface(track.isVideo())
                        ? AudioAttributes.CONTENT_TYPE_MOVIE
                        : AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        created.setAudioAttributes(attributes);
      }
      Uri uri = resolveUri(track);
      if (uri == null) throw new IllegalArgumentException("媒体文件地址无效");
      created.setDataSource(context, uri);
      created.setOnPreparedListener(
          mp -> {
            if (!isCurrent(mp, generation)) return;
            playerPrepared = true;
            durationMs = safeDuration(mp);
            attachSurfaceIfReady(mp, generation);
            setState(State.PAUSED);
            loadMetadata(track, generation);
            if (wantedPlaying && resumed) startPreparedPlayer(mp, generation);
            else refreshTimeAndCallback();
          });
      created.setOnCompletionListener(
          mp -> {
            if (!isCurrent(mp, generation)) return;
            durationMs = safeDuration(mp);
            refreshTimeAndCallback();
            if (mode == PlaybackPolicy.Mode.SINGLE_LOOP) {
              try {
                mp.seekTo(0);
                startPreparedPlayer(mp, generation);
              } catch (IllegalStateException error) {
                fail(track, generation, error);
              }
              return;
            }
            int next = PlaybackPolicy.nextIndex(queueIndex, queue.size(), mode, random);
            if (next >= 0) {
              wantedPlaying = true;
              startTrack(next);
            } else {
              wantedPlaying = false;
              setState(State.COMPLETED);
              abandonAudioFocus();
            }
          });
      created.setOnErrorListener(
          (mp, what, extra) -> {
            if (isCurrent(mp, generation))
              fail(
                  track,
                  generation,
                  new IllegalStateException("MediaPlayer error " + what + "/" + extra));
            return true;
          });
      created.setOnBufferingUpdateListener(
          (mp, percent) -> {
            if (isCurrent(mp, generation)
                && seekBar.getMax() > 0
                && durationMs > 0
                && state == State.BUFFERING) {
              int buffered =
                  (int)
                      Math.min(durationMs, durationMs * Math.max(0, Math.min(100, percent)) / 100L);
              seekBar.setSecondaryProgress(buffered);
            }
          });
      created.setOnInfoListener(
          (mp, what, extra) -> {
            if (!isCurrent(mp, generation)) return true;
            if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START && state == State.PLAYING)
              setState(State.BUFFERING);
            else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END && state == State.BUFFERING)
              setState(isPlaying(mp) ? State.PLAYING : State.PAUSED);
            return true;
          });
      created.setOnVideoSizeChangedListener(
          (mp, width, height) -> {
            if (!isCurrent(mp, generation) || width <= 0 || height <= 0) return;
            videoWidth = width;
            videoHeight = height;
            applyVideoTransform(videoView.getWidth(), videoView.getHeight());
          });
      created.prepareAsync();
      startTicker();
    } catch (Exception error) {
      if (isCurrent(created, generation)) fail(track, generation, error);
    }
  }

  private void startPreparedPlayer(MediaPlayer candidate, int generation) {
    if (!isCurrent(candidate, generation)
        || destroyed
        || !resumed
        || !wantedPlaying
        || !isPrepared(candidate)) return;
    if (isPlaying(candidate)) return;
    if (!requestAudioFocus()) {
      setState(State.PAUSED);
      return;
    }
    try {
      if (state == State.COMPLETED) candidate.seekTo(0);
      candidate.setVolume(effectiveVolume(), effectiveVolume());
      candidate.start();
      pausedForFocus = false;
      resumeAfterLifecycle = false;
      setState(State.PLAYING);
      startTicker();
    } catch (IllegalStateException error) {
      Track track = getCurrentTrack();
      if (track != null) fail(track, generation, error);
    }
  }

  private void onAudioFocusChanged(int change) {
    if (destroyed) return;
    main.post(
        () -> {
          if (destroyed) return;
          if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            ducked = true;
            applyVolume();
          } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
            ducked = false;
            applyVolume();
            if (pausedForFocus && wantedPlaying && resumed && player != null)
              startPreparedPlayer(player, playerGeneration);
            pausedForFocus = false;
          } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            if (player != null && isPlaying(player)) {
              pausedForFocus = true;
              try {
                player.pause();
              } catch (IllegalStateException ignored) {
              }
              setState(State.PAUSED);
            }
          } else if (change == AudioManager.AUDIOFOCUS_LOSS) {
            pausedForFocus = false;
            wantedPlaying = false;
            if (player != null && isPlaying(player)) {
              try {
                player.pause();
              } catch (IllegalStateException ignored) {
              }
            }
            setState(State.PAUSED);
            abandonAudioFocus();
          }
        });
  }

  private boolean requestAudioFocus() {
    if (focusHeld || audioManager == null) return true;
    int result;
    if (Build.VERSION.SDK_INT >= 26) {
      AudioAttributes attributes =
          new AudioAttributes.Builder()
              .setUsage(AudioAttributes.USAGE_MEDIA)
              .setContentType(
                  getCurrentTrack() != null
                          && presentation.usesVideoSurface(getCurrentTrack().isVideo())
                      ? AudioAttributes.CONTENT_TYPE_MOVIE
                      : AudioAttributes.CONTENT_TYPE_MUSIC)
              .build();
      audioFocusRequest =
          new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
              .setAudioAttributes(attributes)
              .setOnAudioFocusChangeListener(audioFocusListener, main)
              .setAcceptsDelayedFocusGain(false)
              .setWillPauseWhenDucked(false)
              .build();
      result = audioManager.requestAudioFocus(audioFocusRequest);
    } else {
      result =
          audioManager.requestAudioFocus(
              audioFocusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
    }
    focusHeld = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    return focusHeld;
  }

  private void abandonAudioFocus() {
    if (!focusHeld || audioManager == null) return;
    try {
      if (Build.VERSION.SDK_INT >= 26 && audioFocusRequest != null)
        audioManager.abandonAudioFocusRequest(audioFocusRequest);
      else audioManager.abandonAudioFocus(audioFocusListener);
    } catch (RuntimeException ignored) {
    }
    focusHeld = false;
    audioFocusRequest = null;
    ducked = false;
    applyVolume();
  }

  private void loadMetadata(Track track, int generation) {
    if (isVideoMode()) return;
    try {
      metadataWorker.execute(
          () -> {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            String title = track.title;
            String artist = track.artist;
            String album = track.album;
            Bitmap bitmap = null;
            try {
              Uri uri = resolveUri(track);
              if (uri != null) retriever.setDataSource(context, uri);
              String foundTitle =
                  retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
              String foundArtist =
                  retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
              String foundAlbum =
                  retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
              if (!empty(foundTitle)) title = foundTitle;
              if (empty(artist) && !empty(foundArtist)) artist = foundArtist;
              if (empty(album) && !empty(foundAlbum)) album = foundAlbum;
              byte[] embedded = retriever.getEmbeddedPicture();
              if (embedded != null) bitmap = decodeScaled(embedded);
            } catch (Exception ignored) {
            } finally {
              try {
                retriever.release();
              } catch (Exception ignored) {
              }
            }
            if (bitmap == null && track.artworkUri != null) bitmap = loadCover(track.artworkUri);
            final String resolvedTitle = empty(title) ? track.title : title;
            final String resolvedArtist = artist;
            final String resolvedAlbum = album;
            final Bitmap resolvedBitmap = bitmap;
            main.post(
                () -> {
                  if (destroyed || generation != playerGeneration || track != getCurrentTrack()) {
                    if (resolvedBitmap != null && !resolvedBitmap.isRecycled())
                      resolvedBitmap.recycle();
                    return;
                  }
                  trackTitle.setText(resolvedTitle);
                  String detail =
                      !empty(resolvedArtist)
                          ? resolvedArtist
                          : (!empty(resolvedAlbum)
                              ? resolvedAlbum
                              : (track.isVideo() ? "本地视频" : "本地音乐"));
                  trackDetail.setText(detail);
                  if (resolvedBitmap != null) {
                    coverView.setImageBitmap(resolvedBitmap);
                    coverView.setVisibility(View.VISIBLE);
                    vinylView.setVisibility(View.GONE);
                  }
                });
          });
    } catch (RuntimeException ignored) {
    }
  }

  private Bitmap loadCover(Uri uri) {
    try (InputStream input = context.getContentResolver().openInputStream(uri)) {
      if (input == null) return null;
      byte[] data = readBounded(input, 8 * 1024 * 1024);
      return decodeScaled(data);
    } catch (Exception ignored) {
      return null;
    }
  }

  private static byte[] readBounded(InputStream input, int maxBytes) throws Exception {
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    byte[] buffer = new byte[8192];
    int count;
    while ((count = input.read(buffer)) != -1) {
      if (out.size() + count > maxBytes) return null;
      out.write(buffer, 0, count);
    }
    return out.toByteArray();
  }

  private static Bitmap decodeScaled(byte[] data) {
    if (data == null || data.length == 0) return null;
    BitmapFactory.Options options = new BitmapFactory.Options();
    options.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(data, 0, data.length, options);
    int sample = 1;
    while (options.outWidth / sample > 256 || options.outHeight / sample > 256) sample *= 2;
    BitmapFactory.Options scaled = new BitmapFactory.Options();
    scaled.inSampleSize = sample;
    return BitmapFactory.decodeByteArray(data, 0, data.length, scaled);
  }

  private void fail(Track track, int generation, Exception error) {
    if (generation != playerGeneration || destroyed) return;
    String message =
        error == null || empty(error.getMessage()) ? "无法解码或读取此本地媒体文件" : error.getMessage();
    wantedPlaying = false;
    releasePlayer();
    setState(State.ERROR);
    statusText.setText("播放失败\n" + message);
    try {
      host.onError(track, message);
    } catch (RuntimeException ignored) {
    }
  }

  /** Expand the LCD video viewport without detaching its TextureView surface. */
  public void setFullscreen(boolean value) {
    if (!isVideoMode()) return;
    hideVideoRestoreControl();
    if (fullscreen != value) {
      fullscreen = value;
      // Keep mediaViewport and its TextureView attached in the same hierarchy. Hiding only the
      // sibling controls lets LinearLayout give the existing viewport the whole LCD immediately,
      // avoiding SurfaceTexture destruction, decoder reattachment and the black transition frame.
      for (int i = 0; i < videoScreen.getChildCount(); i++) {
        View child = videoScreen.getChildAt(i);
        if (child != mediaViewport) child.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
      }
    }
    statusText.setVisibility(fullscreen || state == State.PLAYING ? View.GONE : View.VISIBLE);
    if (fullscreenButton != null) fullscreenButton.setText(fullscreen ? "恢复窗口" : "全屏");
    if (fullscreen && videoRestoreButton != null) {
      videoRestoreButton.setVisibility(View.VISIBLE);
      main.postDelayed(hideVideoRestore, 3000);
    }
    requestLayout();
    applyVideoTransform(videoView.getWidth(), videoView.getHeight());
  }

  public boolean isFullscreen() { return fullscreen; }

  /** Rotate decoded pixels inside the unchanged LCD; never rotate the Android Activity. */
  public void setVideoLandscape(boolean landscape) {
    if (!isVideoMode()) return;
    videoLandscape = landscape;
    applyVideoTransform(videoView.getWidth(), videoView.getHeight());
  }

  public boolean isVideoLandscape() { return videoLandscape; }

  private void onVideoViewportClick() {
    if (!fullscreen) { toggle(); return; }
    if (videoRestoreButton == null) return;
    main.removeCallbacks(hideVideoRestore);
    videoRestoreButton.setVisibility(View.VISIBLE);
    videoRestoreButton.bringToFront();
    main.postDelayed(hideVideoRestore, 3000);
  }

  private void hideVideoRestoreControl() {
    main.removeCallbacks(hideVideoRestore);
    if (videoRestoreButton != null) videoRestoreButton.setVisibility(View.GONE);
  }

  public List<Track> getTracks() { return new ArrayList<>(queue); }

  private void backFromPlayer() {
    if (dismissSettings()) return;
    if (isVideoMode() && fullscreen) {
      host.onToggleFullscreen();
      setFullscreen(false);
    } else host.onBack();
  }

  public void showLyrics() {
    if (isVideoMode()) return;
    new TtpodPreferences(context).showLyrics(true);
    applyLyricPreferences();
    updateLyrics(Math.max(0, seekBar.getProgress()));
  }

  public void showSettings() {
    if (isVideoMode()) return;
    dismissSettings();
    settingsOverlay = TtpodSettings.createView(context, this::dismissSettings);
    android.widget.EditText endpoint = settingsOverlay.findViewWithTag("ttpod-source-endpoint");
    if (endpoint != null) endpoint.setOnClickListener(v -> host.onEditText(endpoint, () -> {}));
    addView(settingsOverlay, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
  }

  public boolean isSettingsVisible() { return settingsOverlay != null; }

  public boolean dismissSettings() {
    if (settingsOverlay == null) return false;
    removeView(settingsOverlay); settingsOverlay = null; applyLyricPreferences(); return true;
  }

  /** Import an explicitly selected LRC/text document for the current track. */
  public void importLyrics(Uri uri) {
    Track track = getCurrentTrack();
    if (isVideoMode() || track == null || uri == null || destroyed) return;
    int token = ++lyricGeneration;
    lyricWorker.execute(() -> {
      try (InputStream input = context.getContentResolver().openInputStream(uri)) {
        if (input == null) throw new java.io.IOException("无法读取歌词文件");
        String text = TtpodMusicApi.readText(input);
        if (text.trim().isEmpty()) throw new java.io.IOException("歌词文件为空");
        main.post(() -> {
          if (destroyed || token != lyricGeneration || getCurrentTrack() != track) return;
          new TtpodPreferences(context).importedLyrics(track.key, text);
          acceptLyrics(text, "已导入歌词");
          showLyrics();
        });
      } catch (Exception error) {
        main.post(() -> { if (!destroyed && token == lyricGeneration) { lyricLines = Collections.emptyList(); lyricPlain = ""; lyricStatus = "导入失败：" + TtpodMusicApi.message(error); lyricIndex = -2; showLyrics(); } });
      }
    });
  }

  private void applyLyricPreferences() {
    if (lyricText == null) return;
    TtpodPreferences prefs = new TtpodPreferences(context);
    lyricText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, prefs.fontSize());
    lyricText.setVisibility(prefs.showLyrics() ? View.VISIBLE : View.GONE);
    lyricIndex = -2;
    updateLyrics(Math.max(0, seekBar.getProgress()));
  }

  private void loadLyrics(Track track) {
    if (isVideoMode() || destroyed) return;
    int token = ++lyricGeneration;
    lyricLines = Collections.emptyList(); lyricPlain = ""; lyricStatus = track == null ? "请选择歌曲" : "正在读取歌词…"; lyricIndex = -2;
    updateLyrics(0);
    if (track == null) return;
    lyricWorker.execute(() -> {
      String text = "", status = "暂无歌词 · 可导入同名 .lrc 文件";
      try {
        text = new TtpodPreferences(context).importedLyrics(track.key);
        if (text.isEmpty()) {
          String path = track.uri != null && "file".equals(track.uri.getScheme()) ? track.uri.getPath() : track.key.startsWith("/") ? track.key : null;
          if (path != null) {
            int dot = path.lastIndexOf('.');
            File sidecar = new File((dot > path.lastIndexOf('/') ? path.substring(0, dot) : path) + ".lrc");
            if (!sidecar.isFile()) sidecar = new File(sidecar.getPath().replaceAll("\\.lrc$", ".LRC"));
            if (sidecar.isFile()) try (InputStream input = new java.io.FileInputStream(sidecar)) { text = TtpodMusicApi.readText(input); }
          }
        }
        if (text.isEmpty() && track.key.startsWith("online:")) text = new TtpodMusicApi(new TtpodPreferences(context)).lyrics(track.key);
      } catch (Exception error) { status = "歌词读取失败：" + TtpodMusicApi.message(error) + " · 可导入本地歌词"; }
      String loaded = text, resultStatus = status;
      main.post(() -> { if (!destroyed && token == lyricGeneration && getCurrentTrack() == track) acceptLyrics(loaded, resultStatus); });
    });
  }

  private void acceptLyrics(String text, String fallback) {
    lyricLines = TtpodLyrics.parse(text);
    lyricPlain = lyricLines.isEmpty() ? text.trim() : "";
    lyricStatus = fallback; lyricIndex = -2;
    updateLyrics(Math.max(0, seekBar.getProgress()));
  }

  private void updateLyrics(long position) {
    if (lyricText == null || lyricText.getVisibility() != View.VISIBLE) return;
    int index = TtpodLyrics.currentLine(lyricLines, position);
    if (index == lyricIndex) return;
    lyricIndex = index;
    Track track = getCurrentTrack();
    String heading = track == null ? "天天动听" : track.title;
    if (lyricLines.isEmpty()) { lyricText.setText(heading + "\n\n" + (lyricPlain.isEmpty() ? lyricStatus : lyricPlain)); return; }
    android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(heading + "\n\n");
    int center = Math.max(0, index), from = Math.max(0, center - 2), to = Math.min(lyricLines.size(), center + 3);
    for (int i = from; i < to; i++) {
      int start = text.length(); text.append(lyricLines.get(i).text).append('\n');
      text.setSpan(new android.text.style.ForegroundColorSpan(i == index ? 0xff65e6f4 : 0xffc3d0d6), start, text.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    lyricText.setText(text);
  }

  private void destroyLyrics() {
    lyricGeneration++;
    lyricWorker.shutdownNow();
  }

  private void renderTrack() {
    if (isVideoMode()) {
      renderVideoTrack();
      return;
    }
    Track track = getCurrentTrack();
    loadLyrics(track);
    coverView.setImageDrawable(null);
    coverView.setVisibility(View.GONE);
    vinylView.setVisibility(View.VISIBLE);
    if (track == null) {
      videoView.setVisibility(View.GONE);
      audioArt.setVisibility(View.VISIBLE);
      trackTitle.setText("选择本地音乐或视频");
      trackDetail.setText("本地音乐 · 天天动听");
      statusText.setText("请从本地媒体库选择文件");
      statusText.setVisibility(View.VISIBLE);
      elapsedText.setText("0:00");
      durationText.setText("--:--");
      seekBar.setMax(0);
      seekBar.setProgress(0);
      toggleText.setText("▶");
      vinylView.setPlaying(false);
      return;
    }
    trackTitle.setText(track.title);
    trackDetail.setText(!empty(track.artist) ? track.artist : (track.isVideo() ? "本地视频" : "本地音乐"));
    videoView.setVisibility(track.isVideo() ? View.VISIBLE : View.GONE);
    audioArt.setVisibility(track.isVideo() ? View.GONE : View.VISIBLE);
    statusText.setVisibility(View.VISIBLE);
    statusText.setText("正在加载媒体…");
    elapsedText.setText("0:00");
    durationText.setText("--:--");
    seekBar.setMax(0);
    seekBar.setProgress(0);
    seekBar.setSecondaryProgress(0);
    toggleText.setText("▶");
  }

  private void renderVideoTrack() {
    Track track = getCurrentTrack();
    videoView.setVisibility(View.VISIBLE);
    trackTitle.setText(track == null ? "选择本地视频" : track.title);
    trackDetail.setText(track == null ? "" : (queueIndex + 1) + "/" + queue.size());
    statusText.setText(track == null ? "请从视频媒体库选择文件" : "正在加载视频…");
    statusText.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
    elapsedText.setText("0:00");
    durationText.setText("--:--");
    seekBar.setMax(0);
    seekBar.setProgress(0);
    seekBar.setSecondaryProgress(0);
    toggleText.setText("▶");
    toggleText.setContentDescription("播放");
  }

  private void setState(State value) {
    state = value;
    if (value == State.LOADING) statusText.setText(isVideoMode() ? "正在加载视频…" : "正在加载媒体…");
    else if (value == State.BUFFERING) statusText.setText("正在缓冲…");
    else if (value == State.ERROR) statusText.setText("播放失败");
    else if (value == State.COMPLETED) statusText.setText("播放完成");
    else if (value == State.PAUSED) statusText.setText("已暂停");
    else if (value == State.PLAYING) statusText.setText("");
    statusText.setVisibility(isVideoMode() && fullscreen || value == State.PLAYING
        ? View.GONE : View.VISIBLE);
    toggleText.setText(value == State.PLAYING || value == State.BUFFERING ? "Ⅱ" : "▶");
    if (isVideoMode())
      toggleText.setContentDescription(
          value == State.PLAYING || value == State.BUFFERING ? "暂停" : "播放");
    if (vinylView != null) vinylView.setPlaying(value == State.PLAYING || value == State.BUFFERING);
    if (value == State.PLAYING || value == State.BUFFERING) startTicker();
    notifyState();
  }

  private void refreshTimeAndCallback() {
    if (destroyed) return;
    long position = !isVideoMode() && musicService != null ? musicService.position() : safePosition(player);
    durationMs = !isVideoMode() && musicService != null ? musicService.duration() : safeDuration(player);
    if (durationMs > Integer.MAX_VALUE) durationMs = Integer.MAX_VALUE;
    elapsedText.setText(PlaybackPolicy.formatTime(position));
    durationText.setText(durationMs < 0 ? "--:--" : PlaybackPolicy.formatTime(durationMs));
    int max = durationMs > 0 ? (int) durationMs : 0;
    if (seekBar.getMax() != max) seekBar.setMax(max);
    if (!seekBar.isPressed()) seekBar.setProgress((int) Math.min(Integer.MAX_VALUE, position));
    if (state == State.BUFFERING && max > 0) seekBar.setSecondaryProgress(max);
    notifyState(position, durationMs);
  }

  private void notifyState() {
    notifyState(!isVideoMode() && musicService != null ? musicService.position() : safePosition(player), durationMs);
  }

  private void notifyState(long position, long duration) {
    updateLyrics(position);
    try {
      host.onPlaybackState(getCurrentTrack(), state, position, duration);
    } catch (RuntimeException ignored) {
    }
  }

  private void refreshLabels() {
    if (modeText != null) modeText.setText(getModeLabel());
    if (volumeText != null) volumeText.setText(muted ? "静音" : Math.round(volume * 100) + "%");
  }

  private void adjustVolume(float delta) {
    setVolume(volume + delta);
  }

  private float effectiveVolume() {
    return muted ? 0f : volume * (ducked ? 0.25f : 1f);
  }

  private void applyVolume() {
    if (!isVideoMode()) {
      final float gain = volume;
      final boolean silence = muted;
      musicCommand(service -> service.setGain(gain, silence));
      return;
    }
    if (player != null) {
      try {
        player.setVolume(effectiveVolume(), effectiveVolume());
      } catch (IllegalStateException ignored) {
      }
    }
  }

  private void userAction(Runnable operation) {
    try {
      host.onUserOperation();
    } catch (RuntimeException ignored) {
    }
    if (operation != null) operation.run();
  }

  private void startTicker() {
    main.removeCallbacks(ticker);
    if (!destroyed && resumed) main.post(ticker);
  }

  private void attachSurfaceIfReady(MediaPlayer candidate, int generation) {
    Track track = getCurrentTrack();
    if (candidate == null
        || activeSurface == null
        || track == null
        || !presentation.usesVideoSurface(track.isVideo())
        || !isCurrent(candidate, generation)) return;
    if (!isPrepared(candidate)) return;
    try {
      candidate.setSurface(activeSurface);
    } catch (IllegalStateException ignored) {
    }
  }

  private void detachPlayerSurface(MediaPlayer candidate, int generation) {
    if (!isPrepared(candidate) || !isCurrent(candidate, generation)) return;
    try {
      candidate.setSurface(null);
    } catch (IllegalStateException | IllegalArgumentException ignored) {
    }
  }

  private void applyVideoTransform(int width, int height) {
    if (width <= 0 || height <= 0 || videoWidth <= 0 || videoHeight <= 0) return;
    float rotatedWidth = videoLandscape ? videoHeight : videoWidth;
    float rotatedHeight = videoLandscape ? videoWidth : videoHeight;
    float scale = Math.min(width / rotatedWidth, height / rotatedHeight);
    Matrix transform = new Matrix();
    transform.setScale(videoWidth * scale / width, videoHeight * scale / height,
        width / 2f, height / 2f);
    if (videoLandscape) transform.postRotate(90, width / 2f, height / 2f);
    videoView.setTransform(transform);
  }

  private void releasePlayer() {
    main.removeCallbacks(ticker);
    MediaPlayer old = player;
    player = null;
    playerPrepared = false;
    playerGeneration++;
    durationMs = -1;
    if (old != null) {
      try {
        old.setOnPreparedListener(null);
        old.setOnCompletionListener(null);
        old.setOnErrorListener(null);
        old.setOnInfoListener(null);
      } catch (RuntimeException ignored) {
      }
      try {
        old.reset();
      } catch (RuntimeException ignored) {
      }
      try {
        old.release();
      } catch (RuntimeException ignored) {
      }
    }
    abandonAudioFocus();
  }

  private void releaseSurface() {
    Surface old = activeSurface;
    activeSurface = null;
    activeTexture = null;
    if (old != null)
      try {
        old.release();
      } catch (RuntimeException ignored) {
      }
  }

  private boolean isCurrent(MediaPlayer candidate, int generation) {
    return !destroyed && player == candidate && playerGeneration == generation;
  }

  private boolean isPrepared(MediaPlayer candidate) {
    return candidate != null && candidate == player && playerPrepared;
  }

  private boolean isPlaying(MediaPlayer candidate) {
    if (!isPrepared(candidate)) return false;
    try {
      return candidate != null && candidate.isPlaying();
    } catch (IllegalStateException ignored) {
      return false;
    }
  }

  private long safePosition(MediaPlayer candidate) {
    if (!isPrepared(candidate)) return 0;
    try {
      return candidate == null ? 0 : Math.max(0, candidate.getCurrentPosition());
    } catch (IllegalStateException ignored) {
      return 0;
    }
  }

  private long safeDuration(MediaPlayer candidate) {
    if (!isPrepared(candidate)) return -1;
    try {
      if (candidate == null) return -1;
      int duration = candidate.getDuration();
      return duration < 0 ? -1 : duration;
    } catch (IllegalStateException ignored) {
      return -1;
    }
  }

  private static Uri resolveUri(Track track) {
    if (track == null) return null;
    if (track.uri != null) return track.uri;
    if (empty(track.key)) return null;
    if (track.key.startsWith("content:")
        || track.key.startsWith("file:")
        || track.key.startsWith("android.resource:")) return Uri.parse(track.key);
    return Uri.fromFile(new File(track.key));
  }

  private static boolean empty(String value) {
    return value == null || value.trim().isEmpty();
  }

  private void ensureAlive() {
    if (destroyed) throw new IllegalStateException("MediaPlayerPanel has been destroyed");
  }

  private TextView tabLabel(String text, boolean selected) {
    TextView view = makeText(text, 13, selected ? ACCENT : MUTED_FG, Gravity.CENTER, selected);
    view.setBackground(roundRect(selected ? 0xff12323d : 0xff202832, 4));
    view.setSoundEffectsEnabled(false);
    return view;
  }

  private TextView controlButton(String text, int size, Runnable action) {
    TextView view = makeText(text, size, FG, Gravity.CENTER, true);
    view.setBackground(roundRect(0xff1b2a33, 4));
    view.setSoundEffectsEnabled(false);
    view.setOnClickListener(v -> userAction(action));
    return view;
  }

  private TextView makeText(String text, float sizePx, int color, int gravity, boolean bold) {
    TextView view = new TextView(context);
    view.setText(text);
    view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, sizePx);
    view.setTextColor(color);
    view.setGravity(gravity);
    view.setIncludeFontPadding(false);
    view.setSoundEffectsEnabled(false);
    if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
    return view;
  }

  private static LinearLayout.LayoutParams weightedButton() {
    return new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
  }

  private static GradientDrawable roundRect(int color, int radiusPx) {
    GradientDrawable drawable = new GradientDrawable();
    drawable.setColor(color);
    drawable.setCornerRadius(radiusPx);
    return drawable;
  }

  private SeekBar makeSeekBar(Context context) {
    SeekBar bar = new SeekBar(context);
    bar.setSoundEffectsEnabled(false);
    bar.setPadding(5, 0, 5, 0);
    bar.setMinimumHeight(22);
    bar.setMax(0);
    bar.setProgress(0);
    GradientDrawable background = roundRect(0xff42505a, 2);
    ShapeDrawable secondaryShape =
        new ShapeDrawable(
            new android.graphics.drawable.shapes.RoundRectShape(
                new float[] {2, 2, 2, 2, 2, 2, 2, 2}, null, null));
    secondaryShape.getPaint().setColor(0xff547b87);
    ClipDrawable secondary =
        new ClipDrawable(secondaryShape, Gravity.LEFT, ClipDrawable.HORIZONTAL);
    ShapeDrawable progressShape =
        new ShapeDrawable(
            new android.graphics.drawable.shapes.RoundRectShape(
                new float[] {2, 2, 2, 2, 2, 2, 2, 2}, null, null));
    progressShape.getPaint().setColor(ACCENT);
    ClipDrawable progress = new ClipDrawable(progressShape, Gravity.LEFT, ClipDrawable.HORIZONTAL);
    LayerDrawable layers =
        new LayerDrawable(
            new android.graphics.drawable.Drawable[] {background, secondary, progress});
    layers.setId(0, android.R.id.background);
    layers.setId(1, android.R.id.secondaryProgress);
    layers.setId(2, android.R.id.progress);
    bar.setProgressDrawable(layers);
    ShapeDrawable thumb = new ShapeDrawable(new OvalShape());
    thumb.getPaint().setColor(Color.WHITE);
    thumb.setIntrinsicWidth(12);
    thumb.setIntrinsicHeight(12);
    bar.setThumb(thumb);
    bar.setThumbOffset(6);
    bar.setSplitTrack(false);
    bar.setBackgroundColor(Color.TRANSPARENT);
    return bar;
  }

  private static final class VinylView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean playing;

    VinylView(Context context) {
      super(context);
      setSoundEffectsEnabled(false);
      setFocusable(true);
    }

    void setPlaying(boolean value) {
      if (playing == value) return;
      playing = value;
      invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      float cx = getWidth() / 2f, cy = getHeight() / 2f;
      float radius = Math.min(getWidth(), getHeight()) * 0.47f;
      paint.setStyle(Paint.Style.FILL);
      paint.setColor(0xffc8d0d3);
      canvas.drawCircle(cx, cy, radius, paint);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(Math.max(1f, radius * 0.055f));
      paint.setColor(0xff78868b);
      canvas.drawCircle(cx, cy, radius * 0.90f, paint);
      paint.setColor(0xffffffff);
      canvas.drawCircle(cx, cy, radius * 0.75f, paint);
      paint.setStyle(Paint.Style.FILL);
      paint.setColor(0xff1187aa);
      canvas.drawCircle(cx, cy, radius * 0.46f, paint);
      paint.setColor(0xff45c9e7);
      canvas.drawCircle(cx, cy, radius * 0.36f, paint);
      paint.setColor(0xff9be9f7);
      canvas.drawCircle(cx - radius * 0.09f, cy - radius * 0.14f, radius * 0.14f, paint);
      paint.setColor(0xff42bad7);
      paint.setTypeface(Typeface.DEFAULT_BOLD);
      paint.setTextAlign(Paint.Align.CENTER);
      paint.setTextSize(radius * 0.38f);
      canvas.drawText("‹", cx - radius * 0.64f, cy + radius * 0.20f, paint);
      canvas.drawText("›", cx + radius * 0.64f, cy + radius * 0.20f, paint);
      paint.setColor(Color.WHITE);
      paint.setTextSize(radius * 0.42f);
      canvas.drawText(playing ? "Ⅱ" : "▶", cx, cy + radius * 0.15f, paint);
    }
  }
}
