# 使ったデータ・ソフトのライセンス（確認日 2026-12-29）

| 名前 | 用途 | ライセンス |
|---|---|---|
| google/mozc 83e3c2bc7dd9 | 変換エンジン・辞書 | BSD 3条項。辞書は IPAdic・沖縄辞書など（src/data/dictionary_oss/README.txt） |
| AJIMEE-Bench | 日本語の最終評価 200問 | CC BY-SA 3.0 |
| jsut-label（JSUT basic5000） | 日本語の調整 1,100問・最終評価 200問 | CC BY-SA 3.0 / 4.0、CC BY 2.0 |
| 日本語ウェブコーパス2010 形態素N-gram（頻度1000以上） | 予測用の言い回し・次の語・候補の並べ替えの表 | 公式ページに「利用条件: 特にありません．二次配布も自由です．」と記載（https://www.s-yata.jp/corpus/nwc2010/ngrams/ の本文で 2026-12-29 に確認） |
| 日本語版ウィキペディア 2026-12-01（見出し・読み・転送） | 最近の言葉の辞書（`phrases/wiki.txt.gz`、CC BY-SA 4.0 で提供） | CC BY-SA 4.0 |
| 同（全文データの書き出しにある、地名かどうかと元のつづり） | 地名の辞書と、英語の単語データに足した外国の名前 | CC BY-SA 4.0 |
| unicode-emoji-json 0.9.0 | 絵文字の一覧（`assets/emoji.tsv`） | MIT（元は Unicode のデータ） |
| Wikimedia 閲覧数（2026年の36時間分） | 上の言葉の選び方と出やすさ | CC0 |
| 同 N-gram（頻度100以上） | 言葉どうしの結びつきの一覧（`phrases/colloc.txt.xz`）と、つながりの表（`assets/word.kp`）、漢字どうしの相性の表（`assets/stem.kp`） | 同上（同じ配布元・同じ利用条件） |
| UD Japanese-GSD | 変換の比較用の問題を作るためだけに使用（アプリには入れない） | CC BY-SA 4.0（同梱の LICENSE.txt で確認） |
| UniDic（unidic-lite） | 読みの作成・表記ゆれの判定 | BSD / LGPL / GPL から選択 |
| Zinna-IME 3ae2cb2 | 比較用の修正（mozc/left-context-from-zinna.patch） | LICENSE は Unlicense または MIT-0、README/NOTICE は Apache 2.0 と記載が食い違う |
| UD English-EWT | 英語: train は学習、dev/test は評価 | CC BY-SA 4.0 |
| WikiText-103 | 英語の学習 | CC BY-SA 3.0 |
| Taskmaster 1–4 | 英語の学習。アプリでは英語のキーの当たり判定の表（集計値）に使用 | CC BY 4.0 |
| Schema-Guided Dialogue | 英語の学習 | CC BY-SA 4.0 |
| wordfreq | 英語の語の頻度 | データ CC BY-SA 4.0、コード Apache 2.0 |
| ejdict-hand | 英和辞書（`assets/dict.tsv.xz`） | CC0（同梱の LICENSE で確認） |
| JMdict（jmdict-simplified 3.6.2 の common） | 和英辞書（同上。和英の部分は CC BY-SA 4.0 で提供） | CC BY-SA 4.0（EDRDG の条件で出典を表示） |
| Unicode CLDR 49（cldr-annotations-full） | 英語の言葉と絵文字の表 | Unicode License v3 |
| 英語版 Wikiquote 2026-12-01（ドラマや映画のせりふの行） | 英語の会話のつながり（集計値だけを `en.lm` に使用） | CC BY-SA 4.0 |
| 英語版 Wikipedia 2026-12-01 の質問コーナー（Wikipedia:Reference desk の過去ログの一部、約2,400万語） | 英語のつながり（集計値だけを `en.lm` に使用） | CC BY-SA 4.0 |
| Tatoeba の英文（manythings.org/anki の配布物 2018-05・2019-04） | 同上 | CC BY 2.0 |

使わなかったもの: Topical-Chat（利用した時点で契約 CDLA-Sharing 1.0 への同意とみなされるため、使わず削除した）

ドイツ語（`android/app/src/main/assets/de.kp`・`german.tsv`。集計値だけを使用。CC BY-SA 4.0 で提供し、アプリのライセンス画面にも記載）:

| データ | 用途 | ライセンス |
|---|---|---|
| ドイツ語版 Wikipedia 2026-12-01 の質問コーナー（Auskunft・Café・Fragen zur Wikipedia・Suchhilfe の過去ログ）と記事の一部 | 語・大文字の形・つながり、会話の調整用と最終評価用（ページごとに分けた） | CC BY-SA 4.0 |
| ドイツ語版 Wikiquote 2026-12-01 | つながり | CC BY-SA 4.0 |
| UD German-GSD | train はつながり、dev は調整用に取り置き、test は最終評価用 | CC BY-SA 4.0 |
| wordfreq（ドイツ語 large） | 語の頻度 | データ CC BY-SA 4.0 |

英語の単語データ `android/app/src/main/assets/en.kp` は、上の英語のデータを集計・加工したもの。CC BY-SA 4.0 で提供する（アプリのライセンス画面にも記載）。
- よくあるつづり間違いの一覧: codespell `dictionary.txt`（英語版 Wikipedia 由来、CC BY-SA 3.0）。英語の測定だけに使い、アプリにもリポジトリにも含めない。
- キーの並びの確認: azooKey（MIT）。配置データを見ただけで、コードは使っていない。

## 翻訳の追加アプリ（android/translate）

| 物 | ライセンス | 確かめた所 |
|---|---|---|
| Foxlet Translate v0.5.0 | MIT（中の Bergamot translator は MPL-2.0 ほか） | 配布物の LICENSE・NOTICE |
| Mozilla の翻訳モデル（ja→en、en→ja） | MPL-2.0 | mozilla/firefox-translations-models の LICENSE、foxlet の NOTICE |

使わなかったもの: Topical-Chat（CDLA-Sharing 1.0）。使うことが契約への同意になると書かれているので、集計にも測定にも使っていない。

砕けた話し言葉の規則と一覧（`stage1/phrases/casual.py`）と、その問題集（`stage1/eval/casual.tsv`）は自作。外の文章は使っていない。
