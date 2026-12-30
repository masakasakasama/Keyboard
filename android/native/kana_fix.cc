#include "kbd/kana_fix.h"

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#include <map>

namespace kbd {
namespace {
constexpr int kN = 6;
constexpr uint8_t kBar = 90;  // ー

std::vector<uint8_t> Encode(const std::string& s) {
  std::vector<uint8_t> v;
  for (size_t i = 0; i + 2 < s.size(); i += 3) {
    const int u = (s[i] & 15) << 12 | (s[i + 1] & 63) << 6 | (s[i + 2] & 63);
    if ((s[i] & 0xF0) != 0xE0) return {};
    if (u == 0x30FC) v.push_back(kBar);
    else if (u >= 0x3041 && u <= 0x3094) v.push_back(u - 0x3041 + 2);
    else return {};
  }
  return s.size() % 3 ? std::vector<uint8_t>() : v;
}
std::string Decode(const std::vector<uint8_t>& v) {
  std::string s;
  for (uint8_t c : v) {
    const int u = c == kBar ? 0x30FC : c - 2 + 0x3041;
    s += static_cast<char>(0xE0 | u >> 12); s += static_cast<char>(0x80 | (u >> 6 & 63)); s += static_cast<char>(0x80 | (u & 63));
  }
  return s;
}
uint8_t One(const std::string& s) { return Encode(s)[0]; }
}  // namespace

// 書き方は stage1/typo/build_kana_lm.py を参照
bool KanaFix::LoadTable(const std::string& path) {
  // 端末では、取り出すときに並べ終えた形（KROW）にしてある。写さずに直接参照する
  if (const int fd = open(path.c_str(), O_RDONLY); fd >= 0) {
    struct stat st; char h[8] = {}; const bool rows = fstat(fd, &st) == 0 && st.st_size > 16 && read(fd, h, 8) == 8 && !memcmp(h, "KROW", 4);
    void* m = rows ? mmap(nullptr, st.st_size, PROT_READ, MAP_PRIVATE, fd, 0) : MAP_FAILED; close(fd);
    if (rows) { if (m == MAP_FAILED) return false; Use(reinterpret_cast<const uint64_t*>(static_cast<const char*>(m) + 8), (st.st_size - 8) / 8); return true; }   // アプリが終わるまで使う
  }
  FILE* f = fopen(path.c_str(), "rb");
  if (!f) return false;
  std::string d; char buf[1 << 16];
  for (size_t n; (n = fread(buf, 1, sizeof buf, f)) > 0;) d.append(buf, n);
  fclose(f);
  if (d.size() < 4) return false;
  const auto* p = reinterpret_cast<const uint8_t*>(d.data());
  const size_t n = p[0] | p[1] << 8 | p[2] << 16 | static_cast<size_t>(p[3]) << 24;
  if (n * 3 + 4 > d.size()) return false;
  std::vector<uint64_t> r(n);
  size_t at = 4; uint64_t key = 0; const size_t end = d.size() - 2 * n;
  for (size_t i = 0; i < n; ++i) {
    uint64_t x = 0; int sh = 0;
    while (at < end && p[at] & 128) { x |= static_cast<uint64_t>(p[at++] & 127) << sh; sh += 7; }
    if (at >= end) return false;
    x |= static_cast<uint64_t>(p[at++]) << sh; key += x;
    r[i] = key << 16 | static_cast<uint64_t>(p[end + i]) << 8 | p[end + n + i];
  }
  own_ = std::move(r); Use(own_.data(), own_.size());
  return true;
}
void KanaFix::Use(const uint64_t* p, size_t n) { rows_ = p; count_ = n; seen_.assign(size_t{1} << kSeen, {0, nullptr}); BuildAlts(); }

const uint64_t* KanaFix::Find(uint64_t key) const {
  // 1字打つたびに同じ並びを何度も調べるので、結果を取っておく
  auto& s = seen_[key * 0x9E3779B97F4A7C15ull >> (64 - kSeen)];
  if (s.first != key + 1) { const uint64_t* e = rows_ + count_; const uint64_t* it = std::lower_bound(rows_, e, key << 16); s = {key + 1, it != e && (*it >> 16) == key ? it : nullptr}; }
  return s.second;
}

// 直前の字の並び（下位が最後の字）の後に c が来る起きにくさ
float KanaFix::Cost(uint64_t ctx, int n, uint8_t c) const {
  float back = 0;
  for (int m = std::min(n, kN - 1); m >= 0; --m) {
    const uint64_t h = ctx & ((uint64_t{1} << 7 * m) - 1);
    if (const uint64_t* r = Find(h << 7 | c)) return back + (*r >> 8 & 255) / 12.0f;
    if (m > 0) if (const uint64_t* r = Find(h)) back += (static_cast<int>(*r & 255) - 64) / 24.0f;
  }
  return back + 14;
}

void KanaFix::BuildAlts() {
  // 12キーの並び。各キーは [そのまま, 左, 上, 右, 下]
  static const char* const kGrid[4][3][5] = {
      {{"あ", "い", "う", "え", "お"}, {"か", "き", "く", "け", "こ"}, {"さ", "し", "す", "せ", "そ"}},
      {{"た", "ち", "つ", "て", "と"}, {"な", "に", "ぬ", "ね", "の"}, {"は", "ひ", "ふ", "へ", "ほ"}},
      {{"ま", "み", "む", "め", "も"}, {"や", "", "ゆ", "", "よ"}, {"ら", "り", "る", "れ", "ろ"}},
      {{"", "", "", "", ""}, {"わ", "を", "ん", "ー", ""}, {"", "", "", "", ""}}};
  static const char* const kCycle[] = {"かが", "きぎ", "くぐ", "けげ", "こご", "さざ", "しじ", "すず", "せぜ", "そぞ", "ただ", "ちぢ", "つづっ", "てで", "とど", "はばぱ", "ひびぴ", "ふぶぷ", "へべぺ", "ほぼぽ", "あぁ", "いぃ", "うぅ", "えぇ", "おぉ", "やゃ", "ゆゅ", "よょ"};
  struct Pos { int r, c, d; };
  std::map<uint8_t, Pos> at; std::map<uint8_t, std::vector<uint8_t>> cyc; std::map<uint8_t, uint8_t> base;
  for (int r = 0; r < 4; ++r) for (int c = 0; c < 3; ++c) for (int d = 0; d < 5; ++d) if (*kGrid[r][c][d]) at[One(kGrid[r][c][d])] = {r, c, d};
  for (const char* k : kCycle) { const auto v = Encode(k); for (uint8_t x : v) base[x] = v[0]; cyc[v[0]] = v; }
  for (auto& a : alts_) a.clear();
  for (int c = 2; c <= kBar; ++c) {
    const uint8_t b = base.count(c) ? base[c] : c;
    if (!at.count(b)) continue;
    std::map<uint8_t, float> best;
    // b と同じ形（濁点など）を保つ。元の字に゛などが付いていれば、付けた手間のぶん確かなので同じ種類だけを見る
    const auto& cv = cyc.count(b) ? cyc[b] : std::vector<uint8_t>{b};
    const size_t mark = std::find(cv.begin(), cv.end(), c) - cv.begin();
    auto put = [&](uint8_t k, float cost) {
      const auto v = cyc.count(k) ? cyc[k] : std::vector<uint8_t>{k};
      for (size_t i = 0; i < v.size(); ++i) {
        const float x = cost + (i == mark ? 0 : p.mod);
        if (v[i] != c && x < 10 && (!best.count(v[i]) || x < best[v[i]])) best[v[i]] = x;
      }
    };
    put(b, 0);
    const Pos q = at[b];
    for (const auto& [k, o] : at) {
      const int dr = std::abs(o.r - q.r), dc = std::abs(o.c - q.c);
      if (dr + dc == 0 && o.d != q.d) put(k, p.flick + (o.d && q.d ? 1.0f : 0));   // フリックの向き違い
      else if (o.d == q.d && dr + dc == 1) put(k, p.side);                           // 上下左右の隣
      else if (o.d == q.d && dr == 1 && dc == 1) put(k, p.diag);
    }
    for (const auto& [k, x] : best) alts_[c].push_back({k, x});
  }
}

std::vector<KanaFix::Hyp> KanaFix::Fix(const std::string& typed, float* identity) const {
  const std::vector<uint8_t> t = Encode(typed);
  const int n = t.size();
  if (n < 3 || n > 24 || !count_) return {};
  struct St { std::vector<uint8_t> o; uint64_t ctx; float lm, ch; int e; bool ins; };
  std::vector<std::vector<St>> b(n + 3);
  b[0].push_back({{}, 1, 0, 0, 0, false});
  const int maxe = n <= 4 ? 1 : 2;
  auto step = [&](const St& s, uint8_t c, float ch, int e) {
    St r = s; r.lm += Cost(s.ctx, std::min<int>(s.o.size() + 1, kN - 1), c); r.ch += ch; r.e += e; r.ins = false;
    r.ctx = (s.ctx << 7 | c) & ((uint64_t{1} << 7 * (kN - 1)) - 1); r.o.push_back(c); return r;
  };
  float id = 0;
  { St s = b[0][0]; for (uint8_t c : t) s = step(s, c, 0, 0); id = s.lm; }
  for (int i = 0; i <= n; ++i) {
    auto& v = b[i];
    if (i < n && i > 0) {  // 抜けた字を補う
      const size_t m = std::min<size_t>(v.size(), 12);
      std::partial_sort(v.begin(), v.begin() + m, v.end(), [](const St& x, const St& y) { return x.lm + x.ch < y.lm + y.ch; });
      for (size_t j = 0; j < m; ++j) if (v[j].e < maxe && !v[j].ins) {
        const uint64_t ctx = v[j].ctx; const int len = std::min<int>(v[j].o.size() + 1, kN - 1);
        for (uint8_t c = 2; c <= kBar; ++c) {
          if (Cost(ctx, len, c) > 7) continue;  // 続きとしてありえる字だけ
          St r = step(v[j], c, p.miss, 1); r.ins = true; v.push_back(std::move(r));
        }
      }
    }
    std::sort(v.begin(), v.end(), [](const St& x, const St& y) { return x.lm + x.ch < y.lm + y.ch; });
    // 同じ文字列は安い方だけ残す
    std::vector<St> u;
    for (auto& s : v) { if (u.size() >= 40) break; bool dup = false; for (const auto& w : u) if (w.o == s.o) { dup = true; break; } if (!dup) u.push_back(std::move(s)); }
    v.swap(u);
    if (i == n) break;
    for (const St& s : v) {
      b[i + 1].push_back(step(s, t[i], 0, 0));
      if (s.e >= maxe) continue;
      for (const Alt& a : alts_[t[i]]) b[i + 1].push_back(step(s, a.c, a.cost, 1));
      if (i > 0) { St r = s; r.ch += t[i] == t[i - 1] ? p.twice : p.drop; ++r.e; b[i + 1].push_back(std::move(r)); }
      if (i + 1 < n && t[i] != t[i + 1]) b[i + 2].push_back(step(step(s, t[i + 1], p.swap, 1), t[i], 0, 0));
    }
  }
  *identity = id;
  std::vector<Hyp> out;
  for (const St& s : b[n]) {
    if (s.e == 0 || s.lm + s.ch + p.gate > id) continue;
    out.push_back({Decode(s.o), s.lm, s.ch});
    if (static_cast<int>(out.size()) >= p.out) break;
  }
  return out;
}

// 文字の並び全体の不自然さ。かなにならずに残った英字は、1字ごとに重くする
float KanaFix::Sum(const std::string& s) const {
  float x = 0; uint64_t ctx = 1; int n = 1;
  for (size_t i = 0; i < s.size();) {
    if (static_cast<uint8_t>(s[i]) < 0x80) { x += 12; ctx = 1; n = 1; ++i; continue; }
    const auto c = Encode(s.substr(i, 3)); i += 3;
    if (c.empty()) return 1e9;
    x += Cost(ctx, std::min(n, kN - 1), c[0]); ++n;
    ctx = (ctx << 7 | c[0]) & ((uint64_t{1} << 7 * (kN - 1)) - 1);
  }
  return x;
}

std::vector<KanaFix::Hyp> KanaFix::Pick(const std::string& typed, float* identity) const {
  std::vector<Hyp> out;
  if (!count_ || roman_.empty()) return out;
  *identity = Sum(typed);
  for (const auto& [s, ch] : roman_) {
    const float lm = Sum(s);
    if (s != typed && lm + ch + p.gate <= *identity) out.push_back({s, lm, ch});
  }
  std::sort(out.begin(), out.end(), [](const Hyp& a, const Hyp& b) { return a.lm + a.ch < b.lm + b.ch; });
  std::vector<Hyp> u;
  for (auto& h : out) {
    if (static_cast<int>(u.size()) >= p.out) break;
    if (std::none_of(u.begin(), u.end(), [&](const Hyp& x) { return x.s == h.s; })) u.push_back(std::move(h));
  }
  return u;
}

std::optional<std::vector<mozc::composer::TypeCorrectedQuery>> KanaFix::CorrectComposition(const mozc::ConversionRequest& request) const {
  if (!IsAvailable()) return std::nullopt;
  float id = 0;
  std::vector<mozc::composer::TypeCorrectedQuery> out;
  for (const Hyp& h : Best(std::string(request.key()), &id)) {
    mozc::composer::TypeCorrectedQuery q;
    q.correction = h.s;
    q.type = mozc::composer::TypeCorrectedQuery::CORRECTION;
    q.score = (id - h.lm - h.ch) / 2.303f;
    q.bias = -h.ch * p.scale * 500 / 1150;
    out.push_back(std::move(q));
  }
  return out;
}

}  // namespace kbd
