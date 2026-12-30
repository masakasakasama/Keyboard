// 候補の並べ替え。直前の文章の後に来やすい言葉ほど上に出す。
// 表（rank.tab）は stage1/rank/build_rank.cc が、ウェブの N-gram の回数から作る。言葉そのものは入れず、印（ハッシュ）だけを持つ。
#ifndef KBD_RANK_H_
#define KBD_RANK_H_
#include <array>
#include <cstdint>
#include <string>
#include <string_view>
#include <vector>

namespace kbd {

inline uint64_t Mix(uint64_t h, std::string_view s) {
  for (unsigned char c : s) h = (h ^ c) * 0x100000001b3ULL;
  return h;
}
inline uint64_t Finish(uint64_t h) {
  h ^= h >> 32; h *= 0xd6e8feb86659fd93ULL; h ^= h >> 32; return h;
}
// 「a の後に b」の印。a が空なら、b そのものの出やすさ
inline uint64_t PairKey(std::string_view a, std::string_view b) {
  return Finish(Mix(Mix(Mix(0xcbf29ce484222325ULL, a), "\t"), b));
}

class Ranker {
 public:
  static constexpr int kFeatures = 9;
  using Row = std::array<float, kFeatures>;
  bool Load(const std::string& path);
  bool ready() const { return !tag_.empty(); }
  // 候補ごとの手がかり。typed は打った読み
  std::vector<Row> Features(const std::string& before, const std::string& typed, const std::vector<std::string>& cands) const;
  // 並べ替えた後の番号の列
  std::vector<int> Order(const std::string& before, const std::string& typed, const std::vector<std::string>& cands) const;

 private:
  int Get(uint64_t key) const;  // 0..15。無ければ -1
  std::vector<uint32_t> start_;
  std::vector<uint16_t> tag_;
  std::vector<uint8_t> val_;  // 4ビットずつ
  int bits_ = 0;
};

}  // namespace kbd
#endif
