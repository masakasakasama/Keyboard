// 候補の並べ替え。直前の文章の後に来やすい言葉ほど上に出す。
// 表は、変換の計算と同じもの（converter/word_lm.h）を使う。
#ifndef KBD_RANK_H_
#define KBD_RANK_H_
#include <array>
#include <cstdint>
#include <string>
#include <string_view>
#include <vector>

namespace kbd {

class Ranker {
 public:
  static constexpr int kFeatures = 9;
  using Row = std::array<float, kFeatures>;
  bool ready() const;
  // 候補ごとの手がかり。typed は打った読み
  std::vector<Row> Features(const std::string& before, const std::string& typed, const std::vector<std::string>& cands) const;
  // 並べ替えた後の番号の列
  std::vector<int> Order(const std::string& before, const std::string& typed, const std::vector<std::string>& cands) const;

};

}  // namespace kbd
#endif
