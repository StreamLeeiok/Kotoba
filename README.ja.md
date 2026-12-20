<p align="center">
  <a href="README.md">English</a> · <a href="README.zh-CN.md">简体中文</a> · <strong>日本語</strong>
</p>

![Kotoba · 言笺](docs/assets/banner.png)

# Android タブレットで読む二言語字幕

Kotoba は、マイクで拾った音声をその場で文字に起こし、原文と訳文を並べて表示します。講義や会議のあとで気になる一文をタップすると、その箇所から音声を聞き直せます。

**[先行公開版 v0.1.22 をダウンロード](https://github.com/StreamLeeiok/Kotoba/releases/tag/v0.1.22)** · [ソースからビルド](#ソースからビルド) · [MIT ライセンス](LICENSE) · [ビルドとテスト](https://github.com/StreamLeeiok/Kotoba/actions/workflows/android.yml)

![和紙工房の見学記録。日本語の原文、中国語訳、再生位置を表示](docs/assets/ja/reader.png)

| ホーム画面 | リアルタイム字幕 |
| :---: | :---: |
| [![最近の記録](docs/assets/ja/home.png)](docs/assets/ja/home.png) | [![日本語の文字起こしと中国語訳](docs/assets/ja/live.png)](docs/assets/ja/live.png) |

*画面には架空の工房見学の例を使用しています。横幅に余裕があるときは左右に、分割画面などで幅が狭いときは原文の下に訳文を表示します。*

## はじめて録音する

1. マイクを搭載した Android 8.0 以上の端末を用意します。主な動作確認端末は Xiaomi Pad 5 です。[リリースページ](https://github.com/StreamLeeiok/Kotoba/releases/tag/v0.1.22)の Assets から APK をインストールします。ホーム画面でのアプリ名は「言笺」です。
2. 初回起動時は簡体字中国語で表示されます。「设置 → 界面语言 → 日本語」で切り替えます。ホームの「API キーを設定」から、ご自身の [Alibaba Cloud Model Studio](https://modelstudio.console.alibabacloud.com/) のキーを入力してください。対象はシンガポールの International 環境です。共通エンドポイントを使う場合、ワークスペース ID は空欄にします。
3. 「接続テスト」を実行し、設定を保存します。テストで確認できるのは高速翻訳モデルのみです。[音声認識や校正に使うモデル](docs/models.md)の利用権限も確認してください。
4. 「新規録音」の下にある言語の組み合わせをタップします。初期設定は日本語から中国語（簡体字）への翻訳です。音声の言語は自動検出か最大 4 言語、翻訳先は 1 言語を選べます。次回も同じ設定が使われます。
5. 録音とクラウドへの送信について参加者の同意を得てから「録音を開始」をタップし、マイクの使用を許可します。録音を終えると保存先を選べます。

> **開発用の APK をお使いの方へ**
>
> 署名が異なる APK は上書きできません。アンインストールすると端末内の記録が消えるため、必要な音声とテキストを先に書き出してください。

## 字幕が更新される仕組み

- **発話中**は、原文が変わっても、新しい訳文が届くまで今の訳文を表示します。
- **10 秒ごと**に直近最大 45 秒の音声を参照し、直近 30 秒の字幕だけを修正します。変更した語句を短時間強調し、訳文も更新します。
- **録音終了後**は、音声を区切って全体を校正します。「校正版」と「リアルタイム版」を切り替えても再生位置は変わりません。録音中に通信が途切れても端末への録音は続き、再接続後に字幕の抜けを補います。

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
