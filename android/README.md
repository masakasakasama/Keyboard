# 指キーボード（Android）

変換は google/mozc（修正は `native/mozc.patch`）。通信の権限は無い。対象は Android 12 以上（arm64 / x86_64）。

- `native/` … Mozc を Android 用に組み立てる（`build.sh`）。Kotlin との橋渡しは `kbd_bridge.cc` `kbd_jni.cc`
- `app/` … アプリ本体。当たり判定は `TouchModel.kt`、入力の流れは `Composer.kt`
- `tools/build_keymap.py` … 直前2回のキーから次のキーを予想する表（かな・ローマ字・英語）を作る
- `test/Scenario.kt` … パソコン上で本物の Mozc につないで試す。`app/src/test/` … 画面とタッチの試験
- 組み立ては GitHub Actions（`.github/workflows/android-native.yml`）。APK は下書きのリリースに置く

英語の補完・自動修正・次の語は `../stage1/english/en_engine.cc`、入力の流れは `English.kt`。単語データ `en.lm` は `../stage1/english/build_lm.py` で作る。

実機での速さ・電池・指のずれは未測定。
署名の鍵 `app/debug.keystore` は公開されている試作用。一般公開するときは作り直す。

## 更新
- `updater/` … 更新用の別アプリ。通信するのはこれだけ。配布欄 `yubi` の `version.txt` と APK を取り、SHA-256・アプリ名・番号・通信の権限が無いことを確かめてから入れる
- 新しい版を配るときは、コミット文に `[公開]` と書いて push する。試験に全部通った場合だけ配られる
