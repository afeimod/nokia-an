package com.nokia.ultra;

import java.util.Locale;

/**
 * Chinese launcher captions for applications registered in the supplied RM-670 firmware.
 *
 * <p>UIDs come from bytes 8..11 of the firmware's Apparc registration resources under
 * private/10003a3f, rather than from an assumed S60 application list. Names here are host-side
 * descriptions of those registrations, not a claim that an emulator can run every component.
 * Native Chinese captions take precedence, and unfamiliar internal names never leak into the UI.
 */
public final class Nokia700AppNames {
  private Nokia700AppNames() {}

  /** Accepts either an unsigned native UID or its sign-extended Java int representation. */
  public static String title(long uid, String nativeCaption) {
    String caption = nativeCaption == null ? "" : nativeCaption.trim();
    if (hasChinese(caption)) return caption;
    String translated = knownTitle((int) uid);
    return translated != null ? translated
        : String.format(Locale.ROOT, "系统应用 %08X", uid & 0xffffffffL);
  }

  public static String title(int uid, String nativeCaption) {
    return title(uid & 0xffffffffL, nativeCaption);
  }

  private static boolean hasChinese(String value) {
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if ((c >= '\u3400' && c <= '\u9fff') || (c >= '\uf900' && c <= '\ufaff')) return true;
    }
    return false;
  }

  private static String knownTitle(int uid) {
    switch (uid) {
      // User-facing applications and settings; all identities verified in RM-670 registration RSCs.
      case 0x10005234: return "帮助"; // Cshelp
      case 0x100058B3: return "电话"; // PhoneUi
      case 0x100058C5: return "信息"; // Mce
      case 0x100058CA: return "录音器"; // VoiceRecorder
      case 0x100058EC: return "设置"; // GSApp
      case 0x100058F5: return "语音信箱"; // vm
      case 0x100058F8: return "情景模式"; // ProfileApp
      case 0x10005901: return "日历"; // Calendar
      case 0x10005902: return "计算器"; // Calcsoft
      case 0x10005903: return "时钟"; // clock
      case 0x10005907: return "记事本"; // Notepad
      case 0x1000590A: return "单键拨号"; // Speeddial
      case 0x10005951: return "蓝牙"; // btui
      case 0x10005955: return "服务指令"; // Ussd
      case 0x100059D2: return "证书安装"; // CertSaver
      case 0x10005A22: return "关于手机"; // About
      case 0x10005A32: return "主题模式"; // Psln
      case 0x10008D39: return "网络浏览器"; // BrowserNG
      case 0x10008D5E: return "运营商菜单"; // OperatorMenu
      case 0x101F4CCE: return "名片夹"; // Phonebook2
      case 0x101F4CD3: return "广播信息"; // cbsuiApp
      case 0x101F4CD5: return "通讯记录"; // Logs
      case 0x101F4CE0: return "SIM 卡服务"; // satui
      case 0x101F6DE4: return "同步"; // nsmldssync
      case 0x101F6DE5: return "设备管理"; // NSmlDMSync
      case 0x101F84D0: return "连接管理"; // ConnectionMonitorUi
      case 0x101F84EB: return "文件管理"; // FileManager
      case 0x101F8512: return "程序管理"; // AppMngr2
      case 0x101F8543: return "语音识别"; // vuivoicerecognition
      case 0x101F8555: return "声控命令"; // VCommand
      case 0x101F857A: return "照相机"; // cameraapp
      case 0x101F85C7: return "授权管理"; // DRMRightsManager
      case 0x101FD693: return "Flash 播放器"; // SAFlash
      case 0x101FF968: return "手机转换"; // Switch
      case 0x10201AF2: return "语音合成设置"; // ttsmanager
      case 0x10201B00: return "信息播报"; // messagereaderapplication
      case 0x10204338: return "在线支持"; // OnlineSupport
      case 0x102068E2: return "USB 连接模式"; // usbclasschangeui
      case 0x102072C3: return "音乐播放器"; // mpx
      case 0x102072C4: return "设备更新"; // fotaserver
      case 0x1020781C: return "应用管理服务"; // ApplicationManagement
      case 0x10207A89: return "收音机"; // fmradio
      case 0x10281893: return "视频"; // VideoServices
      case 0x10281C96: return "设置向导"; // SettingWizard
      case 0x10281CAA: return "无线局域网"; // wlansniffer
      case 0x102750F0: return "主屏幕"; // homescreen
      case 0x2000023D: return "压缩管理器"; // ZipManager
      case 0x200009EE: return "照片"; // glx
      case 0x2000259A: return "手机加密"; // devencui
      case 0x2000AFCC: return "主屏幕组件"; // HsBrowser
      case 0x2000F85A: return "软件更新"; // iaupdate
      case 0x200104E7: return "图片查看器"; // glxivwr
      case 0x200122A4: return "欢迎使用"; // Welcome2
      case 0x20012425: return "即时消息"; // IMCVUiApp
      case 0x200159B2: return "视频播放器"; // MPXVideoPlayer
      case 0x200159D0: return "词典"; // MobileDictionary
      case 0x20016C02: return "在线同步"; // OtaSync
      case 0x2001843A: return "Java 安装程序"; // javainstaller
      case 0x2001959B: return "输入设置"; // peninputsetting
      case 0x2001CC11: return "闹钟设置"; // alarmeditorapp
      case 0x2001E25E: return "预测输入设置"; // peninputpredictivesetting
      case 0x2001E277: return "电子邮件"; // FreestyleEmailUi
      case 0x2001FD3D: return "蓝牙开关"; // bttoggle
      case 0x2001FE2F: return "软件更新入口"; // iaupdatelauncher
      case 0x2002429E: return "邮件组件设置"; // emailwidgetsettings
      case 0x20026FC2: return "新建联系人"; // NewContactLauncher
      case 0x2002AE6C: return "搜索"; // SmartSearch
      case 0x200348CB: return "联系人组件"; // contactwidget_ccalauncher
      case 0x200348CC: return "选择联系人"; // contactwidget_selectcontactapp
      // Viewers, installers and background UI components are identified separately from main apps.
      case 0x100056CF: return "屏幕保护"; // screensaver
      case 0x100058BD: return "短信查看器"; // SmsViewer
      case 0x100058DF: return "彩信查看器"; // mmsviewer
      case 0x100058F3: return "系统界面"; // SysAp
      case 0x100058F4: return "系统启动"; // Startup
      case 0x1000597E: return "VPN 策略安装"; // VpnPolIns
      case 0x1000599D: return "文本查看器"; // NpdViewer
      case 0x100059B5: return "自动锁定"; // Autolock
      case 0x10005A3F: return "媒体设置"; // mediasettings
      case 0x10008D3C: return "服务消息查看器"; // PushViewer
      case 0x10008D3F: return "下载描述查看器"; // DdViewer
      case 0x10008D4A: return "内容下载查看器"; // CodViewer
      case 0x10008D64: return "授权获取"; // RoapApp
      case 0x101F4CD6: return "邮件编辑器"; // MsgMailEditor
      case 0x101F4CE4: return "邮件查看器"; // MsgMailViewer
      case 0x101F4CE5: return "名片与日程查看器"; // BVA
      case 0x101F8532: return "链接处理"; // SchemeApp
      case 0x101F85C1: return "地标信息查看器"; // LmkMsgViewer
      case 0x101F8681: return "视频通话"; // videotelui
      case 0x101F86A0: return "彩信通知查看器"; // notviewer
      case 0x101F874A: return "SVG 图像查看器"; // SVGTViewerApp
      case 0x101F875A: return "软件安装程序"; // SWInstSvrUI
      case 0x101F9515: return "Java 界面服务"; // lcdui
      case 0x101F9516: return "Java 控件服务"; // eswt
      case 0x10204339: return "自动配置"; // PnpProvisioning
      case 0x10207218: return "界面捕获服务"; // akncapserver
      case 0x10207277: return "联系人后台服务"; // Pbk2ServerApp
      case 0x102072D8: return "信息编辑器"; // UniEditor
      case 0x1020745A: return "语音信息"; // audiomessage
      case 0x10207839: return "界面设置服务"; // UISettingsSrv
      case 0x10281855: return "输入法服务"; // peninputserver
      case 0x10281861: return "定位设置"; // locsettingsuiserver
      case 0x102818E7: return "声控命令管理"; // vcommandmanager
      case 0x10281B9C: return "默认应用服务"; // defaultappserver
      case 0x10281D15: return "语音命令执行"; // vcexecutorapp
      case 0x10281EF2: return "界面通知服务"; // aknnfysrv
      case 0x102823B5: return "发送服务选择"; // SendUiSr
      case 0x102823C5: return "发送服务"; // senduilauncher
      case 0x102824CD: return "媒体预览"; // LWPlayer
      case 0x10282822: return "网络组件服务"; // WidgetUi
      case 0x10283322: return "屏幕锁定"; // LockApp
      case 0x2000B609: return "联系人操作"; // ccaapp
      case 0x2000F85D: return "更新后台服务"; // iaupdater
      case 0x2000FDC3: return "弹出时钟"; // PopupClock
      case 0x2001114C: return "应用更新服务"; // adtupdater
      case 0x20012C9C: return "Exchange 同步服务"; // EasUiProvider
      case 0x200159D2: return "词典后台服务"; // cudictserver
      case 0x20016BF0: return "任务切换"; // taskswitcher
      case 0x2001E5E1: return "媒体授权服务"; // wmdrmdlaapp
      case 0x2001F40A: return "邮件后台服务"; // fsmailserver
      case 0x2001FE5C: return "触控指针"; // paintcursor
      case 0x20022FE6: return "快速回复"; // ReplyUi
      case 0x20026FE3: return "网络电话配置"; // VoIPProvisioningApp
      case 0x200345D2: return "Java 应用注册服务"; // javaapparcserviceclientproxy
      case 0x20034884: return "Qt 应用加速服务"; // QtAppBooster
      case 0x200348BC: return "共享进度"; // shareprogressui
      case 0x200348D2: return "信息监听服务"; // listenservapp
      // Games bundled on the preset E: drive keep their product names.
      case 0x2002B2DC: return "俄罗斯方块（Tetris）";
      case 0x2005E857: return "割绳子（Cut the Rope）";
      default: return null;
    }
  }
}
