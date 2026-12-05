package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

public final class SmsStatusTest {
  @Test
  public void providerTypesHaveDistinctAccurateLabels() {
    assertEquals("收到", SmsStatus.label(1));
    assertEquals("已发送", SmsStatus.label(2));
    assertEquals("草稿", SmsStatus.label(3));
    assertEquals("待发送", SmsStatus.label(4));
    assertEquals("发送失败", SmsStatus.label(5));
    assertEquals("排队中", SmsStatus.label(6));
  }

  @Test
  public void unsentAndUnknownTypesNeverClaimSent() {
    for (int type : new int[] {-1, 0, 1, 3, 4, 5, 6, 7, Integer.MAX_VALUE}) {
      assertNotEquals("已发送", SmsStatus.label(type));
    }
    assertEquals("未知状态", SmsStatus.label(0));
    assertEquals("未知状态", SmsStatus.label(7));
  }
}
