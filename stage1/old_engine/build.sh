#!/bin/bash
# 前回版ブランチから無改造のソースと辞書を取り出してビルドする
set -e
cd "$(dirname "$0")"; T=${TOOLS:-/opt/tools}; OUT=${OUT:-/home/user/build/old}; mkdir -p $OUT/src $OUT/assets
B=origin/claude/android-keyboard-app-tHMVN; A=app/src/main; P=$A/kotlin/com/msakasaka/keyboard
for f in engine/Dictionary engine/JapaneseInputEngine engine/FlickCharTable util/EnglishText; do git show $B:$P/$f.kt > $OUT/src/$(basename $f).kt; done
for f in connection.bin english_dictionary.txt japanese_dictionary.txt; do git show $B:$A/assets/$f > $OUT/assets/$f; done
$T/kotlinc/bin/kotlinc -nowarn -cp $T/kotlinx-coroutines-core-jvm-1.10.2.jar:$T/kotlinx-coroutines-test-jvm-1.10.2.jar $OUT/src/*.kt stubs/*.kt Runner.kt -include-runtime -d $OUT/old.jar
