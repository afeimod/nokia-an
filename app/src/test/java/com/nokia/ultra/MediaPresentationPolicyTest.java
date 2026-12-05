package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MediaPresentationPolicyTest {
  @Test
  public void musicEntryKeepsOriginalIdentityPreferencesAndLabels() {
    MediaPresentationPolicy music = new MediaPresentationPolicy(false);
    assertFalse(music.isVideoMode());
    assertEquals("天天动听", music.title());
    assertEquals("playback-mode", music.playbackModePreferenceKey());
    assertEquals(PlaybackPolicy.Mode.LIST_LOOP, music.defaultPlaybackMode());
    for (PlaybackPolicy.Mode mode : PlaybackPolicy.Mode.values()) {
      assertEquals(mode.label(), music.modeLabel(mode));
    }
    assertEquals("列表循环", music.modeLabel(null));
  }

  @Test
  public void videoEntryHasIndependentIdentityPreferencesAndFileLabels() {
    MediaPresentationPolicy music = new MediaPresentationPolicy(false);
    MediaPresentationPolicy video = new MediaPresentationPolicy(true);
    assertTrue(video.isVideoMode());
    assertEquals("RealPlayer", video.title());
    assertEquals("video-playback-mode", video.playbackModePreferenceKey());
    assertNotEquals(music.playbackModePreferenceKey(), video.playbackModePreferenceKey());
    assertEquals(PlaybackPolicy.Mode.SEQUENTIAL, video.defaultPlaybackMode());
    assertEquals("顺序播放", video.modeLabel(null));
    assertEquals("单个循环", video.modeLabel(PlaybackPolicy.Mode.SINGLE_LOOP));
    for (PlaybackPolicy.Mode mode : PlaybackPolicy.Mode.values()) {
      String label = video.modeLabel(mode);
      assertFalse(label.contains("曲"));
      assertFalse(label.contains("音乐"));
    }
  }

  @Test
  public void videoEntryAttachesSurfaceForUnknownMimeWithoutChangingPresentation() {
    MediaPresentationPolicy video = new MediaPresentationPolicy(true);
    assertTrue(video.usesVideoSurface(false));
    assertTrue(video.usesVideoSurface(true));
    assertTrue(video.isVideoMode());
    assertEquals("RealPlayer", video.title());
  }

  @Test
  public void musicEntryRetainsLegacyMimeDrivenVideoSupportWithoutChangingIdentity() {
    MediaPresentationPolicy music = new MediaPresentationPolicy(false);
    assertFalse(music.usesVideoSurface(false));
    assertTrue(music.usesVideoSurface(true));
    assertFalse(music.isVideoMode());
    assertEquals("天天动听", music.title());
  }
}
