#!/bin/bash
# 翻訳エンジン（foxlet-translate）と、翻訳モデル（Mozilla）を取ってきて、番号を確かめる
set -euo pipefail
cd "$(dirname "$0")"; mkdir -p libs src/main/assets raw
curl -fsSL --retry 4 https://github.com/yinvoke/foxlet-translate/releases/download/v0.5.0/foxlet-v0.5.0.aar -o libs/foxlet-v0.5.0.aar
echo "5dbb384907d69c2aba129fd15dba30dda94ede0fa556dc6a167d041ee479ec0e  libs/foxlet-v0.5.0.aar" | sha256sum -c
B=https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/models
E=en-ja/llmaat_finetune10M_qe8_f2_ApiGGQIwTKuF9i_k3n9Q2Q/exported; J=ja-en/cjk_retrain_base-memory_NLRJLD_pQFyrvgKtbie2nA/exported
get() {
  local n; n=$(basename "$1"); [ -f "src/main/assets/$n.xz" ] && return
  curl -fsSL --retry 4 "$B/$1.gz" | gunzip > "raw/$n"
  grep -oP "\"$(printf %s "$n" | sed 's/\./\\./g')\" to \"\K[0-9a-f]{64}" src/main/kotlin/app/mozckbd/translate/TranslateService.kt | sed "s|$|  raw/$n|" > "raw/$n.sum"
  [ -s "raw/$n.sum" ]; sha256sum -c "raw/$n.sum"; xz --lzma2=preset=9,dict=4MiB -kc "raw/$n" > "raw/$n.xz"; mv "raw/$n.xz" src/main/assets/
}
p=()
for f in $E/model.enja.intgemm.alphas.bin $E/lex.50.50.enja.s2t.bin $E/srcvocab.enja.spm $E/trgvocab.enja.spm $J/model.jaen.intgemm.alphas.bin $J/lex.50.50.jaen.s2t.bin $J/vocab.jaen.spm; do get $f & p+=($!); done
for x in "${p[@]}"; do wait "$x"; done
ls -la src/main/assets
