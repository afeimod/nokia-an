package com.nokia.ultra;

/** Android SMS provider type labels, kept independent of Android for unit testing. */
final class SmsStatus {
  private SmsStatus() {}

  static String label(int type) {
    switch (type) {
      case 1:
        return "收到";
      case 2:
        return "已发送";
      case 3:
        return "草稿";
      case 4:
        return "待发送";
      case 5:
        return "发送失败";
      case 6:
        return "排队中";
      default:
        return "未知状态";
    }
  }
}
