<p align="center">
  <strong>English</strong> · <a href="README.zh-CN.md">简体中文</a> · <a href="README.ja.md">日本語</a>
</p>

![Kotoba · 言笺](docs/assets/banner.png)

# Bilingual captions for Android tablets

Follow a lecture or meeting in two languages. Kotoba transcribes the microphone as you listen, translates each passage and keeps the audio linked to the text. Tap a line later to hear exactly where it came from.

**[Download v0.1.22 pre-release](https://github.com/StreamLeeiok/Kotoba/releases/tag/v0.1.22)** · [Build from source](#build-from-source) · [MIT](LICENSE) · [Android checks](https://github.com/StreamLeeiok/Kotoba/actions/workflows/android.yml)

![A Japanese workshop talk with English translation, timestamps and a playback bar](docs/assets/en/reader.png)

| Choose a recording | Follow live captions |
| :---: | :---: |
| [![Kotoba home](docs/assets/en/home.png)](docs/assets/en/home.png) | [![Live Japanese and English captions](docs/assets/en/live.png)](docs/assets/en/live.png) |

*Screenshots use a fictional workshop transcript. Wide windows show two columns. In narrower windows each translation sits below its original.*

## First recording

1. Use an Android 8.0+ device with a microphone. Kotoba was developed on a Xiaomi Pad 5. Install the signed APK in the [release assets](https://github.com/StreamLeeiok/Kotoba/releases/tag/v0.1.22). The launcher label is **言笺**.
2. The first launch is in Simplified Chinese. Select **设置 → 界面语言 → English**. On Home, tap **Set up API key** and enter your own [Alibaba Cloud Model Studio](https://modelstudio.console.alibabacloud.com/) key for **Singapore · International**. Leave the workspace ID blank for the shared endpoint.
3. Tap **Test connection**, then save. This tests the fast translation model only. Make sure your account can also access the [speech and review models](docs/models.md).
4. Tap the language pair on Home. Japanese → Simplified Chinese is the default. Choose automatic detection or up to four spoken languages, then one translation language. Kotoba remembers the selection.
5. Start a short recording with permission from everyone involved. Grant microphone access. When you stop, choose a folder or keep the default location.

> **Before installing over a development build**
>
> Android requires a matching signing certificate for updates. Export your recordings and text before uninstalling a differently signed build. Uninstalling clears local data.

## What happens to a sentence?

- **As you speak** the first translation stays on screen while a revision is in progress.
- **Every 10 seconds** Kotoba can check up to 45 seconds of audio for context. It only edits the last 30 seconds of captions. Changed words briefly light up and the translation follows.
- **After you stop** a second pass reviews the recording in segments. Open **Reviewed** or **Live** at the same playback position. If the network drops during capture, audio continues locally and missing passages can be filled in after reconnection.

Long-press to select several passages and copy either language or both. Open **⋮ → Export** for M4A audio or TXT, Markdown, PDF and SRT text. **⋮ → Summary** is optional and runs only after confirmation.

## Privacy, data and cost

Recordings, transcripts and translations stay in the app’s local storage. Speech recognition, review and translation send audio or text directly to Model Studio. Summaries send the selected original transcript with passage numbers. Kotoba encrypts the API key locally using Android Keystore. You need permission to record and upload the conversation.

Model calls can incur charges, including the connection test and repeated reviews. Check your account’s quota and billing before a long session. Local WAV audio uses about **115 MB per hour**. See [models, network use and limitations](docs/models.md).

## Build from source

Open the repository root in Android Studio with JDK 17 or 21, Android SDK 35 and Build Tools 35.0.0. Use the included Gradle wrapper. No cloud key is needed to build or run the tests.

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
./gradlew installDebug  # with a connected development device
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. The project uses Kotlin, Jetpack Compose, Room and WorkManager. [Development notes](CONTRIBUTING.md) cover the code layout and testing.

## Credits

Kotoba is released under the [MIT License](LICENSE). The bundled [Noto Serif JP font](app/src/main/assets/OFL-NotoSerifJP.txt) and [Haze](app/src/main/assets/Haze-LICENSE.txt) retain their own licenses.
