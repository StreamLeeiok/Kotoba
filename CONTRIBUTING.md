# Developing Kotoba

Bug reports and pull requests are welcome in English, 简体中文 or 日本語. For a bug, include the Android version, device, app version, language pair and a short example that you made up. **Keep API keys, private recordings, transcripts and unredacted logs out of issues and commits.**

## Local checks

1. Open the root directory in Android Studio. Install SDK Platform 35 and Build Tools 35.0.0, then use JDK 17 or 21. The Gradle wrapper is included. The first run downloads dependencies.
2. Run `./gradlew assembleDebug testDebugUnitTest lintDebug`. Windows users can run `gradlew.bat` instead. The JVM and Robolectric tests use fixtures and do not need Model Studio credentials.
3. For UI changes, check the three language resources and a narrow window. When changing speech processing, add a regression test covering timing, partial captions or reconnection.
4. Run `./gradlew assembleRelease` to build an unsigned release locally. Keep all signing material outside the repository. Only install a debug build on a development device with a compatible signature.

## Where to look

| Area | Entry points |
| --- | --- |
| Microphone and streaming | [RecordingService](app/src/main/java/app/kotoba/RecordingService.kt), [Streaming](app/src/main/java/app/kotoba/Streaming.kt) |
| Caption corrections | [Review](app/src/main/java/app/kotoba/Review.kt), [Segmentation](app/src/main/java/app/kotoba/Segmentation.kt), [LiveTranslation](app/src/main/java/app/kotoba/LiveTranslation.kt) |
| Recording library | [Store](app/src/main/java/app/kotoba/Store.kt), [Library](app/src/main/java/app/kotoba/Library.kt) |
| Reading and export | [Reading](app/src/main/java/app/kotoba/Reading.kt), [Export](app/src/main/java/app/kotoba/Export.kt) |
| Localized UI | [简体中文](app/src/main/res/values/strings.xml), [English](app/src/main/res/values-en/strings.xml), [日本語](app/src/main/res/values-ja/strings.xml) |
| Regression tests | [Unit and tablet tests](app/src/test/java/app/kotoba) |

## Artwork

The [repository cover](docs/assets/banner.svg) uses the app’s [home illustration](app/src/main/res/drawable/landscape.xml) and [logo](app/src/main/res/drawable/logo.xml). Use fictional, permission-free examples for screenshots. Keep recordings and account identifiers out of the gallery.
