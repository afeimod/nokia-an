package com.nokia.ultra;

import android.app.*;
import android.content.*;
import android.telecom.*;

/** Android binds this service only after the user chooses Ultra as default phone. */
public final class UltraCallService extends InCallService {
  static Call active;
  static UltraCallService service;
  static Runnable changed;
  static Runnable audioChanged;
  private final Call.Callback callback =
      new Call.Callback() {
        @Override
        public void onStateChanged(Call call, int state) {
          notifyUi();
        }
      };

  @Override
  public void onCallAdded(Call call) {
    super.onCallAdded(call);
    active = call;
    service = this;
    call.registerCallback(callback);
    notifyUi();
    Intent intent =
        new Intent(this, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("call", true);
    startActivity(intent);
  }

  @Override
  public void onCallRemoved(Call call) {
    call.unregisterCallback(callback);
    if (active == call) active = null;
    notifyUi();
    super.onCallRemoved(call);
  }

  @Override
  public void onCallAudioStateChanged(CallAudioState audioState) {
    super.onCallAudioStateChanged(audioState);
    notifyAudioUi();
  }

  static void notifyUi() {
    if (changed != null) changed.run();
  }

  static void notifyAudioUi() {
    if (audioChanged != null) audioChanged.run();
  }

  static String number() {
    return active == null || active.getDetails().getHandle() == null
        ? "未知号码"
        : active.getDetails().getHandle().getSchemeSpecificPart();
  }

  static String state() {
    if (active == null) return "通话已结束";
    switch (active.getState()) {
      case Call.STATE_RINGING:
        return "来电";
      case Call.STATE_DIALING:
      case Call.STATE_CONNECTING:
        return "正在呼叫";
      case Call.STATE_ACTIVE:
        return "通话中";
      case Call.STATE_HOLDING:
        return "已保持";
      case Call.STATE_DISCONNECTED:
        return "通话已结束";
      default:
        return "正在连接";
    }
  }
}
