// かなの打ち間違いの「直し案」を出す。Mozc の SupplementalModelInterface（公開版では中身が空）に差し込む。
// 変換そのもの・候補の費用の計算・並べ替えは Mozc が行う。
#ifndef KBD_KANA_FIX_H_
#define KBD_KANA_FIX_H_
#include <cstdint>
#include <optional>
#include <string>
#include <vector>

#include "engine/supplemental_model_interface.h"

namespace kbd {

class KanaFix : public mozc::engine::SupplementalModelInterface {
 public:
  struct Params {
    float scale = 0.8f;     // 間違いの起きにくさを費用に直すときの倍率
    float gate = 2.0f;      // 元の読みより、これだけ自然なときだけ案を出す
    float side = 4.0f, diag = 6.5f, flick = 5.0f, mod = 3.5f, twice = 5.0f, drop = 9.0f, miss = 8.0f, swap = 8.0f;
    int out = 3;
  };
  struct Hyp { std::string s; float lm, ch; };

  bool LoadTable(const std::string& path);
  std::vector<Hyp> Fix(const std::string& typed, float* identity) const;
  bool IsAvailable() const override { return on && !rows_.empty(); }
  std::optional<std::vector<mozc::composer::TypeCorrectedQuery>> CorrectComposition(const mozc::ConversionRequest& request) const override;

  void Tune() { BuildAlts(); }

  bool on = true;
  Params p;

 private:
  struct Alt { uint8_t c; float cost; };
  void BuildAlts();
  float Cost(uint64_t ctx, int n, uint8_t c) const;
  const uint64_t* Find(uint64_t key) const;
  std::vector<uint64_t> rows_;
  std::vector<Alt> alts_[128];
};

}  // namespace kbd
#endif
