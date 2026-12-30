// Kotlin から Mozc を呼ぶ入口。文字列は UTF-8 のバイト列で受け渡す。
#include <jni.h>

#include <memory>
#include <string>
#include <utility>

#include "kbd/en_engine.h"
#include "kbd/kbd_bridge.h"

namespace {
std::unique_ptr<kbd::Bridge> g_bridge;
std::unique_ptr<en::Engine> g_en, g_de;   // 英語とドイツ語（データの6バイト目が G）
std::string FromBytes(JNIEnv* env, jbyteArray a) {
  std::string s(env->GetArrayLength(a), '\0');
  env->GetByteArrayRegion(a, 0, s.size(), reinterpret_cast<jbyte*>(s.data()));
  return s;
}
}  // namespace

extern "C" {
JNIEXPORT jboolean JNICALL Java_app_mozckbd_English_nativeInit(JNIEnv* env, jclass, jbyteArray lm) {
  auto e = std::make_unique<en::Engine>();
  const std::string data = FromBytes(env, lm);
  if (!e->LoadBytes(data)) return false;
  (data[5] == 'G' ? g_de : g_en) = std::move(e);
  return true;
}
JNIEXPORT jbyteArray JNICALL Java_app_mozckbd_English_nativeEval(JNIEnv* env, jclass, jbyteArray line, jboolean de) {
  const std::string r = (de ? g_de : g_en)->Eval(FromBytes(env, line));
  jbyteArray out = env->NewByteArray(r.size());
  env->SetByteArrayRegion(out, 0, r.size(), reinterpret_cast<const jbyte*>(r.data()));
  return out;
}
JNIEXPORT void JNICALL Java_app_mozckbd_Mozc_nativeInit(
    JNIEnv* env, jclass, jbyteArray data, jbyteArray profile) {
  g_bridge = std::make_unique<kbd::Bridge>(FromBytes(env, data),
                                           FromBytes(env, profile));
}
JNIEXPORT jbyteArray JNICALL Java_app_mozckbd_Mozc_nativeEval(JNIEnv* env, jclass,
                                                          jbyteArray line) {
  const std::string r = g_bridge->Eval(FromBytes(env, line));
  jbyteArray out = env->NewByteArray(r.size());
  env->SetByteArrayRegion(out, 0, r.size(),
                          reinterpret_cast<const jbyte*>(r.data()));
  return out;
}
}
