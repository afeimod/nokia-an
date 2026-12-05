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
        "https://www.bing.com/search?q=hello+world",
        BrowserSafety.normalizeAddress("hello world"));
  }

  @Test
  public void dottedSearchPhrasesStillSearchWithBing() {
    assertEquals("https://www.bing.com/search?q=Nokia+1.4.6+browser",
        BrowserSafety.normalizeAddress("Nokia 1.4.6 browser"));
    assertEquals("https://www.bing.com/search?q=hello+world.com",
        BrowserSafety.normalizeAddress("hello world.com"));
    assertEquals("https://www.bing.com/search?q=%E6%B8%B8%E6%88%8F+%26+Flash",
        BrowserSafety.normalizeAddress("游戏 & Flash"));
  }

  @Test
  public void addressPathsAndExplicitPortsAreNotMistakenForSearches() {
    assertEquals("https://example.com/a%20b?q=hello",
        BrowserSafety.normalizeAddress("example.com/a b?q=hello"));
    assertEquals("https://localhost:8080?q=hello",
        BrowserSafety.normalizeAddress("localhost:8080?q=hello"));
    assertEquals("https://127.0.0.1:9000/",
        BrowserSafety.normalizeAddress("127.0.0.1:9000/"));
    assertEquals("https://[::1]:8080/test",
        BrowserSafety.normalizeAddress("[::1]:8080/test"));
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
