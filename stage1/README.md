# 第1段階: 変換精度の測定

日本語は測定済み。英語（english/）は `en_eval.cc` で測定済み（最終評価 320文、`results/en_final.txt`。指のばらつきは計算で作った模擬）。第2段階（Android）は `../android/`。

- `mozc/` Mozc の橋渡し。`mozc/src/kbd/` に置き `bz build //kbd:mozc_kbd`。ブラウザ版は `build_wasm.py` と `kbd_wasm.cc`（`bz` 等のパスはこの環境のもの）
- `old_engine/` 前回版を無改造で PC 上で動かす（`build.sh`）
- `data/` 問題文（`*_dev` 調整用、`*_final` 最終評価用）。`build_*_public.py` で公開データから作成
- `eval/` `eval_ja.py final` / `eval_ja_learn.py` / `eval_ja_pred.py` / `eval_ja_dakuten.py`
- `results/` 測定結果。`report/build_report.py` で1枚の HTML にする（約21MB のため git には入れない）

## 予測変換の改良（results/v2/）
- `phrases/build_phrases.py` 日本語ウェブコーパス2010 から言い回し辞書を作る。採用したのは頻度8000以上（`phrases/phrases.txt.gz`）
- `mozc/prediction.patch` 辞書の組み込みと、予測の設定値（減点の強さ・続きの候補の件数）。`dictionary_phrases.txt` という名前で `data/dictionary_oss/` に置いてビルドする
- `eval/tune_pred.py` 調整用の文だけで設定を比べる。最終評価は `KBD_BIN` `KBD_DATA` `KBD_RESULTS` を指定して各 `eval_ja*.py` を実行
- `phrases/build_next.py` 確定後の「次の語」の表（`phrases/next.def.gz`）。Mozc の `data/zero_query/zero_query.def` の末尾に足す。測定は `eval/eval_ja_next.py`
