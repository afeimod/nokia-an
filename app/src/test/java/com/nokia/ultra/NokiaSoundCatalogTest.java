package com.nokia.ultra;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public class NokiaSoundCatalogTest {
  @Test
  public void everySchemeHasCompleteExplicitMappingsAndRights() {
    assertEquals(4, NokiaSoundCatalog.builtIns().size());
    Set<String> ids = new HashSet<>();
    Set<String> originalAssets = new HashSet<>();
    for (NokiaSoundCatalog.Scheme scheme : NokiaSoundCatalog.builtIns()) {
      assertTrue(ids.add(scheme.id));
      assertFalse(scheme.source.isEmpty());
      assertFalse(scheme.rights.isEmpty());
      for (NokiaSoundCatalog.Cue cue : NokiaSoundCatalog.Cue.values()) {
        NokiaSoundCatalog.Sample sample = scheme.sample(cue);
        assertNotNull(sample.assetPath);
        assertFalse(sample.mappingNote.isEmpty());
        if (sample.originalFirmwareAudio) originalAssets.add(sample.assetPath);
      }
      if (!NokiaSoundCatalog.SYNTHETIC.equals(scheme.id)) {
        assertTrue(scheme.sample(NokiaSoundCatalog.Cue.KEY).fallback);
        assertTrue(scheme.sample(NokiaSoundCatalog.Cue.KEY).mappingNote.contains("非原机按键音"));
        assertTrue(scheme.rights.contains("专有"));
      }
    }
    assertEquals(9, originalAssets.size());
    assertNotNull(NokiaSoundCatalog.findBuiltIn(NokiaSoundCatalog.DEFAULT_SCHEME));
    assertNull(NokiaSoundCatalog.findBuiltIn("missing"));
    assertNull(NokiaSoundCatalog.findBuiltIn(null));
  }

  @Test
  public void userLabelsCannotMakeAnUnverifiedOriginalClaim() {
    String id = "local-0123456789abcdef0123456789abcdef";
    NokiaSoundCatalog.Scheme scheme =
        NokiaSoundCatalog.imported(id, "Nokia 3310", "user owns recording");
    assertTrue(scheme.imported);
    for (NokiaSoundCatalog.Cue cue : NokiaSoundCatalog.Cue.values()) {
      assertFalse(scheme.sample(cue).originalFirmwareAudio);
      assertTrue(scheme.sample(cue).mappingNote.contains("未经应用鉴定"));
    }
    assertFalse(NokiaSoundCatalog.isSafeImportedId("../../secret"));
    assertFalse(NokiaSoundCatalog.isSafeImportedId("local-"));
    assertFalse(NokiaSoundCatalog.isSafeImportedId(null));
  }

  @Test
  public void allPackagedShortWavesValidateAndStayShort() throws Exception {
    Set<String> checked = new HashSet<>();
    File assets = new File("app/src/main/assets");
    if (!assets.isDirectory()) assets = new File("src/main/assets");
    assertTrue(assets.isDirectory());
    for (NokiaSoundCatalog.Scheme scheme : NokiaSoundCatalog.builtIns()) {
      for (NokiaSoundCatalog.Cue cue : NokiaSoundCatalog.Cue.values()) {
        String path = scheme.sample(cue).assetPath;
        if (!checked.add(path)) continue;
        NokiaWave wave = NokiaWave.read(new File(assets, path));
        assertTrue(wave.sampleRate >= 8000);
        assertTrue(wave.pcm.length > 0);
        assertTrue(wave.pcm.length / (double) (wave.sampleRate * wave.channels * 2) <= 2);
      }
    }
    assertEquals(13, checked.size());
  }

  @Test
  public void rejectsMalformedCompressedSilentAndLongImports() throws Exception {
    byte[] valid = wave(8000, 1, 100);
    assertEquals(8000, NokiaWave.parse(valid).sampleRate);
    assertEquals(1, NokiaWave.parse(valid).channels);
    assertEquals(200, NokiaWave.parse(valid).pcm.length);
    byte[] corrupted = valid.clone();
    corrupted[4] = 0;
    rejects(corrupted);
    corrupted = valid.clone();
    corrupted[20] = 3;
    rejects(corrupted); // IEEE float is not PCM16.
    corrupted = valid.clone();
    corrupted[22] = 6;
    rejects(corrupted); // Unsupported channels.
    corrupted = valid.clone();
    corrupted[34] = 8;
    rejects(corrupted); // Not PCM16.
    corrupted = valid.clone();
    corrupted[32] = 1;
    rejects(corrupted); // Bad block alignment.
    corrupted = valid.clone();
    corrupted[28] = 1;
    rejects(corrupted); // Inconsistent byte rate.
    corrupted = valid.clone();
    corrupted[44] = 0;
    rejects(corrupted); // All silence.
    corrupted = valid.clone();
    corrupted[40] = (byte) 255;
    rejects(corrupted); // Chunk overrun.
    rejects(new byte[0]);
    rejects(new byte[NokiaWave.MAX_BYTES + 1]);
    rejects(wave(8000, 1, 16001));
    rejects(wave(96000, 1, 100));
    try {
      NokiaWave.readBounded(new ByteArrayInputStream(new byte[NokiaWave.MAX_BYTES + 1]));
      fail("oversized import accepted");
    } catch (IOException expected) {
      assertTrue(expected.getMessage().contains("1 MiB"));
    }
  }

  @Test
  public void acceptsUnknownMetadataChunkAndClampsDisplayLabels() throws Exception {
    byte[] original = wave(8000, 2, 100);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write(original, 0, 36);
    out.write(new byte[] {'J', 'U', 'N', 'K', 1, 0, 0, 0, 42, 0}); // Odd payload plus RIFF pad.
    out.write(original, 36, original.length - 36);
    byte[] bytes = out.toByteArray();
    put32(bytes, 4, bytes.length - 8);
    assertEquals(2, NokiaWave.parse(bytes).channels);
    assertEquals("title test", NokiaWave.safeLabel("\n title\ttest \r"));
    assertEquals("本地音效", NokiaWave.safeLabel("\n\t"));
    assertEquals(80, NokiaWave.safeLabel(new String(new char[200]).replace('\0', 'x')).length());
  }

  private static void rejects(byte[] bytes) {
    try {
      NokiaWave.parse(bytes);
      fail("invalid WAV accepted");
    } catch (IOException expected) {
      assertNotNull(expected.getMessage());
    }
  }

  private static byte[] wave(int rate, int channels, int frames) {
    byte[] bytes = new byte[44 + frames * channels * 2];
    System.arraycopy(new byte[] {'R', 'I', 'F', 'F'}, 0, bytes, 0, 4);
    put32(bytes, 4, bytes.length - 8);
    System.arraycopy(new byte[] {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '}, 0, bytes, 8, 8);
    put32(bytes, 16, 16);
    bytes[20] = 1;
    bytes[22] = (byte) channels;
    put32(bytes, 24, rate);
    put32(bytes, 28, rate * channels * 2);
    bytes[32] = (byte) (channels * 2);
    bytes[34] = 16;
    System.arraycopy(new byte[] {'d', 'a', 't', 'a'}, 0, bytes, 36, 4);
    put32(bytes, 40, frames * channels * 2);
    bytes[44] = 1;
    return bytes;
  }

  private static void put32(byte[] b, int o, int v) {
    for (int i = 0; i < 4; i++) b[o + i] = (byte) (v >>> (i * 8));
  }
}
