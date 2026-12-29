# 第1段階: 変換精度の測定

日本語は測定済み。英語（english/）は途中版で未測定。第2段階（Android）は未着手。

- `mozc/` Mozc の橋渡し。`mozc/src/kbd/` に置き `bz build //kbd:mozc_kbd`。ブラウザ版は `build_wasm.py` と `kbd_wasm.cc`（`bz` 等のパスはこの環境のもの）
- `old_engine/` 前回版を無改造で PC 上で動かす（`build.sh`）
- `data/` 問題文（`*_dev` 調整用、`*_final` 最終評価用）。`build_*_public.py` で公開データから作成
- `eval/` `eval_ja.py final` / `eval_ja_learn.py` / `eval_ja_pred.py` / `eval_ja_dakuten.py`
- `results/` 測定結果。`report/build_report.py` で1枚の HTML にする（約21MB のため git には入れない）
