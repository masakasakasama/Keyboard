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

## ウェブの言葉の結びつき（後から追加）

「日本語を打つ」「本を売る」のような結びつきを日本語ウェブコーパス2010（100回以上）から約248万件作り、Mozc の collocation の仕組みに渡した（`phrases/build_colloc.py`）。
`eval/eval_big.py`・`results/ja_web.json`。mozc＝元の Mozc、now＝その前の版、web＝追加後。途中の予測は変わらず、打ち終わった後の変換が良くなった。
カタカナ語から英語のつづりを出す辞書は `phrases/build_loan.py`（UniDic と wordfreq、よく使う語の優先は自作の `loan_prefer.txt`）。

## 打ち間違いの推測と最近の言葉（0.1.29）

- `typo/build_kana_lm.py` かなの並びの自然さの表を作る（日本語ウェブコーパス2010・1000回以上＋辞書の読み。約297万行、`T=1500`）
- `android/native/kana_fix.cc` 隣のキー・フリックの向き・1字の抜け・重なり・入れ替わりを考えて直し案を出し、Mozc の打ち間違い用の差し込み口に渡す。変換と費用の比較は Mozc が行う
- `typo/eval_typo.py` 作り物の打ち間違い（1問に1か所）での評価。最終416問: 正解が1番目 0.5→22.6%、3番目まで 0.7→53.1%。正しい入力の1番目が悪くなった問題は0
- `typo/eval_harm.py` 辞書にない珍しい語500語を正しく打って1番目が変わる 18語、3番目までから消える 4語。文の途中1,923回で1番目が変わる 15回
- `phrases/wiki_extract.py`, `build_wiki.py`, `brand_words.tsv` 最近の言葉（約10万語）。`eval/eval_new.py` の100問で1番目 74→86、3番目まで 79→91。ただしサービス名などの手書きの一覧（`brand_words.tsv`）には、この100問と重なる言葉があるので、伸びは大きめに出ている
- 実際の本人の打ち間違いでの測定、実機での速さ: 未測定

## 数字・地名・記号・押しやすさ（0.1.30）
- `phrases/build_numbers.py`: 時刻・人数・金額・日付などの読みを規則で作り、出やすさをウェブN-gramの回数で決める（さんじ→3時、じゅっぷんご→10分後）。
- `phrases/wiki_places.py` → `build_wiki.py` の5つ目の引数: 地名と元のつづり（どっせんはいむ→ドッセンハイム／Dossenheim）。`english/add_words.py` で英語の単語データにも約6.1万語を足す。
- 打ち間違いの推測: 抜けた字を全部のかなで試す、ローマ字の打ち間違いにも対応。ふだんの言い回し148問（1か所だけ間違える、3番目までに正解）: 隣84・向き78・゛小88・2回86・入替78・抜け44%（`typo/eval_daily.py`）。
- 最終評価560問は 69.5→69.5%、GSD 698問は 76.6→76.5%（悪化1問「さんじかん」→3時間）、途中予測900問は 36.7%で同じ。英語は正しい語を壊した割合が 0.40→0.44%、ほかは同じ。
- 次に来やすいキーを押しやすくする強さの試算（`eval/sim_touch.py`、模擬の指。ふつうに速く打ったときの押し間違い）: かな なし15.1・小14.0・中13.1・大12.1%、英語 なし12.9・小10.9・中9.3・大7.7%。本物の指では未測定。
- `phrases/build_wrong.py`（言い回しの一斉点検）は、文の切れ端が多く混ざるため、結果はまだ辞書に入れていない。

## 0.1.32
確定の取り消し（かなに戻し、学習も取り消す）、空白キーの滑らせでのカーソル移動、打っている途中の候補に絵文字、かなの左下に絵文字キー（設定は候補欄の右端へ）。打っている途中のカーソル位置は、書き込む前に調べた位置から決める（書き込み中に古い位置を返す入力欄でずれていた）。

## 0.1.33
英語: ' の付く形（I'm・don't・you're など）を途中まで打ったところから候補に出す。空白なしで続けて打っても分ける（implanning→I'm planning）。アプリが入力の補助を断っている欄でも ' と I だけは直す。' のキーを英語の下の段に置く。最後に使った言語で始める。

## 0.1.34
キーの並びを iPhone に合わせる（かな: 左列 → ↺ ABC 絵文字、右列 ⌫ 空白 改行2段。☆123 は電卓の並びでフリックに記号。英語: 123 絵文字 あ space return。記号: 123 / #+= の2枚）。並びは iPhone 用の公開キーボード azooKey（MIT）の配置データと照らして確かめた。コードは使っていない。
