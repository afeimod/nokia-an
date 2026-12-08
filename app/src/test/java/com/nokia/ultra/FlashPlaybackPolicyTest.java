package com.nokia.ultra;

import static org.junit.Assert.*;
import java.io.File;
import java.nio.file.Files;
import org.junit.Test;

public class FlashPlaybackPolicyTest {
  @Test public void remoteRequiresAnHttpMovieWithoutCredentials() {
    assertEquals("https://example.com/a%20b.SWF?q=1", FlashPlaybackPolicy.remoteMovie(" https://example.com/a b.SWF?q=1 "));
    assertNull(FlashPlaybackPolicy.remoteMovie("file:///tmp/game.swf"));
    assertNull(FlashPlaybackPolicy.remoteMovie("javascript:game.swf"));
    assertNull(FlashPlaybackPolicy.remoteMovie("https://user:secret@example.com/game.swf"));
    assertNull(FlashPlaybackPolicy.remoteMovie("https://example.com/index.html?movie=game.swf"));
  }

  @Test public void localNamesEncodeOnceAndRejectTraversal() {
    assertEquals("https://nokia-browser.local/local/levels/a%20%2B%25%3F%23.swf", FlashPlaybackPolicy.localUrl("levels/a +%?#.swf"));
    assertNull(FlashPlaybackPolicy.localUrl("../game.swf"));
    assertNull(FlashPlaybackPolicy.localUrl("/game.swf"));
    assertNull(FlashPlaybackPolicy.localUrl("games//game.swf"));
    assertNull(FlashPlaybackPolicy.localUrl("games/./game.swf"));
    assertNull(FlashPlaybackPolicy.localUrl("games\\game.swf"));
    assertNull(FlashPlaybackPolicy.localUrl("games/\ngame.swf"));
    assertEquals("https://nokia-browser.local/local/%252e%252e/game.swf", FlashPlaybackPolicy.localUrl("%2e%2e/game.swf"));
  }

  @Test public void movieBaseKeepsEncodedDirectoryAndDropsQuery() {
    assertEquals("https://example.com:8443/a%20b/", FlashPlaybackPolicy.movieBase("https://example.com:8443/a%20b/game.swf?x=/a.swf#stage"));
    assertEquals("https://nokia-browser.local/local/levels/", FlashPlaybackPolicy.movieBase(FlashPlaybackPolicy.localUrl("levels/game.swf")));
  }

  @Test public void fileLookupCannotEscapeRootIncludingViaSymlink() throws Exception {
    File root = Files.createTempDirectory("flash-root").toFile();
    File outside = Files.createTempDirectory("flash-outside").toFile();
    try {
      assertEquals(new File(root, "game.swf"), FlashPlaybackPolicy.containedFile(root, "game.swf"));
      assertEquals(new File("/game.swf"), FlashPlaybackPolicy.containedFile(new File("/"), "game.swf"));
      assertNull(FlashPlaybackPolicy.containedFile(root, "../outside.swf"));
      Files.createSymbolicLink(new File(root, "escape").toPath(), outside.toPath());
      assertNull(FlashPlaybackPolicy.containedFile(root, "escape/secret.swf"));
      Files.delete(new File(root, "escape").toPath());
    } finally {
      Files.delete(root.toPath());
      Files.delete(outside.toPath());
    }
  }

  @Test public void generatedPlayerUsesSharedRuntimeAndEscapesScriptTerminator() {
    String html = FlashPlaybackPolicy.playerHtml("https://example.com/game.swf?name=</script><script>alert(1)</script>", true, false);
    assertTrue(html.contains("https://nokia-browser.local/assets/browser/flash-bootstrap.js"));
    assertTrue(html.contains("https://nokia-browser.local/assets/browser/handset-keys.js"));
    assertTrue(html.contains("window.__nokiaLoadRuffle()"));
    assertTrue(html.contains("\"allowScriptAccess\":false"));
    assertFalse(html.contains("name=</script>"));
    assertTrue(html.contains("\\u003c/script\\u003e"));
    String documentStart = FlashPlaybackPolicy.playerHtml("https://example.com/game.swf", false, true);
    assertFalse(documentStart.contains("src='https://nokia-browser.local"));
  }
}
