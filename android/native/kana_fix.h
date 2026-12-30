// かなの打ち間違いの「直し案」を出す。Mozc の SupplementalModelInterface（公開版では中身が空）に差し込む。
// 変換そのもの・候補の費用の計算・並べ替えは Mozc が行う。
#ifndef KBD_KANA_FIX_H_
#define KBD_KANA_FIX_H_
#include <cstdint>
#include <optional>
#include <string>
#include <utility>
#include <vector>

#include "engine/supplemental_model_interface.h"

namespace kbd {

class KanaFix : public mozc::engine::SupplementalModelInterface {
 public:
  struct Params {
    float scale = 0.8f;     // 間違いの起きにくさを費用に直すときの倍率
    float gate = 2.0f;      // 元の読みより、これだけ自然なときだけ案を出す
    float side = 4.0f, diag = 6.5f, flick = 5.0f, mod = 3.5f, twice = 5.0f, drop = 9.0f, miss = 7.0f, swap = 8.0f;
    int out = 3;
  };
  struct Hyp { std::string s; float lm, ch; };

  bool LoadTable(const std::string& path);
  std::vector<Hyp> Fix(const std::string& typed, float* identity) const;
  // ローマ字用: 英字の段階で作った直し案（かな＋間違いの起きにくさ）から、自然なものを選ぶ
  void SetRoman(std::vector<std::pair<std::string, float>> v) { roman_ = std::move(v); }
  std::vector<Hyp> Pick(const std::string& typed, float* identity) const;
  std::vector<Hyp> Best(const std::string& typed, float* id) const { return roman ? Pick(typed, id) : Fix(typed, id); }
  bool IsAvailable() const override { return on && !off && !!count_; }
  std::optional<std::vector<mozc::composer::TypeCorrectedQuery>> CorrectComposition(const mozc::ConversionRequest& request) const override;

  void Tune() { BuildAlts(); }

  bool on = true;
  bool off = false;  // 強さの設定で、直し案を出さない
  bool roman = false;
  Params p;

 private:
  struct Alt { uint8_t c; float cost; };
  void BuildAlts();
  float Cost(uint64_t ctx, int n, uint8_t c) const;
  const uint64_t* Find(uint64_t key) const;
  float Sum(const std::string& s) const;
  std::vector<std::pair<std::string, float>> roman_;
  static constexpr int kSeen = 14;
  void Use(const uint64_t* p, size_t n);
  std::vector<uint64_t> own_; const uint64_t* rows_ = nullptr; size_t count_ = 0;
  mutable std::vector<std::pair<uint64_t, const uint64_t*>> seen_;   // Find の結果
  std::vector<Alt> alts_[128];
};

}  // namespace kbd
#endif
