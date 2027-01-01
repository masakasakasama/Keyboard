#!/bin/bash
# Mozc を取得して修正を当て、Android 用のエンジンと辞書を作る。
#   android/native/build.sh <作業フォルダ>
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; ROOT="$HERE/../.."; W="${1:-$ROOT/android/build-mozc}"
COMMIT=$(cat "$HERE/MOZC_COMMIT")
if [ ! -d "$W/.git" ]; then
  git init -q "$W"; git -C "$W" fetch -q --depth 1 https://github.com/google/mozc.git "$COMMIT"; git -C "$W" checkout -q FETCH_HEAD
  git -C "$W" apply "$HERE/mozc.patch"
fi
cd "$W/src"
cp "$HERE/forget_word.h" converter/   # 「この言葉の記憶を消す」ときの探し方
cp "$HERE/word_lm.h" converter/   # 言葉のつながりを変換の計算に足す部分
gzip -dc "$ROOT/stage1/phrases/phrases.txt.gz" "$ROOT/stage1/phrases/loan.txt.gz" "$ROOT/stage1/phrases/numbers.txt.gz" "$ROOT/stage1/phrases/wiki.txt.gz" > data/dictionary_oss/dictionary_phrases.txt
# 砕けた話し言葉。つながりの表と辞書を書き換え、足りない言い方を足す
for f in connection_single_column 0 1 2 3 4 5 6 7 8 9; do case $f in ?) f=dictionary0$f;; esac; git show "HEAD:src/data/dictionary_oss/$f.txt" > "data/dictionary_oss/$f.txt"; done
python3 "$ROOT/stage1/phrases/casual.py" data/dictionary_oss >> data/dictionary_oss/dictionary_phrases.txt
git show HEAD:src/data/zero_query/zero_query.def > data/zero_query/zero_query.def
gzip -dc "$ROOT/stage1/phrases/next.def.gz" >> data/zero_query/zero_query.def
{ git show HEAD:src/data/dictionary_oss/collocation.txt; xz -dc "$ROOT/stage1/phrases/colloc.txt.xz"; } > data/dictionary_oss/collocation.txt
mkdir -p kbd; cp "$HERE"/kbd_*.cc "$HERE"/kbd_bridge.h "$HERE"/kana_fix.* "$HERE"/rank.* "$HERE"/BUILD.bazel "$HERE"/exports.lds "$ROOT"/stage1/english/en_engine.* "$ROOT"/stage1/english/pack.{cc,h} kbd/
if [ "${2:-}" = host ]; then  # パソコン上の試験用
  mkdir -p kbd/jdk "$ROOT/android/build-host"; cp "$JAVA_HOME"/include/jni.h "$JAVA_HOME"/include/linux/jni_md.h kbd/jdk/
  sed -i 's|srcs = \["kbd_jni.cc"\],|srcs = ["kbd_jni.cc"] + glob(["jdk/*.h"]),|' kbd/BUILD.bazel
  bazelisk build //kbd:kbdmozc --copt=-Ikbd/jdk --config oss_linux --config release_build --check_visibility=false --curses=no --show_progress_rate_limit=60
  cp -fL bazel-bin/kbd/libkbdmozc.so "$ROOT/android/build-host/"; exit
fi
mkdir -p third_party/ndk; ln -sfn "$ANDROID_NDK_HOME" third_party/ndk/android-ndk-r30
Q="--check_visibility=false --curses=no --show_progress_rate_limit=60"
bazelisk build //kbd:kbdmozc.arm64 --config oss_android --config release_build $Q
A="$ROOT/android/app/src/main"; mkdir -p "$A/assets"
for a in arm64:arm64-v8a; do
  f=$(bazelisk cquery "//kbd:kbdmozc.${a%%:*}" --config oss_android --config release_build --check_visibility=false --output=files | grep '\.so$')
  mkdir -p "$A/jniLibs/${a##*:}"; cp -fL "$f" "$A/jniLibs/${a##*:}/libkbdmozc.so"; chmod u+w "$A/jniLibs/${a##*:}/libkbdmozc.so"
  "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip --strip-unneeded "$A/jniLibs/${a##*:}/libkbdmozc.so"
done
bazelisk build //data_manager/oss:mozc_dataset_for_oss --config oss_linux --config release_build $Q
cp -fL bazel-bin/data_manager/oss/mozc.data "$A/assets/mozc.data"; chmod u+w "$A"/assets/mozc.data "$A"/jniLibs/*/*.so
ls -la "$A"/assets "$A"/jniLibs/*
