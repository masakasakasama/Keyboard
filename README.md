# Fude（Android 用の日本語・英語・ドイツ語キーボード）

開発しているのは **`claude/mozc-keyboard-android`** ブランチです。`main` にはコードがありません。`claude/android-keyboard-app-tHMVN` は前回の版で、使いません。

## アプリは2つある

| アプリ | 名前（ID） | 役割 | 通信 |
|---|---|---|---|
| Fude | `app.mozckbd` | キーボード本体 | しない（通信の権限を持たせない） |
| 更新アプリ | `app.mozckbd.updater` | 本体の新しい版を取ってきて入れる | する（配布欄を見るだけ） |

## 新しい版を利用者に届ける方法

**APK を手で渡す必要はありません。** 更新アプリが、GitHub のリリース [`yubi`](https://github.com/masakasakasama/Keyboard/releases/tag/yubi)（配布欄）を見て更新します。

1. `claude/mozc-keyboard-android` に、**コミット文に `[公開]` を入れて** push する
2. GitHub Actions（`.github/workflows/android-native.yml`）が組み立てと試験をする
3. 全部通ったときだけ、`yubi` の APK と `version.txt` が自動で入れ替わる
4. 利用者は、更新アプリで「今すぐ確認して更新する」を押す。押さなくても、1日1回、Wi-Fi につながっていて端末を使っていないときに更新される

`[公開]` が無い push では、試験はされますが配られません。

### 間違えやすいところ
- `yubi` は「プレリリース」なので、GitHub の「最新のリリース」（`releases/latest`）には出ない。タグ `yubi` を直接見る
- 今配っている版は [`version.txt`](https://github.com/masakasakasama/Keyboard/releases/download/yubi/version.txt) の最初の数字。`41` なら 0.1.41
- 版の番号は、このブランチのコミット数で自動で決まる。手で書き換えない。履歴をまとめてコミット数を減らすと、更新が届かなくなる
- ほかのブランチに push しても、組み立ても配布もされない
- `yubi` の APK や `version.txt` を手で入れ替えない。番号や SHA-256 が合わないと、更新アプリは入れるのを止める
- 署名の鍵 `android/app/debug.keystore` を変えると、今入っているアプリに上書きできなくなる

## 守ること
- 本体に通信の権限を付けない。付いていると更新アプリも入れない
- 変換は google/mozc を使う。変換エンジンを自作しない
- コピーの履歴には、通常の画面でコピーしたと確かめられたもの（`MainSide.kt`）だけを残す。セキュアフォルダのもの、確かめられないものは残さない
- パスワード欄では予測も学習もしない。打った内容を外に送らない
- 数字は測ったものだけを書く。測っていないものは「未測定」と書く

## 詳しい説明
- [`android/README.md`](android/README.md) … アプリの作りと組み立て方
- [`stage1/README.md`](stage1/README.md) … 測定の結果と、版ごとの変更
