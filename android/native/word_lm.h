// 言葉どうしのつながりを、変換の計算（単語をつなぐ費用）に足す。
// 表は stage1/rank/build_wlm.cc が、日本語ウェブコーパス2010 の 1〜3語の回数から作る。言葉そのものは入れず、印（ハッシュ）だけを持つ。
#ifndef MOZC_CONVERTER_WORD_LM_H_
#define MOZC_CONVERTER_WORD_LM_H_
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <string>
#include <string_view>
#include <vector>

namespace mozc::wlm {

constexpr uint64_t kSeed = 0xcbf29ce484222325ULL;
inline uint64_t Mix(uint64_t h, std::string_view s) { for (unsigned char c : s) h = (h ^ c) * 0x100000001b3ULL; return h; }
inline uint64_t Key(uint64_t a, uint64_t b) {   // 「a の後に b」。b が 0 なら a を前に置いたときの補正、a が 0 なら b の有無
  uint64_t h = a * 0x9E3779B97F4A7C15ULL ^ (b + 0x632BE59BD9B4E019ULL) * 0xD6E8FEB86659FD93ULL;
  h ^= h >> 32; h *= 0xd6e8feb86659fd93ULL; h ^= h >> 29; h *= 0x9E3779B97F4A7C15ULL; return h ^ h >> 32;
}
constexpr float kStep = 8;       // 値は 1/8 刻み（自然対数）
constexpr uint16_t kTag = 0xFFFF;  // 印。13桁に減らすと、取り違えで普通の文章の正解が1%あまり落ちた
constexpr uint32_t kMagic = 0x314D4C57;   // WLM1

class Table {
 public:
  bool Attach(const char* p, size_t n) {
    uint32_t h[4]; if (n < 16) return false;
    memcpy(h, p, 16); if (h[0] != kMagic || h[1] > 26 || n < 16 + ((size_t{1} << h[1]) + 1) * 4 + size_t{3} * h[2]) return false;
    bits_ = h[1]; memcpy(&extra_, h + 3, 4); start_ = reinterpret_cast<const uint32_t*>(p + 16); tag_ = reinterpret_cast<const uint16_t*>(start_ + (size_t{1} << bits_) + 1); val_ = reinterpret_cast<const int8_t*>(tag_ + h[2]); return true;
  }
  bool ready() const { return val_; }
  float extra() const { return extra_; }   // 相性の表では log(組の総数)
  static constexpr int kNone = -128;
  int Get(uint64_t key) const {
    const uint32_t b = key >> (64 - bits_), e = start_[b + 1]; const uint16_t t = key & kTag;
    uint32_t i = start_[b]; while (i < e && tag_[i] < t) ++i;   // 区画の中は印の小さい順
    return i < e && tag_[i] == t ? val_[i] : kNone;
  }
 private:
  int bits_ = 0; float extra_ = 0; const uint32_t* start_ = nullptr; const uint16_t* tag_ = nullptr; const int8_t* val_ = nullptr;
};

// 言葉の芯（熱く→熱、飲めない→飲、お茶→茶、アイス→アイス）。ひらがなだけの言葉には無い
inline int Kind(std::string_view s, size_t i) {   // 1 漢字、2 かたかな、0 ほか
  if (i + 2 >= s.size() || (s[i] & 0xF0) != 0xE0) return 0;
  const uint32_t c = (s[i] & 15) << 12 | (s[i + 1] & 63) << 6 | (s[i + 2] & 63);
  return (c >= 0x4E00 && c <= 0x9FFF) || c == 0x3005 ? 1 : c >= 0x30A1 && c <= 0x30FC && c != 0x30FB ? 2 : 0;
}
inline size_t Len(char c) { return (c & 0x80) == 0 ? 1 : (c & 0xE0) == 0xC0 ? 2 : (c & 0xF0) == 0xE0 ? 3 : 4; }
inline std::string_view FirstStem(std::string_view v) {
  size_t i = 0; if (!Kind(v, 0) && (v.starts_with("お") || v.starts_with("ご"))) i = 3;
  const int k = Kind(v, i); if (!k) return {}; size_t e = i; while (Kind(v, e) == k) e += 3;
  return k == 2 && e - i < 6 ? std::string_view() : v.substr(i, e - i);
}
inline std::string_view LastStem(std::string_view v) {
  std::string_view r; for (size_t i = 0; i < v.size();) { const int k = Kind(v, i); if (!k) { i += Len(v[i]); continue; } size_t e = i; while (Kind(v, e) == k) e += 3; if (k == 1 || e - i >= 6) r = v.substr(i, e - i); i = e; }
  return r;
}

// 変換と同じスレッドからだけ触る
struct State {
  Table table, stem;
  float sw = 0.4f, sa = 25, slow = -3, stop = 5, sadj = 0.3f, seen = 0.5f; uint64_t ctx = 0, ctx2 = 0;   // 芯どうしの相性。ctx はカーソルの前の文の最後の芯、ctx2 はその1つ前（コーヒー買ったけど → 買、コーヒー）
  float weight = 0.7f, unseen = 1.0f; float top = 8, low = -4;   // 調整用の問題で決めた
  int keep = 150; float less = 0.1f, mean = 1500, miss = 0.25f; 
  uint64_t h1 = 0, h2 = 0; int b1 = 0, b2 = 0;   // カーソルの前の文章の末尾
  int most() const { return 500 * weight * top + (stem.ready() ? 500 * sw * stop * (ctx2 ? 2 : 1) : 0) + less * mean + 1; }   // つながりで安くなる額の上限
  bool on() const { return table.ready() && weight > 0; }
  void SetContext(std::string_view s) {
    h1 = h2 = 0; b1 = b2 = 0; ctx = ctx2 = 0; if (!table.ready()) return;
    if (stem.ready()) {
      size_t i = s.size(), n = 0; for (; i > 0 && n < 24; ++n) { size_t b = i - 1; while (b > 0 && (s[b] & 0xC0) == 0x80) --b; const std::string_view c = s.substr(b, i - b); if (c == "。" || c == "？" || c == "！" || c == "\n" || c == "?" || c == "!") break; i = b; }
      std::string_view t = s.substr(i);
      for (uint64_t* to : {&ctx, &ctx2}) {
        const std::string_view v = LastStem(t); if (v.empty()) break;
        for (size_t k = 0; k < v.size() && !*to; k += 3) { const uint64_t h = Mix(kSeed, v.substr(k)); if (stem.Get(Key(h, 0)) != Table::kNone) *to = h; }
        t = t.substr(0, v.data() - t.data());
      }
    }
    s = s.substr(s.find_last_of('\n') == std::string_view::npos ? 0 : s.find_last_of('\n') + 1);
    if (s.empty()) { h1 = Mix(kSeed, "\x02"); b1 = std::max(0 + Table::kNone, table.Get(Key(h1, 0))); if (b1 == Table::kNone) b1 = 0; return; }
    int n = 0; std::vector<std::pair<uint64_t, int>> v;
    for (size_t i = s.size(); i-- > 0 && n < 12;) { if ((s[i] & 0xC0) == 0x80) continue; ++n; const uint64_t h = Mix(kSeed, s.substr(i)); const int b = table.Get(Key(h, 0)); if (b != Table::kNone) v.push_back({h, b}); }
    if (!v.empty()) { h1 = v.back().first; b1 = v.back().second; }
    if (v.size() > 1) { h2 = h1; b2 = b1; h1 = v[v.size() - 2].first; b1 = v[v.size() - 2].second; }
  }
};
inline State g;

// 単語の節ごとに持つ印。Mozc の1語が表では何語かに分かれるとき（思い｜ます）は、頭と末尾の言葉で引く
struct Mark { uint64_t head = 0, h = 0, h2 = 0; int16_t b1 = 0, b2 = 0; bool whole = false;
  uint64_t in = 0, out = 0; bool pass = false, copy = false;   // 前と比べる芯、後ろへ渡す芯。pass は芯を持たず、前の芯をそのまま渡す言葉（て・が・を）
  uint64_t kept[3] = {}; };                      // pass の言葉で、別に写しを作ってある芯
inline bool Start(char c) { return (c & 0xC0) != 0x80; }
// 意味が同じで書き方だけが違うもの。相性は意味で選ぶためのものなので、ふだんの書き方と同じ値にして、書き方は変えさせない
inline std::string_view Plain(std::string_view v) {
  static constexpr std::string_view k[][2] = {{"観", "見"}, {"視", "見"}, {"呑", "飲"}, {"云", "言"}, {"想", "思"}, {"廻", "回"}};
  for (auto& x : k) if (v == x[0]) return x[1];
  return v;
}
inline void FindStem(Mark* m, std::string_view v) {
  const Table& t = g.stem; if (!t.ready()) return;
  if (v == "良い" || v == "良く") { m->pass = true; return; }   // いい・よく と同じ
  const std::string_view a = Plain(FirstStem(v)), b = Plain(LastStem(v));
  for (size_t e = a.size(); e >= 3 && !m->in; e -= 3) { const uint64_t h = Mix(kSeed, a.substr(0, e)); if (t.Get(Key(0, h)) != Table::kNone) m->in = h; }
  for (size_t i = 0; i < b.size() && !m->out; i += 3) { const uint64_t h = Mix(kSeed, b.substr(i)); if (t.Get(Key(h, 0)) != Table::kNone) m->out = h; }
  m->pass = b.empty(); for (size_t i = 0; m->pass && i < v.size(); ++i) if (static_cast<unsigned char>(v[i]) < 0x80 || static_cast<unsigned char>(v[i]) == 0xEF) m->pass = false;   // 英字・数字は素通しにしない（リチャード → Richard）
  for (std::string_view x : {"。", "？", "！", "?", "!"}) if (v == x) m->pass = false;
}
inline void FindWord(Mark* m, std::string_view v) {
  *m = Mark(); FindStem(m, v); const Table& t = g.table;
  { uint64_t h = kSeed; const size_t end = v.size() < 36 ? v.size() : 36;   // 頭。いちばん長い言葉
    for (size_t i = 0; i < end;) { size_t e = i + 1; while (e < v.size() && !Start(v[e])) ++e; h = Mix(h, v.substr(i, e - i)); i = e; if (t.Get(Key(0, h)) != Table::kNone) { m->head = h; m->whole = e == v.size(); } }
    if (!m->whole && m->head && m->head == Mix(kSeed, v.substr(0, 3)) && static_cast<unsigned char>(v[0]) == 0xE3) m->head = 0; }   // かな1字だけでは手がかりにならない
  if (m->whole) { m->h = Mix(kSeed, v); const int b = t.Get(Key(m->h, 0)); m->b1 = b == Table::kNone ? 0 : b; return; }
  uint64_t a[2] = {}; int b[2] = {}, n = 0;   // 末尾。長いものから2つ
  for (size_t i = v.size() > 36 ? v.size() - 36 : 0; i < v.size() && n < 2; ++i) if (Start(v[i])) { const uint64_t h = Mix(kSeed, v.substr(i)); const int x = t.Get(Key(h, 0)); if (x != Table::kNone) { a[n] = h; b[n++] = x; } }
  if (n == 1) { m->h = a[0]; m->b1 = b[0]; } else if (n) { m->h2 = a[0]; m->b2 = b[0]; m->h = a[1]; m->b1 = b[1]; }
}
// 1字打つたびに同じ言葉と組が何度も出てくるので、引いた結果を取っておく
struct Cache { struct W { uint64_t k = 0; Mark m; }; struct P { uint64_t k = 0; int v = 0; }; std::vector<W> w; std::vector<P> p, s; };
inline Cache c;
inline void Reset() { c.w.assign(1 << 13, {}); c.p.assign(1 << 17, {}); c.s.assign(1 << 15, {}); }
inline void SetWord(Mark* m, std::string_view v) {
  const uint64_t k = Mix(kSeed, v) | 1; auto& e = c.w[k * 0x9E3779B97F4A7C15ULL >> 51];
  if (e.k != k) { e.k = k; FindWord(&e.m, v); }
  *m = e.m;
}
inline int Find(uint64_t a, uint64_t b) {
  const uint64_t k = Key(a, b) | 1; auto& e = c.p[k >> 47];
  if (e.k != k) { e.k = k; e.v = g.table.Get(Key(a, b)); }
  return e.v;
}
// 芯 a の後ろに芯 b が来るときに足す費用。たまに一緒に出るはずの回数より多ければ安く、出るはずなのに無ければ高くする
inline int Stem(uint64_t a, uint64_t b) {
  if (!a || !b || a == b) return 0;
  const uint64_t k = Key(a, b) | 1; auto& e = c.s[k >> 49];
  if (e.k != k) {
    float q; const int v = g.stem.Get(Key(a, b));
    if (v != Table::kNone) q = v / kStep;
    else { const int x = g.stem.Get(Key(a, 0)), y = g.stem.Get(Key(0, b)); q = std::min(0.f, std::log(g.sa) - g.stem.extra() - (x + y) / kStep + 20); }
    e.k = k; e.v = static_cast<int>(-500.f * g.sw * std::clamp(q, g.slow, g.stop));
  }
  return e.v;
}
inline void SetPrev(Mark* m, std::string_view v, const Mark* prev) {   // 前の単語が決まった
  if (m->pass) m->out = prev ? prev->out : 0;
  if (!m->whole) return;
  m->h2 = 0; m->b2 = 0; if (!prev || !prev->h) return;
  const uint64_t h = Mix(prev->h, v); const int b = Find(h, 0); if (b != Table::kNone) { m->h2 = h; m->b2 = b; } else m->b2 = -static_cast<int>(g.miss * kStep);   // 実例のほとんど無い並び（隣っ＋て）
}
// l の後に r が来るときに足す費用。Mozc の費用は -500 × 自然対数。conn は Mozc の品詞のつながりの費用
inline int Cost(const Mark& l, const Mark& r, int conn) {
  int z = r.in && l.out && g.stem.ready() ? Stem(l.out, r.in) : 0; if (!l.pass && z) z = static_cast<int>(z * g.sadj);
  if (r.in && g.ctx2 && l.out == g.ctx) z += Stem(g.ctx2, r.in);
  if (!r.head || !l.h) return z;
  int v = Table::kNone; float q; bool found = true;
  if (l.h2 && (v = Find(l.h2, r.head)) != Table::kNone) { q = v; if (l.pass && z) z = static_cast<int>(z * g.seen); }   // 3語の並び（映画 を 見）の実例にもう入っているので、二重に足さない
  else if ((v = Find(l.h, r.head)) != Table::kNone) q = v + l.b2 * g.unseen;
  else q = (l.b1 + l.b2) * g.unseen, found = false;
  return static_cast<int>(-500.f * g.weight * std::clamp(q / kStep, g.low, g.top)) - (found ? static_cast<int>(g.less * (conn - g.mean)) : 0) + z;
}
}  // namespace mozc::wlm
#endif
