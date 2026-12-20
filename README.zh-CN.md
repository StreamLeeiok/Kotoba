<p align="center">
  <a href="README.md">English</a> · <strong>简体中文</strong> · <a href="README.ja.md">日本語</a>
</p>

![言笺 · Kotoba](docs/assets/banner.png)

# 在安卓平板上边听边读双语字幕

言笺用麦克风记录讲座、会议或课程，在屏幕两侧同步显示原文和译文。回看记录时，点一句话，就能听到当时的原声。

**[下载 v0.1.22 预发行版](https://github.com/StreamLeeiok/Kotoba/releases/tag/v0.1.22)** · [从源码构建](#从源码构建) · [MIT 许可](LICENSE) · [自动化检查](https://github.com/StreamLeeiok/Kotoba/actions/workflows/android.yml)

![和纸工坊的日中双语记录，可按时间回听原声](docs/assets/zh/reader.png)

| 从主页开始 | 跟随实时字幕 |
| :---: | :---: |
| [![言笺主页](docs/assets/zh/home.png)](docs/assets/zh/home.png) | [![实时转写和翻译](docs/assets/zh/live.png)](docs/assets/zh/live.png) |

*截图使用虚构的和纸工坊讲解。横屏时原文和译文左右对照，竖屏或分屏空间不足时自动改为上下排列。*

## 第一次录音

1. 准备一台带麦克风的 Android 8.0 或更高版本设备。言笺主要在小米平板 5 上开发和验证。打开[预发行页面](https://github.com/StreamLeeiok/Kotoba/releases/tag/v0.1.22)，在 Assets 中下载并安装 APK。
2. 在主页点「配置 API Key」，填入你自己的[阿里云百炼](https://modelstudio.console.alibabacloud.com/)国际站新加坡地域密钥。使用通用域名时，工作空间 ID 留空。
3. 点「测试连接」并保存。连接测试只会调用快速翻译模型，还需确认账号已开通[转写和精校所需的模型](docs/models.md)。
4. 点「新录音」下方的语言组合。默认日语译简体中文。可选自动识别，或指定最多四种原文语言，再选一种译文语言。应用会记住上次的选择。
5. 确认在场人员同意录音和上传后，点「开始录音」，授予麦克风权限，先试录一小段。停录后可选文件夹，直接返回会保存在根目录。

> **已安装调试版的用户请注意**
>
> 正式签名和调试签名不同，无法直接覆盖安装。卸载会清除本地记录，请先导出需要保留的音频和文字。

## 一句话是怎样被修正的

- **说话时**，屏幕先显示快速转写和译文。原文继续变化时，已有译文会保留到新版译文就绪。
- **每隔 10 秒**，应用最多回听最近 45 秒的音频，只修改最近 30 秒的字幕。改过的词会短暂高亮，译文也会跟着更新。
- **录音结束后**，应用分段精校整条录音，保留「实时版」和「精校版」。切换版本时，播放位置保持不变。中途断网会继续在本地录音，联网后再补齐字幕。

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
