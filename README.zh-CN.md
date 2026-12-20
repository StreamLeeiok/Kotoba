<p align="center">
  <a href="README.md">English</a> · <strong>简体中文</strong> · <a href="README.ja.md">日本語</a>
</p>

![言笺 · Kotoba](docs/assets/banner.png)

# 安卓平板上的实时转录与翻译

言笺通过麦克风收音，**实时将语音转成文字并翻译**。说话人还没讲完一句，原文和译文就会逐步显示。原文识别有误时，言笺会结合前后语境修正，译文也会随之更新。

**[下载 v0.1.23 预发行版](https://github.com/StreamLeeiok/Kotoba/releases/tag/v0.1.23)** · [从源码构建](#从源码构建) · [自动化检查](https://github.com/StreamLeeiok/Kotoba/actions/workflows/android.yml) · [MIT 许可](LICENSE)

![言笺实时转录日语并翻译成中文，原文和译文分列显示](docs/assets/zh/live.png)

*这段示例中，言笺把集合地点误识别成了「东门」。看 00:30 这一行，日语原文修正为「南口」，中文译文同步改成「南门」，两处改动都带有短暂的高亮。*

## 会议和讲座中的实时转译

- **多种语言混说。** 支持自动识别，也可从 24 种原文语言里指定最多 4 种。例如，日英双语会议可以同时选择日语和英语，统一翻译成中文。译文有 31 种语言和书写形式可选，每次选择一种。
- **边说边纠错。** 每 10 秒最多回听 45 秒的音频来判断语境，只改最近 30 秒的字幕。更新过程中保留已有译文，等新译文就绪再替换。
- **断网继续录音。** 录音服务运行期间，声音会持续保存在本机。重新联网后，应用恢复实时转写，并用本地音频补齐缺失的字幕。

**v0.1.23 更新** · 字幕可以从底部手势区滚入，经过悬浮控制栏后方。向上翻看之前的内容后，点录音控制栏里的「回到实时」即可跟上最新一句。滑到底时，末句完整显示在控制栏上方。

<details>
<summary>查看竖屏排版与「回到实时」按钮</summary>

<img src="docs/assets/zh/portrait.png" width="355" alt="竖屏逐条上下对照，回到实时和结束录音按钮位于底部控制栏内">

</details>

## 第一次录音

1. 准备一台带麦克风的 Android 8.0 或更高版本设备。言笺主要在小米平板 5 上开发和验证。打开[预发行页面](https://github.com/StreamLeeiok/Kotoba/releases/tag/v0.1.23)，在 Assets 中下载并安装 APK。
2. 在主页点「配置 API Key」，填入你自己的[阿里云百炼](https://modelstudio.console.alibabacloud.com/)国际站新加坡地域密钥。使用通用域名时，工作空间 ID 留空。
3. 点「测试连接」并保存。连接测试只会调用快速翻译模型，还需确认账号已开通[转写和精校所需的模型](docs/models.md)。
4. 点「新录音」下方的语言组合。默认日语译简体中文。确定后，应用会记住这组语言。
5. 确认在场人员同意录音和上传后，点「开始录音」，授予麦克风权限，先试录一小段。停录后可选文件夹，直接返回会保存在根目录。

> **已安装调试版的用户请注意**
>
> 正式签名和调试签名不同，无法直接覆盖安装。卸载会清除本地记录，请先导出需要保留的音频和文字。

## 录音结束后

言笺会分段精校整条录音，同时保留「实时版」和「精校版」。点任意一句即可回听原声，切换版本时保留播放位置。

| 主页与最近记录 | 精校版与原声回放 |
| :---: | :---: |
| [![主页](docs/assets/zh/home.png)](docs/assets/zh/home.png) | [![精校版](docs/assets/zh/reader.png)](docs/assets/zh/reader.png) |

长按字幕可以多选，复制原文、译文或两者。点「⋮ → 导出」可保存 M4A 音频，或导出 TXT、Markdown、PDF 和 SRT。总结默认关闭，只有在「⋮ → 总结」中确认后才会生成。

## 隐私、流量与费用

录音、字幕和译文保存在应用的本地存储中。转写、复核和翻译会将相关音频或文字直接发送到百炼。手动总结会发送所选版本的原文和段落编号。API Key 在本机加密保存，密钥由 Android Keystore 保护。

连接测试和重复复核都可能计费。长时间使用前，请在百炼控制台确认各模型的权限、额度和计费状态。每小时本地 WAV 录音约占 **115 MB**。详见[模型与流量说明](docs/models.md)和[中文使用指南](docs/guide.zh-CN.md)。

## 从源码构建

用 Android Studio 打开仓库根目录，准备 JDK 17 或 21、Android SDK 35 和 Build Tools 35.0.0。构建和单元测试无需百炼密钥。

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
./gradlew installDebug  # 连接开发设备后运行
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。项目使用 Kotlin、Jetpack Compose、Room 和 WorkManager。[开发说明](CONTRIBUTING.md)介绍了代码结构和测试方法。

## 许可与致谢

言笺采用 [MIT 许可](LICENSE)。随应用分发的 [Noto Serif JP 字体](app/src/main/assets/OFL-NotoSerifJP.txt)和 [Haze](app/src/main/assets/Haze-LICENSE.txt) 保留各自的许可。
