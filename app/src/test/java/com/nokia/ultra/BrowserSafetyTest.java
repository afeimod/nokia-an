package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class BrowserSafetyTest {
  @Test
  public void normalizesWebAddressesAndSearchesBareWords() {
    assertEquals("https://example.com", BrowserSafety.normalizeAddress("example.com"));
    assertEquals(
        "http://example.com/a%20b", BrowserSafety.normalizeAddress("http://example.com/a b"));
    assertEquals(
        "https://www.google.com/search?q=hello+world",
        BrowserSafety.normalizeAddress("hello world"));
  }

  @Test
  public void rejectsUnsupportedAndMalformedSchemes() {
    assertNull(BrowserSafety.normalizeAddress("javascript:alert(1)"));
    assertNull(BrowserSafety.normalizeAddress("file:///etc/passwd"));
    assertNull(BrowserSafety.normalizeAddress("https://"));
    assertNull(BrowserSafety.normalizeAddress("   "));
  }

  @Test
  public void localPathsRejectTraversalAndNormalizeEncoding() {
    assertEquals("games/hello world.swf", BrowserSafety.safeLocalPath("/games/hello%20world.swf"));
    assertEquals("资料/游戏.swf", BrowserSafety.safeLocalPath("资料/游戏.swf"));
    assertNull(BrowserSafety.safeLocalPath("../secret"));
    assertNull(BrowserSafety.safeLocalPath("%2e%2e/secret"));
    assertNull(BrowserSafety.safeLocalPath("games/%2fsecret"));
    assertNull(BrowserSafety.safeLocalPath("games\\secret"));
  }

  @Test
  public void encodedFileNamesKeepLiteralPercentAndPlus() {
    assertEquals("games/100% done.swf", BrowserSafety.safeLocalPath("games/100%25%20done.swf"));
    assertEquals("games/a+b.swf", BrowserSafety.safeLocalPath("games/a%2Bb.swf"));
    assertEquals("games/a#b?.swf", BrowserSafety.safeLocalPath("games/a%23b%3F.swf"));
  }

  @Test
  public void encodedBackslashesAndControlCharactersAreRejected() {
    assertNull(BrowserSafety.safeLocalPath("games/%5Csecret.swf"));
    assertNull(BrowserSafety.safeLocalPath("games/a%00b.swf"));
  }
}
