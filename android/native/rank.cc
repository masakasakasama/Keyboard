#include "kbd/rank.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <numeric>

#include "converter/word_lm.h"

namespace kbd {
namespace {
// 重み。stage1/rank/fit.py で、調整用の文から決めた
constexpr float kWeight[Ranker::kFeatures] = {1.891f, 0.838f, -1.2f, 0.451f, -0.601f, -0.723f, -1.431f, -1.186f, 0.907f};

// 字の切れ目（バイト位置）。末尾も含む
std::vector<int> Cuts(std::string_view s) {
  std::vector<int> v;
  for (size_t i = 0; i < s.size(); ++i) if ((s[i] & 0xC0) != 0x80) v.push_back(i);
  v.push_back(s.size());
  return v;
}
uint32_t Code(std::string_view s, int at) {
  const unsigned char c = s[at];
  if (c < 0x80) return c;
  if (c < 0xE0) return (c & 31) << 6 | (s[at + 1] & 63);
  if (c < 0xF0) return (c & 15) << 12 | (s[at + 1] & 63) << 6 | (s[at + 2] & 63);
  return 0x1F000;
}
}  // namespace

bool Ranker::ready() const { return mozc::wlm::g.table.ready(); }

namespace {
using mozc::wlm::Key; using mozc::wlm::Mix; using mozc::wlm::Table; using mozc::wlm::kSeed; using mozc::wlm::kStep;
// 0〜15。無ければ -1。つながりは自然対数の2倍、出やすさは log(回数)-7
float Pair(uint64_t a, uint64_t b) { const int v = mozc::wlm::Find(a, b); return v == Table::kNone || v < .5f * kStep ? -1 : std::min(15.f, v / kStep * 2); }
float Alone(uint64_t b) { const int v = mozc::wlm::Find(0, b); return v == Table::kNone ? -1 : std::clamp(v / kStep + 7, 0.f, 15.f); }
}  // namespace

std::vector<Ranker::Row> Ranker::Features(const std::string& before, const std::string& typed, const std::vector<std::string>& cands) const {
  std::vector<Row> out;
  // 直前の文章の、末尾 1〜10 字
  std::string_view b(before); b = b.substr(b.find_last_of('\n') == std::string_view::npos ? 0 : b.find_last_of('\n') + 1);
  const auto bc = Cuts(b);
  struct P { uint64_t h; int n; };
  std::vector<P> pre;
  for (int n = 1; n <= 10 && n < static_cast<int>(bc.size()); ++n) pre.push_back({Mix(kSeed, b.substr(bc[bc.size() - 1 - n])), n});
  for (size_t i = 0; i < cands.size(); ++i) {
    const std::string& x = cands[i]; const auto xc = Cuts(x); const int len = xc.size() - 1;
    uint64_t head[9] = {}; for (int m = 1; m <= std::min(len, 8); ++m) head[m] = Mix(kSeed, std::string_view(x).substr(0, xc[m]));
    float best = 0; bool any = false; float uni = 0;
    for (int m = std::min(len, 8); m > 0; --m) {
      const float v = Alone(head[m]);
      if (v >= 0) { uni = std::max(0.f, (v + 7) - 3.f * (len - m)); break; }
    }
    for (const auto& p : pre) for (int m = std::min(len, 8); m > 0; --m) {
      const float v = Pair(p.h, head[m]);
      if (v < 0) continue;
      const float q = v * .5f * (m == len ? 1 : .7f) * (p.n > 1 ? 1 : .7f);
      if (!any || q > best) best = q;
      any = true; break;
    }
    bool kana = true, kata = true, other = true;
    for (int k = 0; k < len; ++k) {
      const uint32_t c = Code(x, xc[k]); const bool h = c >= 0x3041 && c <= 0x3096, t = c >= 0x30A1 && c <= 0x30FA, bar = c == 0x30FC, kj = (c >= 0x4E00 && c <= 0x9FFF) || c == 0x3005;
      kana &= h || bar; kata &= t || bar; other &= !(h || t || bar || kj);
    }
    out.push_back({-std::log(i + 1.f), best, any ? 0.f : 1.f, uni / 10, kana ? 1.f : 0.f, kata ? 1.f : 0.f, other ? 1.f : 0.f, len == 1 ? 1.f : 0.f, x == typed ? 1.f : 0.f});
  }
  return out;
}

std::vector<int> Ranker::Order(const std::string& before, const std::string& typed, const std::vector<std::string>& cands) const {
  std::vector<int> o(cands.size()); std::iota(o.begin(), o.end(), 0);
  if (!ready()) return o;
  const auto f = Features(before, typed, cands); std::vector<float> s(cands.size(), 0);
  for (size_t i = 0; i < s.size(); ++i) for (int k = 0; k < kFeatures; ++k) s[i] += kWeight[k] * f[i][k];
  std::stable_sort(o.begin(), o.end(), [&](int a, int b) { return s[a] > s[b]; });
  return o;
}

}  // namespace kbd
