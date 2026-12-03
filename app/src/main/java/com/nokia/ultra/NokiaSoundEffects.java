package com.nokia.ultra;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Retro-phone sound effects. Own one instance per Activity; forward onResume/onPause and call
 * release from onDestroy. Short UI effects are pre-decoded into static AudioTracks on the media
 * stream, so a first click is never lost to asynchronous SoundPool loading. No permissions are
 * requested and no system volume is changed.
 */
public final class NokiaSoundEffects implements AutoCloseable {
  public enum PlaybackBlockReason {
    NONE,
    MASTER_DISABLED,
    CATEGORY_DISABLED,
    APP_MUTED,
    ACTIVITY_PAUSED,
    DEVICE_SILENT,
    DO_NOT_DISTURB,
    MEDIA_VOLUME_ZERO,
    RING_VOLUME_ZERO,
    AUDIO_UNAVAILABLE,
    RELEASED
  }

  public enum Effect {
    /** Physical key click, resolved through the independently selected key scheme. */
    KEY("move.wav", true, true),
    STARTUP("startup.wav", false, false),
    MOVE("move.wav", true, false),
    CONFIRM("confirm.wav", true, false),
    BACK("back.wav", true, false),
    ERROR("error.wav", true, false),
    RINGTONE("ringtone.wav", false, false);

    final String file;
    final boolean shortEffect;
    final boolean keyEffect;

    Effect(String file, boolean shortEffect, boolean keyEffect) {
      this.file = file;
      this.shortEffect = shortEffect;
      this.keyEffect = keyEffect;
    }
  }

  public static final String PREFERENCES = "nokia_sound_effects";
  public static final String PREF_ENABLED = "enabled";
  public static final String PREF_KEY_ENABLED = "key_enabled";
  public static final String PREF_OPERATION_ENABLED = "operation_enabled";
  public static final String PREF_KEY_SCHEME = "key_scheme";
  public static final String PREF_OPERATION_SCHEME = "operation_scheme";
  private static final String PREF_IMPORTED = "imported_sounds_v1";
  public static final int MAX_IMPORTED_SCHEMES = 16;

  /** New installs default to audible UI feedback; an explicitly stored legacy false is retained. */
  public static final boolean DEFAULT_ENABLED = true;

  public static final boolean DEFAULT_KEY_ENABLED = true;
  public static final boolean DEFAULT_OPERATION_ENABLED = true;

  private static final String TAG = "NokiaSoundEffects";
  private static final long KEY_DEBOUNCE_MS = 35L;
  private static final long MOVE_DEBOUNCE_MS = 55L;
  private final Context context;
  private final SharedPreferences preferences;
  private final AudioManager audioManager;
  private final NotificationManager notifications;
  private final EnumMap<Effect, AudioTrack> shortTracks = new EnumMap<>(Effect.class);
  private final EnumMap<Effect, File> files = new EnumMap<>(Effect.class);
  private final Map<String, AudioTrack> libraryTracks = new LinkedHashMap<>();
  private final Map<String, NokiaSoundCatalog.Scheme> imported = new LinkedHashMap<>();
  private String keySchemeId = NokiaSoundCatalog.DEFAULT_SCHEME;
  private String operationSchemeId = NokiaSoundCatalog.DEFAULT_SCHEME;
  private boolean enabled;
  private boolean keyEnabled;
  private boolean operationEnabled;
  private boolean muted;
  private boolean resumed;
  private boolean released;
  private boolean receiverRegistered;
  private boolean audioFocusHeld;
  private long lastKey = -1L;
  private long lastMove = -1L;
  private MediaPlayer player;
  private Effect playerEffect;
  private Effect activeShortEffect;

  private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener =
      (prefs, key) -> {
        if (PREF_ENABLED.equals(key)
            || PREF_KEY_ENABLED.equals(key)
            || PREF_OPERATION_ENABLED.equals(key)
            || PREF_KEY_SCHEME.equals(key)
            || PREF_OPERATION_SCHEME.equals(key)) refreshSettings();
      };
  private final AudioManager.OnAudioFocusChangeListener focusListener =
      change -> {
        if (change == AudioManager.AUDIOFOCUS_LOSS
            || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
            || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) stopAll();
      };
  private final BroadcastReceiver quietReceiver =
      new BroadcastReceiver() {
        @Override
        public void onReceive(Context ignored, Intent intent) {
          synchronized (NokiaSoundEffects.this) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())
                || systemBlockReason(playerEffect == null ? Effect.MOVE : playerEffect)
                    != PlaybackBlockReason.NONE) stopAll();
          }
        }
      };

  public NokiaSoundEffects(Context context) {
    this(context, context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE));
  }

  /**
   * Optional preferences overload lets the host keep this switch in its existing settings store.
   */
  public NokiaSoundEffects(Context context, SharedPreferences preferences) {
    this.context = context.getApplicationContext();
    this.preferences = preferences;
    audioManager = (AudioManager) this.context.getSystemService(Context.AUDIO_SERVICE);
    notifications =
        (NotificationManager) this.context.getSystemService(Context.NOTIFICATION_SERVICE);
    // Synchronous preload: the first physical press and first preview never wait for a loader.
    for (NokiaSoundCatalog.Scheme scheme : NokiaSoundCatalog.builtIns()) {
      for (NokiaSoundCatalog.Cue cue : NokiaSoundCatalog.Cue.values()) {
        String asset = scheme.sample(cue).assetPath;
        if (libraryTracks.containsKey(asset)) continue;
        try {
          libraryTracks.put(asset, prepareShortTrack(cacheAssetPath(asset)));
        } catch (IOException | RuntimeException error) {
          Log.w(TAG, "Unable to prepare library sample " + asset, error);
        }
      }
    }
    loadImports();
    for (Effect effect : Effect.values()) {
      if (effect.shortEffect) continue;
      try {
        files.put(effect, cacheAsset(effect));
      } catch (IOException | RuntimeException error) {
        Log.w(TAG, "Unable to prepare " + effect.file, error);
      }
    }
    refreshSettings();
    preferences.registerOnSharedPreferenceChangeListener(preferenceListener);
  }

  public synchronized boolean isEnabled() {
    return enabled;
  }

  /** Master compatibility switch. Disabling it stops app-owned sounds immediately. */
  public synchronized void setEnabled(boolean enabled) {
    if (released) return;
    this.enabled = enabled;
    preferences.edit().putBoolean(PREF_ENABLED, enabled).apply();
    if (!enabled) stopAll();
  }

  /** Returns whether physical key clicks are enabled (also gated by the master and app mute). */
  public synchronized boolean isKeyEnabled() {
    return keyEnabled;
  }

  public synchronized void setKeyEnabled(boolean enabled) {
    if (released) return;
    keyEnabled = enabled;
    preferences.edit().putBoolean(PREF_KEY_ENABLED, enabled).apply();
    if (!enabled) stopCategory(true);
  }

  /** Returns whether navigation, confirm, back, and error effects are enabled. */
  public synchronized boolean isOperationEnabled() {
    return operationEnabled;
  }

  public synchronized void setOperationEnabled(boolean enabled) {
    if (released) return;
    operationEnabled = enabled;
    preferences.edit().putBoolean(PREF_OPERATION_ENABLED, enabled).apply();
    if (!enabled) stopCategory(false);
  }

  /** Catalog entries expose exact source, rights, and per-cue repurposing/fallback notes. */
  public synchronized List<NokiaSoundCatalog.Scheme> getCatalog() {
    List<NokiaSoundCatalog.Scheme> result = new ArrayList<>(NokiaSoundCatalog.builtIns());
    result.addAll(imported.values());
    return Collections.unmodifiableList(result);
  }

  public synchronized String getKeySchemeId() {
    return keySchemeId;
  }

  public synchronized String getOperationSchemeId() {
    return operationSchemeId;
  }

  public synchronized NokiaSoundCatalog.Scheme getScheme(String id) {
    NokiaSoundCatalog.Scheme builtIn = NokiaSoundCatalog.findBuiltIn(id);
    return builtIn == null ? imported.get(id) : builtIn;
  }

  /** Invalid or unavailable choices return false without changing the previous selection. */
  public synchronized boolean setKeyScheme(String id) {
    return setScheme(id, true);
  }

  public synchronized boolean setOperationScheme(String id) {
    return setScheme(id, false);
  }

  private boolean setScheme(String id, boolean key) {
    if (released || !schemeReady(id, key)) return false;
    stopAll();
    if (key) keySchemeId = id;
    else operationSchemeId = id;
    bindSelections();
    preferences.edit().putString(key ? PREF_KEY_SCHEME : PREF_OPERATION_SCHEME, id).apply();
    return true;
  }

  /** Describe the actual selected sample; UI must display mappingNote for honest fallbacks. */
  public synchronized NokiaSoundCatalog.Sample getSelectedSample(Effect effect) {
    NokiaSoundCatalog.Cue cue = cueFor(effect);
    if (cue == null) return null;
    NokiaSoundCatalog.Scheme scheme = getScheme(effect.keyEffect ? keySchemeId : operationSchemeId);
    return scheme == null ? null : scheme.sample(cue);
  }

  /** Auditions without saving, changing switches, bypassing mute, or ignoring quiet modes. */
  public synchronized boolean previewScheme(String id, Effect effect) {
    NokiaSoundCatalog.Cue cue = cueFor(effect);
    NokiaSoundCatalog.Scheme scheme = getScheme(id);
    if (released || cue == null || scheme == null || !canPlay(effect)) return false;
    return playShort(effect, libraryTracks.get(trackKey(scheme, cue)), false);
  }

  /**
   * User-selected local PCM16 WAV only; <=1 MiB and <=2 seconds. Copies into app-private storage,
   * validates before saving and synchronously preloads. Caller owns/closes the InputStream. Import
   * does not select the scheme. Imported content is never called verified Nokia-original.
   */
  public synchronized String importLocalWave(InputStream input, String label, String rightsNote)
      throws IOException {
    if (released) throw new IOException("音效库已关闭");
    if (NokiaWave.safeRightsNote(rightsNote).isEmpty())
      throw new IOException("请确认自己有权使用该音频，并填写来源/权利说明");
    byte[] bytes = NokiaWave.readBounded(input);
    NokiaWave.parse(bytes);
    String id = "local-" + digest(bytes).substring(0, 32);
    if (!imported.containsKey(id) && imported.size() >= MAX_IMPORTED_SCHEMES)
      throw new IOException("最多导入 16 套；请先删除不需要的本地音效");
    File file = importedFile(id);
    if (!file.getParentFile().isDirectory() && !file.getParentFile().mkdirs())
      throw new IOException("无法创建本地音效目录");
    // Validate/preload a temporary file, then atomically replace the content-addressed destination.
    // Interrupted imports cannot truncate a previously selected local sample.
    File temporary = File.createTempFile("nokia-sound-", ".wav", file.getParentFile());
    AudioTrack track = null;
    try {
      try (FileOutputStream output = new FileOutputStream(temporary)) {
        output.write(bytes);
      }
      try {
        track = prepareShortTrack(temporary);
      } catch (RuntimeException error) {
        throw new IOException("设备无法预载该音频", error);
      }
      if (!temporary.renameTo(file)) throw new IOException("无法保存本地音效");
    } catch (IOException error) {
      if (track != null) track.release();
      throw error;
    } finally {
      if (temporary.exists() && !temporary.delete()) Log.w(TAG, "Unable to remove temporary sound");
    }
    AudioTrack old = libraryTracks.put(id, track);
    if (old != null) {
      stopAll();
      old.release();
    }
    imported.put(
        id,
        NokiaSoundCatalog.imported(
            id, NokiaWave.safeLabel(label), NokiaWave.safeRightsNote(rightsNote)));
    saveImports();
    bindSelections();
    return id;
  }

  public synchronized boolean removeImportedScheme(String id) {
    if (released || !NokiaSoundCatalog.isSafeImportedId(id) || !imported.containsKey(id))
      return false;
    stopAll();
    File file = importedFile(id);
    // Refuse metadata removal on filesystem failure, so the user can retry.
    if (file.exists() && !file.delete()) return false;
    imported.remove(id);
    AudioTrack track = libraryTracks.remove(id);
    if (track != null) track.release();
    if (id.equals(keySchemeId)) keySchemeId = NokiaSoundCatalog.DEFAULT_SCHEME;
    if (id.equals(operationSchemeId)) operationSchemeId = NokiaSoundCatalog.DEFAULT_SCHEME;
    preferences
        .edit()
        .putString(PREF_KEY_SCHEME, keySchemeId)
        .putString(PREF_OPERATION_SCHEME, operationSchemeId)
        .apply();
    saveImports();
    bindSelections();
    return true;
  }

  /** Host's temporary silent profile; it does not discard persisted preferences. */
  public synchronized void setMuted(boolean muted) {
    this.muted = muted;
    if (muted) stopAll();
  }

  /** Current reason physical key clicks would be suppressed, for settings/help UI. */
  public synchronized PlaybackBlockReason getKeyBlockReason() {
    return getBlockReason(Effect.KEY);
  }

  /** Current reason operation effects would be suppressed, for settings/help UI. */
  public synchronized PlaybackBlockReason getOperationBlockReason() {
    return getBlockReason(Effect.CONFIRM);
  }

  /**
   * Explains the first gate currently preventing this app-owned effect. MEDIA_VOLUME_ZERO means the
   * user can raise Android's media volume; system touch-sound settings are not consulted.
   */
  public synchronized PlaybackBlockReason getBlockReason(Effect effect) {
    if (released) return PlaybackBlockReason.RELEASED;
    if (effect == null) return PlaybackBlockReason.AUDIO_UNAVAILABLE;
    boolean categoryEnabled =
        effect.keyEffect ? keyEnabled : !effect.shortEffect || operationEnabled;
    if (!NokiaSoundPolicy.allows(enabled, categoryEnabled, muted, resumed, true)) {
      if (!enabled) return PlaybackBlockReason.MASTER_DISABLED;
      if (!categoryEnabled) return PlaybackBlockReason.CATEGORY_DISABLED;
      if (muted) return PlaybackBlockReason.APP_MUTED;
      return PlaybackBlockReason.ACTIVITY_PAUSED;
    }
    if (effect.shortEffect) {
      AudioTrack track = shortTracks.get(effect);
      if (track == null || track.getState() != AudioTrack.STATE_INITIALIZED)
        return PlaybackBlockReason.AUDIO_UNAVAILABLE;
    } else if (!files.containsKey(effect)) return PlaybackBlockReason.AUDIO_UNAVAILABLE;
    return systemBlockReason(effect);
  }

  public synchronized void onResume() {
    if (released) return;
    resumed = true;
    refreshSettings();
    if (!receiverRegistered) {
      IntentFilter filter = new IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION);
      filter.addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
      filter.addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED);
      try {
        context.registerReceiver(quietReceiver, filter);
        receiverRegistered = true;
      } catch (RuntimeException error) {
        // Every play still checks ringer mode, DND and the relevant stream volume.
        Log.w(TAG, "Unable to observe system quiet mode", error);
      }
    }
  }

  /** Stops playback; old key clicks and previews are never resumed after the Activity returns. */
  public synchronized void onPause() {
    resumed = false;
    stopAll();
    unregisterReceiver();
  }

  /**
   * Plays a short key click. Call once for an actual, non-repeat key-down; do not also call it for
   * the same gesture if the host already emits an operation effect. Too-close calls are dropped,
   * never queued, so delayed clicks cannot play after the user has moved on.
   */
  public synchronized boolean playKey() {
    return play(Effect.KEY);
  }

  /**
   * Plays a one-shot effect. Short effects start immediately from preloaded PCM. Startup and
   * ringtone effects remain asynchronous MediaPlayer sounds. RINGTONE here plays once;
   * startRinging() loops until stopped. Each new sound replaces the app's previous sound.
   */
  public synchronized boolean play(Effect effect) {
    if (effect == null || !canPlay(effect)) return false;
    if (!effect.shortEffect) return playLong(effect, false);
    return playShort(effect, shortTracks.get(effect), true);
  }

  private boolean playShort(Effect effect, AudioTrack track, boolean debounce) {
    if (track == null || track.getState() != AudioTrack.STATE_INITIALIZED) return false;
    long now = android.os.SystemClock.uptimeMillis();
    if (debounce && effect == Effect.KEY && isTooSoon(now, lastKey, KEY_DEBOUNCE_MS)) return false;
    if (debounce && effect == Effect.MOVE && isTooSoon(now, lastMove, MOVE_DEBOUNCE_MS))
      return false;
    try {
      // One app-owned voice, including cross-scheme previews: never layer key/navigation sounds.
      stopAll();
      track.setPlaybackHeadPosition(0);
      track.play();
      activeShortEffect = effect;
      if (debounce && effect == Effect.KEY) lastKey = now;
      if (debounce && effect == Effect.MOVE) lastMove = now;
      return true;
    } catch (RuntimeException error) {
      Log.w(TAG, "Unable to play " + effect.file, error);
      return false;
    }
  }

  /** Pass true for the existing nokia-startup.mp4; its audio must never be doubled. */
  public synchronized boolean playStartup(boolean startupVideoHasAudio) {
    return !startupVideoHasAudio && play(Effect.STARTUP);
  }

  /** For an in-app ringtone preview/simulation; do not double the Android Telecom ringtone. */
  public synchronized boolean startRinging() {
    if (!canPlay(Effect.RINGTONE)) return false;
    if (player != null && playerEffect == Effect.RINGTONE) return true;
    return playLong(Effect.RINGTONE, true);
  }

  public synchronized void stopRinging() {
    if (playerEffect == Effect.RINGTONE) releasePlayer();
  }

  public synchronized void stopAll() {
    for (AudioTrack track : libraryTracks.values()) stopTrack(track);
    activeShortEffect = null;
    releasePlayer();
  }

  /** Idempotent; does not delete shared bitmap/audio assets or change system settings. */
  public synchronized void release() {
    if (released) return;
    stopAll();
    released = true;
    resumed = false;
    unregisterReceiver();
    preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener);
    for (AudioTrack track : libraryTracks.values()) track.release();
    libraryTracks.clear();
    imported.clear();
    shortTracks.clear();
    files.clear();
  }

  @Override
  public void close() {
    release();
  }

  private synchronized void refreshSettings() {
    String newKey =
        resolveSelection(
            preferences.getString(PREF_KEY_SCHEME, NokiaSoundCatalog.DEFAULT_SCHEME), true);
    String newOperation =
        resolveSelection(
            preferences.getString(PREF_OPERATION_SCHEME, NokiaSoundCatalog.DEFAULT_SCHEME), false);
    if (!newKey.equals(keySchemeId) || !newOperation.equals(operationSchemeId)) stopAll();
    keySchemeId = newKey;
    operationSchemeId = newOperation;
    bindSelections();
    enabled =
        NokiaSoundPolicy.readPreference(
            preferences.contains(PREF_ENABLED),
            preferences.getBoolean(PREF_ENABLED, DEFAULT_ENABLED),
            DEFAULT_ENABLED);
    keyEnabled =
        NokiaSoundPolicy.readPreference(
            preferences.contains(PREF_KEY_ENABLED),
            preferences.getBoolean(PREF_KEY_ENABLED, DEFAULT_KEY_ENABLED),
            DEFAULT_KEY_ENABLED);
    operationEnabled =
        NokiaSoundPolicy.readPreference(
            preferences.contains(PREF_OPERATION_ENABLED),
            preferences.getBoolean(PREF_OPERATION_ENABLED, DEFAULT_OPERATION_ENABLED),
            DEFAULT_OPERATION_ENABLED);
    if (!enabled) stopAll();
    else {
      if (!keyEnabled) stopCategory(true);
      if (!operationEnabled) stopCategory(false);
    }
  }

  private boolean canPlay(Effect effect) {
    return getBlockReason(effect) == PlaybackBlockReason.NONE;
  }

  private PlaybackBlockReason systemBlockReason(Effect effect) {
    if (audioManager == null) return PlaybackBlockReason.AUDIO_UNAVAILABLE;
    try {
      // Respect device silent/vibrate and DND even though app UI sounds use the media stream.
      if (audioManager.getRingerMode() != AudioManager.RINGER_MODE_NORMAL)
        return PlaybackBlockReason.DEVICE_SILENT;
      if (notifications != null) {
        int filter = notifications.getCurrentInterruptionFilter();
        if (filter != NotificationManager.INTERRUPTION_FILTER_ALL
            && filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN)
          return PlaybackBlockReason.DO_NOT_DISTURB;
      }
      if (audioManager.getStreamVolume(streamFor(effect)) <= 0)
        return effect == Effect.RINGTONE
            ? PlaybackBlockReason.RING_VOLUME_ZERO
            : PlaybackBlockReason.MEDIA_VOLUME_ZERO;
      return PlaybackBlockReason.NONE;
    } catch (RuntimeException error) {
      return PlaybackBlockReason.AUDIO_UNAVAILABLE;
    }
  }

  private static int streamFor(Effect effect) {
    return effect == Effect.RINGTONE ? AudioManager.STREAM_RING : AudioManager.STREAM_MUSIC;
  }

  private static AudioAttributes attributes(int stream) {
    int usage =
        stream == AudioManager.STREAM_RING
            ? AudioAttributes.USAGE_NOTIFICATION_RINGTONE
            : AudioAttributes.USAGE_MEDIA;
    return new AudioAttributes.Builder()
        .setUsage(usage)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build();
  }

  private AudioTrack prepareShortTrack(File file) throws IOException {
    NokiaWave wave = NokiaWave.read(file);
    int channelMask =
        wave.channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
    int bytesPerFrame = wave.channels * 2;
    if (wave.pcm.length == 0 || wave.pcm.length % bytesPerFrame != 0)
      throw new IOException("Invalid PCM sample length");
    AudioTrack track =
        new AudioTrack.Builder()
            .setAudioAttributes(attributes(AudioManager.STREAM_MUSIC))
            .setAudioFormat(
                new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(wave.sampleRate)
                    .setChannelMask(channelMask)
                    .build())
            .setBufferSizeInBytes(wave.pcm.length)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build();
    try {
      // MODE_STATIC starts at STATE_NO_STATIC_DATA and becomes INITIALIZED only after write().
      if (track.getState() == AudioTrack.STATE_UNINITIALIZED)
        throw new IOException("Unable to initialize media AudioTrack");
      int written = track.write(wave.pcm, 0, wave.pcm.length, AudioTrack.WRITE_BLOCKING);
      if (written != wave.pcm.length || track.getState() != AudioTrack.STATE_INITIALIZED)
        throw new IOException("Unable to preload full PCM sample: " + written);
      // App gain is audible while the user's media volume remains authoritative.
      if (track.setVolume(.90f) != AudioTrack.SUCCESS)
        throw new IOException("Unable to set effect gain");
      return track;
    } catch (IOException | RuntimeException error) {
      track.release();
      throw error;
    }
  }

  private static boolean isTooSoon(long now, long last, long minimumMs) {
    return NokiaSoundPolicy.isWithinDebounce(now, last, minimumMs);
  }

  private static void stopTrack(AudioTrack track) {
    if (track == null) return;
    try {
      if (track.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) track.stop();
    } catch (RuntimeException ignored) {
      // AudioTrack can be torn down concurrently with platform audio-service changes.
    }
  }

  private void stopCategory(boolean key) {
    if (activeShortEffect != null && activeShortEffect.keyEffect == key) {
      for (AudioTrack track : libraryTracks.values()) stopTrack(track);
      activeShortEffect = null;
    }
  }

  @SuppressWarnings("deprecation")
  private boolean playLong(Effect effect, boolean loop) {
    File file = files.get(effect);
    if (file == null || !canPlay(effect)) return false;
    stopAll();
    try {
      if (audioManager.requestAudioFocus(
              focusListener, streamFor(effect), AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
          != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false;
      audioFocusHeld = true;
      MediaPlayer candidate = new MediaPlayer();
      player = candidate;
      playerEffect = effect;
      candidate.setAudioAttributes(attributes(streamFor(effect)));
      candidate.setDataSource(file.getAbsolutePath());
      candidate.setLooping(loop);
      candidate.setVolume(.72f, .72f);
      candidate.setOnPreparedListener(
          mp -> {
            synchronized (NokiaSoundEffects.this) {
              if (player == mp && canPlay(effect)) {
                try {
                  mp.start();
                } catch (RuntimeException error) {
                  Log.w(TAG, "Unable to start " + effect.file, error);
                  releasePlayer();
                }
              } else if (player == mp) releasePlayer();
            }
          });
      candidate.setOnCompletionListener(
          mp -> {
            synchronized (NokiaSoundEffects.this) {
              if (player == mp) releasePlayer();
            }
          });
      candidate.setOnErrorListener(
          (mp, what, extra) -> {
            synchronized (NokiaSoundEffects.this) {
              if (player == mp) releasePlayer();
            }
            return true;
          });
      candidate.prepareAsync();
      return true;
    } catch (IOException | RuntimeException error) {
      Log.w(TAG, "Unable to play " + effect.file, error);
      releasePlayer();
      return false;
    }
  }

  @SuppressWarnings("deprecation")
  private void releasePlayer() {
    MediaPlayer previous = player;
    player = null;
    playerEffect = null;
    if (previous != null) {
      previous.setOnPreparedListener(null);
      previous.setOnCompletionListener(null);
      previous.setOnErrorListener(null);
      previous.release();
    }
    if (audioFocusHeld && audioManager != null) {
      audioFocusHeld = false;
      audioManager.abandonAudioFocus(focusListener);
    }
  }

  private void unregisterReceiver() {
    if (receiverRegistered) {
      receiverRegistered = false;
      try {
        context.unregisterReceiver(quietReceiver);
      } catch (IllegalArgumentException ignored) {
        // The Activity may already be tearing down after a system configuration change.
      }
    }
  }

  private static NokiaSoundCatalog.Cue cueFor(Effect effect) {
    if (effect == null || !effect.shortEffect) return null;
    return NokiaSoundCatalog.Cue.valueOf(effect.name());
  }

  private String trackKey(NokiaSoundCatalog.Scheme scheme, NokiaSoundCatalog.Cue cue) {
    return scheme.imported ? scheme.id : scheme.sample(cue).assetPath;
  }

  private boolean schemeReady(String id, boolean key) {
    NokiaSoundCatalog.Scheme scheme = getScheme(id);
    if (scheme == null) return false;
    for (NokiaSoundCatalog.Cue cue : NokiaSoundCatalog.Cue.values()) {
      if ((cue == NokiaSoundCatalog.Cue.KEY) != key) continue;
      AudioTrack track = libraryTracks.get(trackKey(scheme, cue));
      if (track == null || track.getState() != AudioTrack.STATE_INITIALIZED) return false;
    }
    return true;
  }

  private String resolveSelection(String stored, boolean key) {
    if (schemeReady(stored, key)) return stored;
    if (schemeReady(NokiaSoundCatalog.DEFAULT_SCHEME, key)) return NokiaSoundCatalog.DEFAULT_SCHEME;
    return NokiaSoundCatalog.SYNTHETIC;
  }

  private void bindSelections() {
    for (Effect effect : Effect.values()) {
      NokiaSoundCatalog.Cue cue = cueFor(effect);
      if (cue == null) continue;
      NokiaSoundCatalog.Scheme scheme =
          getScheme(effect.keyEffect ? keySchemeId : operationSchemeId);
      AudioTrack track = scheme == null ? null : libraryTracks.get(trackKey(scheme, cue));
      if (track == null) shortTracks.remove(effect);
      else shortTracks.put(effect, track);
    }
  }

  private File importedFile(String id) {
    if (!NokiaSoundCatalog.isSafeImportedId(id))
      throw new IllegalArgumentException("Invalid sound id");
    return new File(new File(context.getFilesDir(), "nokia-imported-sounds"), id + ".wav");
  }

  private void loadImports() {
    try {
      JSONArray array = new JSONArray(preferences.getString(PREF_IMPORTED, "[]"));
      for (int i = 0; i < Math.min(array.length(), MAX_IMPORTED_SCHEMES); i++) {
        try {
          JSONObject item = array.getJSONObject(i);
          String id = item.getString("id");
          if (!NokiaSoundCatalog.isSafeImportedId(id) || imported.containsKey(id)) continue;
          NokiaSoundCatalog.Scheme scheme =
              NokiaSoundCatalog.imported(
                  id,
                  NokiaWave.safeLabel(item.getString("title")),
                  NokiaWave.safeRightsNote(item.getString("rights")));
          AudioTrack track = prepareShortTrack(importedFile(id));
          imported.put(id, scheme);
          libraryTracks.put(id, track);
        } catch (IOException | JSONException | RuntimeException error) {
          Log.w(TAG, "Skipping unavailable imported sound", error);
        }
      }
    } catch (JSONException error) {
      Log.w(TAG, "Invalid imported sound metadata", error);
    }
  }

  private void saveImports() {
    JSONArray array = new JSONArray();
    try {
      for (NokiaSoundCatalog.Scheme scheme : imported.values()) {
        JSONObject item = new JSONObject();
        item.put("id", scheme.id).put("title", scheme.title).put("rights", scheme.rights);
        array.put(item);
      }
    } catch (JSONException error) {
      throw new IllegalStateException("无法保存导入音效信息", error);
    }
    preferences.edit().putString(PREF_IMPORTED, array.toString()).apply();
  }

  private static String digest(byte[] bytes) throws IOException {
    try {
      byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes);
      StringBuilder text = new StringBuilder();
      for (byte value : hash)
        text.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
      return text.toString();
    } catch (NoSuchAlgorithmException error) {
      throw new IOException(error);
    }
  }

  private File cacheAssetPath(String asset) throws IOException {
    File directory = new File(context.getCacheDir(), "nokia-sound-library-v1");
    if (!directory.isDirectory() && !directory.mkdirs())
      throw new IOException("Unable to create sound cache");
    // Asset names come only from the immutable application catalog, never from user labels.
    File destination = new File(directory, asset.replace('/', '_'));
    try (InputStream input = context.getAssets().open(asset);
        FileOutputStream output = new FileOutputStream(destination)) {
      byte[] buffer = new byte[8192];
      int count;
      while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
    }
    return destination;
  }

  /** Uses streams so WAV playback works when an APK packager compresses WAV assets. */
  private File cacheAsset(Effect effect) throws IOException {
    File directory = new File(context.getCacheDir(), "nokia-sounds-v1");
    if (!directory.isDirectory() && !directory.mkdirs())
      throw new IOException("Unable to create sound cache");
    File destination = new File(directory, effect.file);
    // Regenerate the tiny private cache from packaged assets to avoid stale data after updates.
    try (InputStream input = context.getAssets().open("sounds/" + effect.file);
        FileOutputStream output = new FileOutputStream(destination)) {
      byte[] buffer = new byte[8192];
      int count;
      while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
    }
    return destination;
  }
}
