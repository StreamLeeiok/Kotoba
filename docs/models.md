# Model Studio · 模型与用量 · モデルと通信量

[English](../README.md) · [简体中文](../README.zh-CN.md) · [日本語](../README.ja.md)

## Singapore · International

These are the model IDs requested by Kotoba v0.1.22. Verify access and pricing in your own [Model Studio console](https://modelstudio.console.alibabacloud.com/). Availability and billing depend on the account. The app does not supply credits.

| Task · 用途 · 用途 | Model ID |
| --- | --- |
| Live captions · 实时转写 · リアルタイム文字起こし | `qwen-audio-3.1-asr-flash-streaming` |
| Review and gap recovery · 复核、补转与精校 · 再確認と校正 | `qwen-audio-3.1-asr-flash` |
| Translation preview · 初译 · 速報訳 | `qwen-mt-lite` |
| Translation revision · 重译 · 訳文の更新 | `qwen-mt-plus` |
| Optional summary · 按需总结 · 任意の要約 | `deepseek-v4.1-flash-1214` |

The default host is `dashscope-intl.aliyuncs.com`. A dedicated workspace uses its workspace ID. The connection test calls the preview translation model with a short Japanese example. It cannot confirm speech model access, available quota or future charges.

## One hour of audio

A 16 kHz, 16-bit mono recording needs about 115 MB locally. Live review uses overlapping windows. With 360 checks, the audio reviewed could total 16,120 seconds. In that example, the review requests alone send about **688 MB** of Base64-encoded WAV data, or about **129 MB** with experimental 48 kbit/s compression. If encoding fails, Kotoba falls back to WAV. Streaming, translation, reconnection and the final pass add traffic. These are estimates, not billing records.

If you lose connectivity, the microphone keeps recording while the service is running. WorkManager can resume review once online. Battery restrictions or another app taking the microphone can interrupt capture. Audio that was never recorded cannot be recovered.

## 中文说明

以上是应用实际请求的模型 ID。连接测试只验证初译模型。请在自己的账号中确认各模型的权限、额度和价格。连续录制一小时，如果 360 次复核都执行，单是重复复核的上传量就可能达到约 **688 MB**。开启实验性音频压缩后约 **129 MB**，编码失败时会使用 WAV。实时流、翻译、补转和停录精校还会产生额外流量。

后台录音受系统省电策略和麦克风占用情况影响。网络恢复后可以补转已录到的音频，无法恢复没有录到的声音。详见[中文指南](guide.zh-CN.md)。

## 日本語

表はアプリが指定するモデル ID です。接続テストで確認できるのは速報訳のモデルだけです。利用権限、残りの利用枠、料金はアカウントごとに確認してください。1 時間に 360 回チェックした場合、再確認だけでアップロード量は約 **688 MB**、試験的な圧縮を使った場合は約 **129 MB** です。圧縮に失敗すると WAV に戻ります。リアルタイム送信、翻訳、再接続後の補完、録音後の校正は別途通信を行います。

省電力設定や他のアプリによるマイクの使用で録音が中断されることがあります。再接続後に補えるのは、端末に録音できた部分だけです。

## Source

[Model selection](../app/src/main/java/app/kotoba/Timeline.kt) · [Languages](../app/src/main/java/app/kotoba/SpeechLanguages.kt) · [Summary requests](../app/src/main/java/app/kotoba/Summary.kt)
