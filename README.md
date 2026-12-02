# Nokia N-Gage Ultra · S60 风格安卓桌面

使用提供的 Ultra 机身图片与 S60 界面参考制作的原生 Android 应用，支持 Android 6.0 及以上版本。机身和屏幕通过 Canvas 绘制，功能通过应用内实现或 Android 对应应用完成。

## 使用

- 每次打开时机身屏幕为黑屏。轻按**方向键右侧、中间的方形大按键**开机，播放重绘的握手动画、NOKIA 标识与合成铃声。
- 方向键选择，中心键确认；开机后的方形大按键也可确认，长按显示关机/重启菜单。
- 左侧下方菜单键或右侧圆形功能区的菜单键打开主菜单。右软键返回，橙色侧键回待机，C 键删除拨号字符。
- 数字键在待机时输入号码，在菜单中可用 1–9 快捷打开项目。拨号会打开 Android 拨号盘，由用户确认呼叫。
- 屏幕快捷方式、菜单项目和底部软键也支持触摸。
- 贪吃蛇使用方向键或 2/4/6/8 移动，确认/5 开始或暂停，左软键重新开始。

支持蓝绿/深蓝主题、月历、备忘录、贪吃蛇、音乐选择与播放，以及通过 Android 应用处理短信、联系人、相机、文件、视频、浏览器、录音、闹钟和系统设置。对应功能需要设备安装可处理它的应用；没有应用时会显示说明。备忘录、主题和铃声开关保存在本机。

握手动画与开机音效为重绘/合成版本，不是原始 Nokia 开机视频或录音。主屏运营商文字为仿真装饰。SIS/SISX 和 Java JAR/JAD 运行环境尚未实现；红外协议也尚未实现。

## GitHub Actions 手动构建

工作流**只有 `workflow_dispatch`**，推送、Pull Request 和定时任务都不会触发构建。

1. 将项目改动提交并推送到 GitHub。
2. 在仓库的 **Actions → Android APK (manual) → Run workflow** 中选择分支。
3. 选择 `debug` 或 `release`，再点击 **Run workflow**。
4. 成功后下载 `nokia-ultra-debug-apk` 或 `nokia-ultra-release-apk` 构件。测试和 lint 报告在对应的 `reports` 构件中。

`debug` APK 使用 Android 调试签名，可以直接安装；`release` APK 未签名，需自行签名后安装。项目没有配置私人签名密钥。

构建机使用 Ubuntu 自带的 Android SDK，通过其 `sdkmanager` 明确安装所需平台和 Build Tools，不再通过 `android-actions/setup-android` 初始化第二套 SDK。固定工具版本：

| 工具 | 版本 |
| --- | --- |
| GitHub Actions JDK | Temurin 17 |
| Gradle Wrapper | 8.9（带官方 SHA-256 校验） |
| Android Gradle Plugin | 8.7.3 |
| compileSdk / targetSdk | 35 |
| Android Build Tools | 35.0.0 |
| minSdk | 23 |

## 本地构建

安装 JDK 17、Android SDK Command-line Tools，并将 `ANDROID_HOME` 指向 SDK 目录。也可以在项目根目录的 `local.properties` 中设置 `sdk.dir`（不要提交该机器专用文件）。

```sh
sdkmanager --licenses
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"
chmod +x gradlew
./gradlew --no-daemon :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Windows 使用 `gradlew.bat`。APK 输出至 `app/build/outputs/apk/debug/app-debug.apk`。Android Studio 打开项目根目录即可同步，使用 JDK 17。

核心测试覆盖实体键热区、完整数字键盘映射以及计算器表达式的优先级/错误输入。工作流同时检查 Android 资源、编译与 lint；机身视觉、开机动画和系统应用跳转仍需在真机上验收。

音效生成工具仅使用 Python 标准库；若要重新生成内置音效，运行：

```sh
python3 tools/generate_startup.py
```
