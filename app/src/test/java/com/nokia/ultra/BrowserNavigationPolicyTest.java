package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class BrowserNavigationPolicyTest {
  @Test
  public void localAndLanMainDocumentGetsOneHttpRetryWithPathAndQueryPreserved() {
    String url = "https://router.local:8443/a%2Fb?x=1&next=%2Fhome#section";
    assertEquals(
        "http://router.local:8443/a%2Fb?x=1&next=%2Fhome#section",
        BrowserNavigationPolicy.httpsFallback(url, url, "GET", true, false));
    assertEquals(
        "http://192.168.1.1/admin",
        BrowserNavigationPolicy.httpsFallback(
            "https://192.168.1.1/admin", "https://192.168.1.1/admin", "get", true, false));
    assertEquals(
        "http://[fd00::1]/",
        BrowserNavigationPolicy.httpsFallback(
            "https://[fd00::1]/", "https://[fd00::1]/", "GET", true, false));
  }

  @Test
  public void publicHttpsAndMalformedAddressesNeverDowngrade() {
    assertNull(fallback("https://example.com/game.swf"));
    assertNull(fallback("https://example.com:443/game"));
    assertNull(fallback("https://256.1.1.1/"));
    assertNull(fallback("https://u:p@router.local/"));
    assertNull(fallback("ftp://router.local/"));
    assertNull(fallback("https:///missing-host"));
  }

  @Test
  public void onlyExactMainFrameGetMayConsumeSingleRetry() {
    String url = "https://nas.local/";
    assertNull(BrowserNavigationPolicy.httpsFallback(url, url, "POST", true, false));
    assertNull(BrowserNavigationPolicy.httpsFallback(url, url, "GET", false, false));
    assertNull(
        BrowserNavigationPolicy.httpsFallback("https://child.local/", url, "GET", true, false));
    assertNull(BrowserNavigationPolicy.httpsFallback(url, url, "GET", true, true));
    assertNull(BrowserNavigationPolicy.httpsFallback(null, url, "GET", true, false));
  }

  private static String fallback(String url) {
    return BrowserNavigationPolicy.httpsFallback(url, url, "GET", true, false);
  }
}
