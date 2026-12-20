<p align="center">
  <strong>English</strong> · <a href="README.zh-CN.md">简体中文</a> · <a href="README.ja.md">日本語</a>
</p>

![Kotoba · 言笺](docs/assets/banner.png)

# Real-time transcription and translation for Android tablets

Kotoba turns speech from your microphone into a **live transcript and translation**. Both update as the speaker talks, even mid-sentence. When Kotoba corrects a word, it updates the translation too.

**[Download v0.1.23 pre-release](https://github.com/StreamLeeiok/Kotoba/releases/tag/v0.1.23)** · [Build from source](#build-from-source) · [Android checks](https://github.com/StreamLeeiok/Kotoba/actions/workflows/android.yml) · [MIT](LICENSE)

![Japanese speech transcribed and translated into English in real time](docs/assets/en/live.png)

*In this example, Kotoba first hears “east gate.” At 00:30 it corrects the transcript to 南口 and updates the translation to “south gate.” Both changes are highlighted.*

## During a meeting or lecture

- **Choose the languages.** Use automatic detection or select up to four input languages from 24 options. For a meeting in Japanese and English, select both and choose a single translation target. The app offers 31 target languages and writing variants.
- **See corrections as they happen.** Every 10 seconds, Kotoba can review up to 45 seconds of audio for context. Only the last 30 seconds of text can change. The previous translation stays visible until the next one is ready.
- **Keep recording through a network drop.** The microphone keeps recording locally while the service is running. Live recognition resumes on reconnection and Kotoba fills gaps from the saved audio.

**New in v0.1.23** · Captions scroll behind the floating controls and into the system navigation area. Scroll up to check an earlier sentence, then tap **Back to live** in the recording bar. The newest line remains fully visible above the controls.

<details>
<summary>See the portrait layout and Back to live button</summary>

<img src="docs/assets/en/portrait.png" width="355" alt="Stacked Japanese and English lines with Back to live beside Stop recording">

</details>

## First recording

1. Use an Android 8.0+ device with a microphone. Kotoba was developed on a Xiaomi Pad 5. Install the signed APK in the [release assets](https://github.com/StreamLeeiok/Kotoba/releases/tag/v0.1.23). The launcher label is **言笺**.
2. The first launch is in Simplified Chinese. Select **设置 → 界面语言 → English**. On Home, tap **Set up API key** and enter your own [Alibaba Cloud Model Studio](https://modelstudio.console.alibabacloud.com/) key for **Singapore · International**. Leave the workspace ID blank for the shared endpoint.
3. Tap **Test connection**, then save. This tests the fast translation model only. Make sure your account can also access the [speech and review models](docs/models.md).
4. Tap the language pair on Home. Japanese → Simplified Chinese is the default. Choose the languages you need. Kotoba remembers your selection.
5. Start a short recording with permission from everyone involved. Grant microphone access. When you stop, choose a folder or keep the default location.

> **Before installing over a development build**
>
> Android requires a matching signing certificate for updates. Export your recordings and text before uninstalling a differently signed build. Uninstalling clears local data.

## After recording

Kotoba reviews the audio in segments and keeps both **Live** and **Reviewed** transcripts. Tap a sentence to replay it. Switch versions without losing your playback position.

| Home and recent recordings | Reviewed transcript and playback |
| :---: | :---: |
| [![Home](docs/assets/en/home.png)](docs/assets/en/home.png) | [![Reviewed transcript](docs/assets/en/reader.png)](docs/assets/en/reader.png) |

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
