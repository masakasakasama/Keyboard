// Mozc を実機（Android の JNI）と同じ SessionHandler 経由で呼ぶための薄い橋渡し。
// 変換・予測・学習はすべて Mozc 本体が行う。ここでは候補の並べ替えも採点もしない。
#ifndef KBD_BRIDGE_H_
#define KBD_BRIDGE_H_
#include <memory>
#include <string>

namespace mozc {
class SessionHandler;
}
namespace kbd {

class Bridge {
 public:
  Bridge(const std::string& data_file, const std::string& profile_dir);
  ~Bridge();
  // タブ区切りのコマンドを1つ実行し、JSON を1行返す。README.md を参照。
  std::string Eval(const std::string& line);

 private:
  struct Impl;
  std::unique_ptr<Impl> impl_;
};

}  // namespace kbd
#endif
