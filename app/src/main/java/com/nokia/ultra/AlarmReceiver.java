package com.nokia.ultra;

import android.app.*;
import android.content.*;
import android.media.*;
import android.os.Build;

/** Reminders use Android's notification surface; opening one returns to the LCD. */
public final class AlarmReceiver extends BroadcastReceiver {
  @Override
  public void onReceive(Context c, Intent intent) {
    NotificationManager manager =
        (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
    String channel = "ultra_alarms";
    if (Build.VERSION.SDK_INT >= 26) {
      NotificationChannel config =
          new NotificationChannel(channel, "Ultra 闹钟", NotificationManager.IMPORTANCE_HIGH);
      config.setSound(
          RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
          new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
      manager.createNotificationChannel(config);
    }
    Intent open =
        new Intent(c, MainActivity.class)
            .putExtra("alarm", true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    PendingIntent pending =
        PendingIntent.getActivity(
            c, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    Notification.Builder b =
        Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(c, channel)
            : new Notification.Builder(c);
    b.setSmallIcon(com.nokia.ultra.R.drawable.ic_ultra)
        .setContentTitle("Nokia Ultra 闹钟")
        .setContentText("时间到了，点按进入机身时钟。")
        .setCategory(Notification.CATEGORY_ALARM)
        .setAutoCancel(true)
        .setContentIntent(pending);
    if (Build.VERSION.SDK_INT < 26)
      b.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
    try {
      manager.notify(811, b.build());
    } catch (SecurityException ignored) {
    }
  }
}
