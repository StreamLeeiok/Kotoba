<p align="center">
  <a href="README.md">English</a> · <a href="README.zh-CN.md">简体中文</a> · <strong>日本語</strong>
</p>

![Kotoba · 言笺](docs/assets/banner.png)

# Android タブレットでリアルタイム文字起こし・翻訳

Kotoba は、マイクで拾った音声を**リアルタイムで文字に起こし、翻訳します**。話し手が一文を言い終える前から、原文と訳文が順に表示されます。前後の文脈から聞き取りの誤りを修正すると、訳文も更新されます。

**[先行公開版 v0.1.23 をダウンロード](https://github.com/StreamLeeiok/Kotoba/releases/tag/v0.1.23)** · [ソースからビルド](#ソースからビルド) · [ビルドとテスト](https://github.com/StreamLeeiok/Kotoba/actions/workflows/android.yml) · [MIT ライセンス](LICENSE)

![英語の発話をリアルタイムで文字に起こし、日本語に翻訳する画面](docs/assets/ja/live.png)

*画面は架空の会話です。00:30 の行で、英語の認識結果が「east gate」から「south gate」に修正され、日本語訳も「東口」から「南口」に変わります。色の付いた部分が修正箇所です。*

## 会議や講義で使う

- **複数の言語に対応。** 音声の言語は自動で検出するか、24 言語から最大 4 言語を指定できます。例えば英語と中国語が混ざる会議では、両方を選んで日本語に翻訳できます。翻訳先は言語と表記の違いを含む 31 の選択肢から 1 つ選びます。
- **発話中に修正。** 10 秒ごとに直近最大 45 秒の音声を参照し、直近 30 秒の字幕だけを修正します。新しい訳文が届くまでは前の訳文が残ります。
- **通信が途切れても録音を継続。** 録音サービスが動作している間は音声を端末に保存します。再接続するとリアルタイムの文字起こしを再開し、保存した音声から字幕の抜けを補います。

**v0.1.23 の変更点** · 字幕が画面下端から操作バーの背後を通ってスクロールします。前の発言を確認したら、録音バーの「最新に戻る」をタップしてください。最後の一文は操作バーの上に収まります。

<details>
<summary>縦向きの画面と「最新に戻る」ボタンを見る</summary>

<img src="docs/assets/ja/portrait.png" width="355" alt="英語と日本語を上下に並べ、録音バーに最新に戻るボタンを表示した縦画面">

</details>

## はじめて録音する

1. マイクを搭載した Android 8.0 以上の端末を用意します。主な動作確認端末は Xiaomi Pad 5 です。[リリースページ](https://github.com/StreamLeeiok/Kotoba/releases/tag/v0.1.23)の Assets から APK をインストールします。ホーム画面でのアプリ名は「言笺」です。
2. 初回起動時は簡体字中国語で表示されます。「设置 → 界面语言 → 日本語」で切り替えます。ホームの「API キーを設定」から、ご自身の [Alibaba Cloud Model Studio](https://modelstudio.console.alibabacloud.com/) のキーを入力してください。対象はシンガポールの International 環境です。共通エンドポイントを使う場合、ワークスペース ID は空欄にします。
3. 「接続テスト」を実行し、設定を保存します。テストで確認できるのは高速翻訳モデルのみです。[音声認識や校正に使うモデル](docs/models.md)の利用権限も確認してください。
4. 「新規録音」の下にある言語の組み合わせをタップします。初期設定は日本語から中国語（簡体字）への翻訳です。選んだ言語の組み合わせは次回も使えます。
5. 録音とクラウドへの送信について参加者の同意を得てから「録音を開始」をタップし、マイクの使用を許可します。録音を終えると保存先を選べます。

> **開発用の APK をお使いの方へ**
>
> 署名が異なる APK は上書きできません。アンインストールすると端末内の記録が消えるため、必要な音声とテキストを先に書き出してください。

## 録音が終わったら

録音した音声を区切って校正し、「リアルタイム版」と「校正版」の両方を保存します。一文をタップすると、その箇所から音声を再生できます。版を切り替えても再生位置は変わりません。

| ホームと最近の記録 | 校正版と音声の再生 |
| :---: | :---: |
| [![ホーム](docs/assets/ja/home.png)](docs/assets/ja/home.png) | [![校正版](docs/assets/ja/reader.png)](docs/assets/ja/reader.png) |

字幕を長押しすると複数の箇所を選び、原文、訳文、または両方をコピーできます。「⋮ → 書き出す」から音声は M4A、テキストは TXT、Markdown、PDF、SRT で保存できます。「⋮ → 要約」で確認したときだけ要約を生成します。

## データの保存先と料金

音声、原文、訳文は端末内に保存します。文字起こし、校正、翻訳には、必要な音声またはテキストを端末から直接 Model Studio に送信します。要約では選択した版の原文と段落番号を送ります。API キーは Android Keystore で保護された鍵を使って端末上で暗号化します。

接続テストや繰り返しの校正にも料金が発生する場合があります。長時間の録音前にアカウントの利用枠と料金設定を確認してください。WAV 音声の保存には **1 時間あたり約 115 MB** が必要です。[モデルと通信量の詳細](docs/models.md)もご覧ください。

## ソースからビルド

Android Studio でリポジトリのルートを開き、JDK 17 または 21、Android SDK 35、Build Tools 35.0.0 を用意します。ビルドと単体テストに API キーは不要です。

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
./gradlew installDebug  # 開発用端末を接続して実行
```

デバッグ版は `app/build/outputs/apk/debug/app-debug.apk` に出力されます。Kotlin、Jetpack Compose、Room、WorkManager を使用しています。構成とテストの詳細は[開発ガイド](CONTRIBUTING.md)をご覧ください。

## ライセンス

Kotoba は [MIT ライセンス](LICENSE) で公開しています。同梱の [Noto Serif JP](app/src/main/assets/OFL-NotoSerifJP.txt) と [Haze](app/src/main/assets/Haze-LICENSE.txt) には、それぞれのライセンスが適用されます。
