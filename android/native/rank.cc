#include "kbd/rank.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <numeric>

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

bool Ranker::Load(const std::string& path) {
  FILE* f = fopen(path.c_str(), "rb");
  if (!f) return false;
  uint32_t h[3];
  bool ok = fread(h, 4, 3, f) == 3 && h[0] == 0x314B4E52 && h[1] <= 24 && h[2] < 50000000;
  if (ok) {
    bits_ = h[1]; start_.resize((1u << bits_) + 1); tag_.resize(h[2]); val_.resize((h[2] + 1) / 2);
    std::vector<uint8_t> n(1u << bits_);
    ok = fread(n.data(), 1, n.size(), f) == n.size() && fread(tag_.data(), 2, tag_.size(), f) == tag_.size() && fread(val_.data(), 1, val_.size(), f) == val_.size();
    uint32_t s = 0;
    for (size_t i = 0; i < n.size(); ++i) { start_[i] = s; s += n[i]; }
    start_.back() = s; ok = ok && s == h[2];
  }
  fclose(f);
  if (!ok) tag_.clear();
  return ok;
}

int Ranker::Get(uint64_t key) const {
  const uint32_t b = key >> (64 - bits_); const uint16_t t = key & 0xFFFF;
  for (uint32_t i = start_[b]; i < start_[b + 1]; ++i) if (tag_[i] == t) return val_[i / 2] >> (i % 2 * 4) & 15;
  return -1;
}

std::vector<Ranker::Row> Ranker::Features(const std::string& before, const std::string& typed, const std::vector<std::string>& cands) const {
  std::vector<Row> out;
  // 直前の文章の、末尾 1〜10 字
  std::string_view b(before); b = b.substr(b.find_last_of('\n') == std::string_view::npos ? 0 : b.find_last_of('\n') + 1);
  const auto bc = Cuts(b);
  struct P { uint64_t h; int n; };
  std::vector<P> pre;
  for (int n = 1; n <= 10 && n < static_cast<int>(bc.size()); ++n) pre.push_back({Mix(Mix(0xcbf29ce484222325ULL, b.substr(bc[bc.size() - 1 - n])), "\t"), n});
  const uint64_t none = Mix(0xcbf29ce484222325ULL, "\t");
  for (size_t i = 0; i < cands.size(); ++i) {
    const std::string& x = cands[i]; const auto xc = Cuts(x); const int len = xc.size() - 1;
    float best = 0; bool any = false; float uni = 0;
    for (int m = std::min(len, 8); m > 0; --m) {
      const int v = Get(Finish(Mix(none, std::string_view(x).substr(0, xc[m]))));
      if (v >= 0) { uni = std::max(0.f, (v + 7) - 3.f * (len - m)); break; }
    }
    for (const auto& p : pre) for (int m = std::min(len, 8); m > 0; --m) {
      const int v = Get(Finish(Mix(p.h, std::string_view(x).substr(0, xc[m]))));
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
