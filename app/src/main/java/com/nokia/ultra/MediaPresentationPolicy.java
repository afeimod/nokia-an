package com.nokia.ultra;

/** Presentation stays with the host's player entry, independently of queue contents or MIME. */
public final class MediaPresentationPolicy {
  private final boolean videoMode;

  public MediaPresentationPolicy(boolean videoMode) {
    this.videoMode = videoMode;
  }

  public boolean isVideoMode() {
    return videoMode;
  }

  public String title() {
    return videoMode ? "RealPlayer" : "天天动听";
  }

  public String playbackModePreferenceKey() {
    return videoMode ? "video-playback-mode" : "playback-mode";
  }

  public PlaybackPolicy.Mode defaultPlaybackMode() {
    return videoMode ? PlaybackPolicy.Mode.SEQUENTIAL : PlaybackPolicy.Mode.LIST_LOOP;
  }

  public String modeLabel(PlaybackPolicy.Mode mode) {
    PlaybackPolicy.Mode selected = mode == null ? defaultPlaybackMode() : mode;
    if (videoMode && selected == PlaybackPolicy.Mode.SINGLE_LOOP) return "单个循环";
    return selected.label();
  }

  /** An explicit video entry also supports files whose picker could not resolve a video MIME. */
  public boolean usesVideoSurface(boolean declaredVideo) {
    return videoMode || declaredVideo;
  }
}
