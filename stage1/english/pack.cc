#include "pack.h"

#include <algorithm>
#include <array>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <memory>
#include <vector>

namespace pack {
namespace {
using u8 = uint8_t; using u16 = uint16_t; using u32 = uint32_t; using u64 = uint64_t;

// ---- 確率つきの2択を詰める部品（lpaq などで知られた、予測を混ぜる方式）----
struct Tables {
  int stretch[4096], recip[1024], squash[4096]; u8 trust[1024], sure[1024];
  static int Squash(int d) {
    static const int t[33] = {1, 2, 3, 6, 10, 16, 27, 45, 73, 120, 194, 310, 488, 747, 1101, 1546, 2047, 2549, 2994, 3348, 3607, 3785, 3901, 3975, 4022, 4050, 4068, 4079, 4085, 4089, 4092, 4093, 4094};
    if (d > 2047) return 4095;
    if (d < -2047) return 0;
    const int w = d & 127; d = (d >> 7) + 16; return (t[d] * (128 - w) + t[d + 1] * w + 64) >> 7;
  }
  Tables() {
    int pi = 0;
    for (int x = -2047; x <= 2047; ++x) { const int v = Squash(x); for (int j = pi; j <= v; ++j) stretch[j] = x; pi = v + 1; }
    for (int j = pi; j < 4096; ++j) stretch[j] = 2047;
    for (int i = 0; i < 1024; ++i) { recip[i] = 655360 / (i * 10 + 16); trust[i] = i == 0 ? 0 : i < 3 ? i + 1 : 4; sure[i] = i == 0 ? 0 : i < 3 ? 1 : i < 12 ? 2 : 3; }
    for (int i = 0; i < 4096; ++i) squash[i] = Squash(i - 2048);
  }
};
const Tables& T() { static const Tables t; return t; }

struct Bit { u32 v = 1u << 31; };   // 上位22ビットが確率、下位10ビットが見た回数
inline int P(const Bit& b) { return b.v >> 20; }
inline void Learn(Bit& b, int y, int limit) {
  const int n = b.v & 1023; const int p = b.v >> 10;
  b.v += (n < limit) + (static_cast<u32>((static_cast<int64_t>((y << 22) - p) * T().recip[n]) >> 16) << 10);
}

template <bool kEnc>
class Coder {
 public:
  explicit Coder(std::string* out) : out_(out) {}
  explicit Coder(std::string_view in) : in_(in) { for (int i = 0; i < 4; ++i) x_ = x_ << 8 | Next(); }
  bool over() const { return at_ > in_.size() + 8; }
  // p は「1である確率」（16ビット）
  int Raw(int y, u32 p) {
    p = std::clamp<u32>(p, 32, 65535 - 32);
    const u32 mid = lo_ + static_cast<u32>((static_cast<u64>(hi_ - lo_) * p) >> 16);
    if (!kEnc) y = x_ <= mid;
    if (y) hi_ = mid; else lo_ = mid + 1;
    while (((lo_ ^ hi_) & 0xff000000) == 0) {
      if (kEnc) out_->push_back(hi_ >> 24); else x_ = x_ << 8 | Next();
      lo_ <<= 8; hi_ = hi_ << 8 | 255;
    }
    return y;
  }
  int One(int y, Bit& b, int limit = 255) { y = Raw(y, b.v >> 16); Learn(b, y, limit); return y; }
  void Finish() { for (int i = 0; i < 4; ++i) { out_->push_back(lo_ >> 24); lo_ <<= 8; } }

 private:
  u32 Next() { const u32 c = at_ < in_.size() ? static_cast<u8>(in_[at_]) : 0; ++at_; return c; }
  std::string* out_ = nullptr; std::string_view in_; size_t at_ = 0;
  u32 lo_ = 0, hi_ = 0xffffffff, x_ = 0;
};

// 値を、いくつかの手がかりから予測しながら詰める。手がかりごとの表は、4ビットごとに1つの塊にまとめて読む
template <bool kEnc, int kN>
class Sym {
 public:
  Sym(Coder<kEnc>& c, int bits, int log2, int limit = 1023) : c_(c), bits_(bits), limit_(limit), mask_((1u << log2) - 1), t_(static_cast<size_t>(kN) << (log2 + 4)) {
    for (auto& w : w_) w.fill(16384 * 5 / 4 / kN);
    first_ = bits % 4 ? bits % 4 : 4; log_ = log2;
  }
  u32 operator()(u32 v, const std::array<u32, kN>& ctx) {
    const Tables& t = T(); u32 got = 0; int left = bits_, take = first_, level = 0;
    while (left > 0) {
      Bit* s[kN];
      for (int i = 0; i < kN; ++i) { const u32 h = Hash(ctx[i] * 2654435761u + got * 40503u + level * 0x9E3779B1u); s[i] = &t_[(static_cast<size_t>(i) << (log_ + 4)) + (static_cast<size_t>(h & mask_) << 4)]; __builtin_prefetch(s[i]); }
      u32 node = 1;
      for (int k = 0; k < take; ++k) {
        --left; int st[kN]; int dot = 0;
        for (int i = 0; i < kN; ++i) { const u32 b = s[i][node].v; st[i] = t.stretch[b >> 20] * t.trust[b & 1023] >> 2; }   // 見た回数が少ないうちは弱く
        int* w = w_[(bits_ - left - 1) * 4 + t.sure[s[kN - 1][node].v & 1023]].data();
        for (int i = 0; i < kN; ++i) dot += st[i] * w[i];
        const int d = std::clamp(dot >> 14, -2047, 2047); const int p = t.squash[d + 2048];
        // 段の細かい補正
        Bit& fine = fine_[(bits_ - left - 1) * 33 + ((d + 2048) >> 7)];
        const u32 q = (static_cast<u32>(p) * 16 * 3 + (fine.v >> 16)) / 4;
        const int y = c_.Raw(v >> left & 1, q);
        const int err = ((y << 12) - p) * 6;
        for (int i = 0; i < kN; ++i) w[i] = std::clamp(w[i] + ((st[i] * err + 0x8000) >> 16), -65535, 65535);
        for (int i = 0; i < kN; ++i) Learn(s[i][node], y, limit_);
        Learn(fine, y, 1023);
        node = node << 1 | y; got = got << 1 | y;
      }
      take = 4; ++level;
    }
    return got;
  }

 private:
  static u32 Hash(u32 h) { h ^= h >> 15; h *= 0x85EBCA6Bu; return h ^ h >> 13; }
  Coder<kEnc>& c_; int bits_, limit_, first_, log_; u32 mask_;
  std::vector<Bit> t_; std::array<std::array<int, kN>, 128> w_; std::array<Bit, 33 * 32> fine_;
};

// 小さい数ほど短く。桁数を予測してから中身
template <bool kEnc>
struct Num {
  Bit len[64][40], top[64][40][8], low[40];
  u32 operator()(Coder<kEnc>& c, u32 v, int ctx) {
    u32 x = v + 1; int k = 0; if (kEnc) k = 31 - __builtin_clz(x);
    int n = 0; while (n < 31 && c.One(n < k, len[ctx][n])) ++n;
    u32 r = 1;
    for (int i = n - 1; i >= 0; --i) { const int y = x >> i & 1; const int d = n - 1 - i; r = r << 1 | (d < 3 ? c.One(y, top[ctx][n][r & 7]) : c.One(y, low[i])); }
    return r - 1;
  }
};
int Log(u32 x) { return x ? 32 - __builtin_clz(x) : 0; }

// exp(-i/500) の整数の表。機種による差が出ないよう、整数だけで作る
struct Exp {
  u32 v[8192];
  Exp() { u64 x = u64{1} << 40; for (auto& e : v) { e = 1 + (x >> 20); x = x / 1000000 * 998002; } }
  u32 operator[](u32 i) const { return v[std::min<u32>(i, 8191)]; }
};
const Exp& E() { static const Exp e; return e; }

// 番号の小さい順に並んだ集合を詰める。重みの大きいものほど入りやすいと見て、半分ずつに分けながら左に入る数を送る
template <bool kEnc>
struct Set {
  Bit one[12][64], few[9][64][9]; Num<kEnc> many;
  // cum[lo..hi] は重みの累計。val は選ばれた位置（圧縮のときは入力、展開のときは出力）
  void operator()(Coder<kEnc>& c, const u64* cum, int lo, int hi, u32* val, int n) {
    if (n <= 0) return;
    if (n >= hi - lo) { if (!kEnc) for (int i = 0; i < n; ++i) val[i] = lo + i; return; }
    const u64 all = cum[hi] - cum[lo];
    int mid = std::lower_bound(cum + lo + 1, cum + hi - 1, cum[lo] + all / 2) - cum;
    const u64 left = cum[mid] - cum[lo];
    const int L = mid - lo, R = hi - mid;
    const int p = std::min<u64>(63, left * 64 / std::max<u64>(all, 1));
    int k = 0; if (kEnc) k = std::lower_bound(val, val + n, static_cast<u32>(mid)) - val;
    const int least = std::max(0, n - R), most = std::min(n, L);
    if (n == 1) { const int s = std::min(11, Log(hi - lo)); k = c.One(k, one[s][p], 1023); }
    else if (n <= 8) { int i = least; while (i < most && c.One(k > i, few[n][p][i], 1023)) ++i; k = i; }
    else {
      const int m = std::clamp<int>(static_cast<int64_t>(n) * p / 64, least, most); const int g = Log(n) * 2 + (p < 32);
      const u32 z = many(c, k >= m ? (k - m) * 2 : (m - k) * 2 - 1, std::min(63, g)); k = z & 1 ? m - static_cast<int>(z / 2) - 1 : m + static_cast<int>(z / 2);
      if (!kEnc) k = std::clamp(k, least, most);
    }
    (*this)(c, cum, lo, mid, val, k); (*this)(c, cum, mid, hi, val + k, n - k);
  }
};

// ---- ENLM3 ----
struct Row { u32 pos, n; };
struct Level { std::vector<std::array<u32, 3>> key; std::vector<Row> row; std::vector<u16> bo, max; std::vector<u32> id; std::vector<u16> cost; std::vector<u64> cum; };
struct En {
  char head[8]; u32 n = 0; std::string blob; std::vector<u16> uni; Level l[3];
};

bool Parse(std::string_view s, En* e) {
  size_t q = 0; bool ok = true;
  auto get = [&](void* p, size_t n) { if (q + n > s.size()) { ok = false; return; } memcpy(p, s.data() + q, n); q += n; };
  get(e->head, 8); u32 h[8]; get(h, 32); if (!ok) return false;
  e->n = h[0]; if (h[7] > s.size()) return false; e->blob.resize(h[7]); get(e->blob.data(), h[7]);
  if (e->n > s.size()) return false; e->uni.resize(e->n); get(e->uni.data(), e->n * 2);
  for (int k = 0; k < 3; ++k) {
    Level& l = e->l[k]; const u32 nh = h[1 + 2 * k], ne = h[2 + 2 * k]; const int w = k == 2 ? 3 : 2; u32 at = 0;
    for (u32 i = 0; i < nh && ok; ++i) {
      u32 a[3] = {0, 0, 0}, pos = 0; u16 x[2] = {0, 0}; get(a, 4 * w); get(&pos, 4); get(x, 4);
      if (pos != at) return false; at += x[0]; l.key.push_back({a[0], a[1], a[2]}); l.row.push_back({pos, x[0]}); l.bo.push_back(x[1]);
    }
    if (at != ne || ne > s.size()) return false;
    l.id.resize(ne); l.cost.resize(ne); get(l.id.data(), ne * size_t{4}); get(l.cost.data(), ne * size_t{2});
  }
  return ok && q == s.size();
}
// aligned なら、キーボードがファイルを直接参照できるように、どの並びも4の倍数の場所から始める（ENLM4）
std::string Join(const En& e, bool aligned) {
  std::string s(e.head, 8); if (aligned) s[4] = '4';
  auto pad = [&] { while (aligned && s.size() & 3) s += '\0'; };
  auto put = [&](const void* p, size_t n) { s.append(static_cast<const char*>(p), n); }; auto u = [&](u32 v) { put(&v, 4); };
  u(e.n); for (const Level& l : e.l) { u(l.key.size()); u(l.id.size()); } u(e.blob.size());
  s += e.blob; pad(); put(e.uni.data(), e.uni.size() * 2); pad();
  for (int k = 0; k < 3; ++k) {
    const Level& l = e.l[k];
    for (size_t i = 0; i < l.key.size(); ++i) { put(l.key[i].data(), k == 2 ? 12 : 8); u(l.row[i].pos); const u16 x[2] = {static_cast<u16>(l.row[i].n), l.bo[i]}; put(x, 4); }
    put(l.id.data(), l.id.size() * 4); put(l.cost.data(), l.cost.size() * 2); pad();
  }
  return s;
}

template <bool kEnc>
bool RunEn(Coder<kEnc>& c, En& e) {
  auto num = std::make_unique<Num<kEnc>>();
  for (char& x : e.head) x = (*num)(c, static_cast<u8>(x), 0);
  e.n = (*num)(c, e.n, 0); const u32 bl = (*num)(c, e.blob.size(), 0);
  if (e.n > 5000000 || bl > 100000000) return false;
  e.blob.resize(bl); e.uni.resize(e.n);
  {  // 語の一覧。字の順なので、前の語の同じ位置の字が手がかりになる
    Sym<kEnc, 6> ch(c, 8, 16); std::string prev, cur; u32 h = 0; int field = 0; bool same = true; std::string word;
    for (u32 i = 0; i < bl; ++i) {
      const size_t k = cur.size(); const std::string& ref = field ? word : prev; const u8 r = k < ref.size() ? ref[k] : 0; const u32 m = same ? 1 + std::min<size_t>(k, 14) : 0;
      const u32 f = field << 28;
      const u8 x = ch(static_cast<u8>(e.blob[i]), {f | (h & 0xff), f | (h & 0xffff) | 1 << 24, (f | (h & 0xffffff)) * 31 + 7, h * 0x2F0B4C47u + field, f | r << 8 | (h & 0xff) << 16 | 3, f | r << 8 | m << 16 | 5});
      if (!kEnc) e.blob[i] = x;
      if (x != r) same = false;
      if (!x) { if (field) prev = word; else word = cur; field ^= 1; cur.clear(); h = 0; same = true; } else { cur.push_back(x); h = h << 8 | x; }
    }
    if (field) return false;
  }
  { Sym<kEnc, 2> s(c, 16, 14); size_t q = 0; for (u32 i = 0; i < e.n; ++i) { const size_t a = strnlen(e.blob.data() + q, bl - q); q += a + 1; q += strnlen(e.blob.data() + std::min<size_t>(q, bl), bl - std::min<size_t>(q, bl)) + 1; if (q > bl) return false; e.uni[i] = s(e.uni[i], {0, static_cast<u32>(a)}); } }
  // 語の出やすさの累計。最後の1つは文の始め
  std::vector<u64> words(e.n + 2, 0); for (u32 i = 0; i <= e.n; ++i) words[i + 1] = words[i] + (i < e.n ? E()[e.uni[i] * 3 / 4] : E()[0]);
  auto sum = [](Level& l) { l.cum.resize(l.id.size() + 1); l.cum[0] = 0; for (size_t i = 0; i < l.id.size(); ++i) l.cum[i + 1] = l.cum[i] + E()[l.cost[i]]; };
  std::vector<u32> buf, rest;
  auto find = [](const Level& l, std::array<u32, 3> k) -> int { auto it = std::lower_bound(l.key.begin(), l.key.end(), k); return it != l.key.end() && *it == k ? it - l.key.begin() : -1; };
  for (int k = 0; k < 3; ++k) {
    Level& l = e.l[k]; auto cnt = std::make_unique<Num<kEnc>>(); auto set = std::make_unique<Set<kEnc>>(); auto set2 = std::make_unique<Set<kEnc>>();
    // --- 見出し。1つ短い見出しの、続きの中から選ばれている ---
    if (k == 0) {
      u32 n = (*num)(c, l.key.size(), 1); if (n > e.n + 1) return false; buf.resize(n); if (kEnc) for (u32 i = 0; i < n; ++i) { buf[i] = l.key[i][0]; if (l.key[i][1]) return false; }
      (*set)(c, words.data(), 0, e.n + 1, buf.data(), n); if (!kEnc) for (u32 x : buf) l.key.push_back({x, 0, 0});
    } else {
      // k=1: 見出し (a,b) は、a の続き b。k=2: (a,b,c) は、(a,b) の続き c、なければ b の続き c
      const Level& up = e.l[k - 1]; const Level& two = e.l[0]; size_t at = 0;
      for (size_t u = 0; u < (k == 1 ? up.key.size() : two.id.size()); ++u) {
        if (k == 1) {
          const Row r = up.row[u]; const u32 a = up.key[u][0]; size_t to = at; if (kEnc) while (to < l.key.size() && l.key[to][0] == a) ++to;
          const u32 n = (*cnt)(c, to - at, Log(r.n)); if (n > r.n) return false; buf.resize(n);
          if (kEnc) for (u32 i = 0; i < n; ++i) { auto b = up.id.begin() + r.pos, z = b + r.n, it = std::lower_bound(b, z, l.key[at + i][1]); if (it == z || *it != l.key[at + i][1]) return false; buf[i] = it - up.id.begin(); }
          (*set)(c, up.cum.data(), r.pos, r.pos + r.n, buf.data(), n); if (!kEnc) for (u32 x : buf) l.key.push_back({a, up.id[x], 0}); at += n;
        }
      }
      if (k == 2) {
        size_t row = 0;
        for (size_t u = 0; u < two.id.size(); ++u) {   // 2語の組 (a,b) をすべて順に
          while (u >= two.row[row].pos + two.row[row].n) ++row;
          const u32 a = two.key[row][0], b = two.id[u]; const int bi = find(two, {b, 0, 0}); const int ti = find(up, {a, b, 0});
          size_t to = at; if (kEnc) while (to < l.key.size() && l.key[to][0] == a && l.key[to][1] == b) ++to;
          if (bi < 0) { if (to != at) return false; continue; }
          const Row rt = ti < 0 ? Row{0, 0} : up.row[ti], rb = two.row[bi];
          const u32 n = (*cnt)(c, to - at, ti < 0 ? std::min(20, two.cost[u] >> 8) : 21 + Log(rt.n)); if (n > rb.n) return false;
          if (!n) continue;
          buf.clear(); rest.clear(); std::vector<u32> got;
          if (kEnc) for (size_t i = at; i < to; ++i) {
            const u32 w = l.key[i][2]; auto s = up.id.begin() + rt.pos, z = s + rt.n, it = std::lower_bound(s, z, w);
            if (it != z && *it == w) { buf.push_back(it - up.id.begin()); continue; }
            auto s2 = two.id.begin() + rb.pos, z2 = s2 + rb.n, i2 = std::lower_bound(s2, z2, w); if (i2 == z2 || *i2 != w) return false; rest.push_back(i2 - two.id.begin());
          }
          const u32 in = rt.n ? n - (*cnt)(c, n - buf.size(), 40 + std::min(Log(n), 8)) : 0; if (in > rt.n) return false; buf.resize(in); rest.resize(n - in);
          (*set)(c, up.cum.data(), rt.pos, rt.pos + rt.n, buf.data(), in); (*set2)(c, two.cum.data(), rb.pos, rb.pos + rb.n, rest.data(), n - in);
          if (!kEnc) { for (u32 x : buf) got.push_back(up.id[x]); for (u32 x : rest) got.push_back(two.id[x]); std::sort(got.begin(), got.end()); for (u32 w : got) l.key.push_back({a, b, w}); }
          at += n;
        }
      }
      if (kEnc && at != l.key.size()) return false;
    }
    // --- 見出しごとの続きの語 ---
    const size_t nh = l.key.size(); if (!kEnc) { l.row.resize(nh); l.bo.resize(nh); } u32 at = 0;
    std::vector<int> low(nh, -1);   // 1つ短い文脈での同じ見出し
    std::vector<u16> under;         // 続きの語ごとの、短い文脈での点数 + 1（なければ0）
    if (kEnc) under.resize(l.id.size());
    for (size_t i = 0; i < nh; ++i) {
      const auto& key = l.key[i]; const Level& two = e.l[0];
      int t = -1, b = -1; if (k == 1) b = find(two, {key[1], 0, 0}); if (k == 2) { b = find(two, {key[2], 0, 0}); t = find(e.l[1], {key[1], key[2], 0}); }
      low[i] = k == 2 && t >= 0 ? t : -1;
      if (k && b < 0) return false;
      const u32 most = k ? two.row[b].n : e.n; const int g = k == 0 ? std::min(63, static_cast<int>((key[0] < e.n ? e.uni[key[0]] : 0) >> 8)) : k == 1 ? Log(most) : t < 0 ? 63 : Log(e.l[1].row[t].n) * 2 + (e.l[1].bo[t] < 700);
      const u32 n = (*cnt)(c, l.row[i].n, g); if (n > most || n > 65535) return false;
      if (!kEnc) { l.row[i] = {at, n}; l.id.resize(at + n); under.resize(at + n); }
      u32* id = l.id.data() + at;
      if (k == 0) (*set)(c, words.data(), 0, e.n, id, n);
      else {
        const Row rt = t < 0 ? Row{0, 0} : e.l[1].row[t], rb = two.row[b]; const Level& up = e.l[1]; buf.clear(); rest.clear();
        if (kEnc) for (u32 j = 0; j < n; ++j) {
          auto s = up.id.begin() + rt.pos, z = s + rt.n, it = std::lower_bound(s, z, id[j]); if (rt.n && it != z && *it == id[j]) { buf.push_back(it - up.id.begin()); continue; }
          auto s2 = two.id.begin() + rb.pos, z2 = s2 + rb.n, i2 = std::lower_bound(s2, z2, id[j]); if (i2 == z2 || *i2 != id[j]) return false; rest.push_back(i2 - two.id.begin());
        }
        const u32 in = rt.n ? n - (*cnt)(c, n - buf.size(), 40 + std::min(Log(n), 8)) : 0; if (in > rt.n) return false; buf.resize(in); rest.resize(n - in);
        (*set)(c, up.cum.data(), rt.pos, rt.pos + rt.n, buf.data(), in); (*set2)(c, two.cum.data(), rb.pos, rb.pos + rb.n, rest.data(), n - in);
        for (u32 x = 0, y = 0, j = 0; j < n; ++j) {
          const bool first = y >= rest.size() || (x < buf.size() && up.id[buf[x]] < two.id[rest[y]]); if (!first && y >= rest.size()) return false;
          if (first) { id[j] = up.id[buf[x]]; under[at + j] = up.cost[buf[x++]] + 1; } else { id[j] = two.id[rest[y]]; under[at + j] = two.cost[rest[y++]] + 20001; }
        }
      }
      at += n;
    }
    // --- 点数。見出しの中のいちばん大きい点数と、そこからの差。差は回数で決まるので、同じ値が何度も出る ---
    if (!kEnc) l.cost.resize(l.id.size());
    l.max.resize(nh); Sym<kEnc, 3> top(c, 16, 15), bo(c, 16, 15); Sym<kEnc, 4> dif(c, 12, 16); constexpr u32 kBig = 4095;
    for (size_t i = 0; i < nh; ++i) {
      const Row r = l.row[i]; const u32 g = std::min<u32>(Log(r.n), 15) + (r.n < 4 ? r.n * 32 : 0);
      if (kEnc && r.n) l.max[i] = *std::max_element(l.cost.begin() + r.pos, l.cost.begin() + r.pos + r.n);
      const u32 lb = low[i] >= 0 ? e.l[1].bo[low[i]] / 64 + 1 : 0;
      l.max[i] = top(l.max[i], {g, g << 8 | lb << 16, g << 8 | (r.n ? under[r.pos] / 64 : 0) << 16 | 1});
      l.bo[i] = bo(l.bo[i], {g, g << 8 | l.max[i] / 32u << 16, r.n << 16 | l.max[i]});
      for (u32 j = r.pos; j < r.pos + r.n; ++j) {
        const u32 wt = k ? under[j] / 128u : e.uni[l.id[j]] / 256u; const u32 lev = l.max[i] / 64u;
        const u32 full = static_cast<u16>(l.max[i] - l.cost[j]);
        u32 v = dif(std::min(full, kBig), {g, wt << 4 | 1, wt << 16 | lev << 4 | 2, (static_cast<u32>(i) * 2 + 1) * 0x9E3779B1u});
        if (v == kBig) v += (*num)(c, full - kBig, 2);
        if (!kEnc) l.cost[j] = l.max[i] - v;
      }
      if (c.over()) return false;
    }
    sum(l);
  }
  return true;
}

// ---- かなの並びの表（kana.lm）。長さごとに、番号順の並び・確率・戻り重み ----
struct Kana { std::vector<u64> key[7]; std::vector<u8> cost[7], back[7]; };
constexpr u64 Mask(int chars) { return (u64{1} << 7 * chars) - 1; }

bool ParseKana(std::string_view s, Kana* k) {
  u32 n; if (s.size() < 4) return false;
  memcpy(&n, s.data(), 4); if (s.size() < 4 + size_t{3} * n) return false;
  const size_t end = s.size() - size_t{2} * n; size_t at = 4; u64 key = 0; int len = 1;
  for (u32 i = 0; i < n; ++i) {
    u64 x = 0; int sh = 0; while (at < end && s[at] & 128) { x |= static_cast<u64>(s[at++] & 127) << sh; sh += 7; }
    if (at >= end) return false;
    x |= static_cast<u64>(s[at++]) << sh; key += x;
    while (len < 7 && key > Mask(len)) ++len;
    if (len > 6) return false;
    k->key[len].push_back(key); k->cost[len].push_back(s[end + i]); k->back[len].push_back(s[end + n + i]);
  }
  return at == end;
}
std::string JoinKana(const Kana& k) {
  std::string s, c, b; u32 n = 0; u64 last = 0; s.append(4, 0);
  for (int l = 1; l < 7; ++l) for (size_t i = 0; i < k.key[l].size(); ++i) {
    u64 x = k.key[l][i] - last; last = k.key[l][i]; ++n;
    while (x > 127) { s += static_cast<char>((x & 127) | 128); x >>= 7; }
    s += static_cast<char>(x); c += static_cast<char>(k.cost[l][i]); b += static_cast<char>(k.back[l][i]);
  }
  memcpy(s.data(), &n, 4); return s + c + b;
}
// キーボードが直接参照できる形: "KROW" と空き4バイトの後に、並び<<16 | 確率<<8 | 戻り重み
std::string RowsKana(const Kana& k) {
  std::string s("KROW\0\0\0\0", 8);
  for (int l = 1; l < 7; ++l) for (size_t i = 0; i < k.key[l].size(); ++i) { const u64 x = k.key[l][i] << 16 | static_cast<u64>(k.cost[l][i]) << 8 | k.back[l][i]; s.append(reinterpret_cast<const char*>(&x), 8); }
  return s;
}
template <bool kEnc>
bool RunKana(Coder<kEnc>& c, Kana& k) {
  auto num = std::make_unique<Num<kEnc>>();
  { std::vector<u64>& v = k.key[1]; u32 n = (*num)(c, v.size(), 0); u64 last = 0; if (n > 127) return false; v.resize(n); for (u64& x : v) { x = last + (*num)(c, x - last, 1); last = x; } }
  std::vector<int> low; std::vector<u8> in;
  for (int l = 1; l < 7; ++l) {
    auto& key = k.key[l];
    if (l > 1) {
      // 長い並びは、前の1字を除いた短い並びも必ず表にある。後ろの1字を除いた並びも、たいていある
      const auto& up = k.key[l - 1]; Sym<kEnc, 4> has(c, 1, 18), ch(c, 7, 12); Sym<kEnc, 3> any(c, 1, 16); std::vector<u64> got; in.assign(kEnc ? key.size() : 0, 0);
      for (size_t i = 0; i < up.size(); ++i) {   // 見出し up[i] の後に来る字。1つ短い見出しの後に来る字の中から選ぶ
        const u64 suf = up[i] & Mask(l - 2); size_t a = 0, z = up.size(); if (l > 2) { a = std::lower_bound(up.begin(), up.end(), suf << 7) - up.begin(); z = std::lower_bound(up.begin() + a, up.end(), (suf + 1) << 7) - up.begin(); }
        const u32 pb = k.back[l - 1][i], pc = k.cost[l - 1][i]; const u32 many = Log(z - a);
        size_t at = kEnc ? std::lower_bound(key.begin(), key.end(), up[i] << 7) - key.begin() : 0; u32 seen = 0;
        if (!any(kEnc && at < key.size() && key[at] >> 7 == up[i], {static_cast<u32>(l) << 8 | pb, static_cast<u32>(l) << 16 | pb << 8 | many | 1u << 28, static_cast<u32>(l) << 16 | pb << 8 | pc | 2u << 28})) continue;   // 続きがあるか
        for (size_t j = a; j < z; ++j) {
          const u32 x = up[j] & 127; const u64 full = up[i] << 7 | x; if (!(full >> 7 * (l - 1))) continue;
          while (kEnc && at < key.size() && key[at] < full) ++at;
          const bool hit = kEnc && at < key.size() && key[at] == full; const u32 xc = k.cost[l - 1][j];
          const u32 y = has(hit, {static_cast<u32>(l) << 24 | pb << 8 | xc, static_cast<u32>(l) << 24 | pc << 8 | xc | 1u << 28, static_cast<u32>(l) << 24 | many << 16 | xc << 4 | std::min<u32>(seen, 15) | 2u << 28, static_cast<u32>(l) << 24 | x << 16 | static_cast<u32>(up[i] & 127) << 4 | std::min<u32>(xc / 8, 15) | 3u << 28});
          seen = seen * 2 + y; if (!y) continue;
          if (kEnc) in[at] = 1; else got.push_back(full);
        }
      }
      // 残り。短い並びごとに、前に付く字
      std::vector<u64> rest; if (kEnc) for (size_t i = 0; i < key.size(); ++i) if (!in[i]) rest.push_back((key[i] & Mask(l - 1)) << 7 | key[i] >> 7 * (l - 1));
      std::sort(rest.begin(), rest.end()); size_t at = 0;
      for (size_t i = 0; i < up.size(); ++i) {
        size_t to = at; while (to < rest.size() && rest[to] >> 7 == up[i]) ++to;
        const u32 n = (*num)(c, to - at, 2 + std::min(15, k.cost[l - 1][i] >> 3) + (l & 1) * 16); u32 last = 0; if (n > 127) return false;
        for (u32 j = 0; j < n; ++j) { const u32 f = up[i] >> 7 * (l - 2); last = ch(kEnc ? rest[at + j] & 127 : 0, {last, f << 8 | 1, f << 16 | last << 8 | 2, static_cast<u32>(up[i] >> 7 * (std::max(l - 3, 0))) << 4 | 3}); if (!kEnc) got.push_back(static_cast<u64>(last) << 7 * (l - 1) | up[i]); }
        at = to;
      }
      if (kEnc && at != rest.size()) return false;
      if (!kEnc) { std::sort(got.begin(), got.end()); key = std::move(got); }
    }
    const size_t n = key.size(); if (!kEnc) { k.cost[l].resize(n); k.back[l].resize(n); }
    Sym<kEnc, 5> cost(c, 8, 14), back(c, 8, 14); size_t p = 0; u32 prev = 0;
    for (size_t i = 0; i < n; ++i) {
      u32 lc = 0, lb = 0, pb = 0; const u32 x = key[i] & 127, L = l;
      if (l > 1) {
        const auto& up = k.key[l - 1]; const size_t j = std::lower_bound(up.begin(), up.end(), key[i] & Mask(l - 1)) - up.begin(); if (j < up.size()) { lc = k.cost[l - 1][j]; lb = k.back[l - 1][j]; }
        while (p < up.size() && up[p] < key[i] >> 7) ++p;
        if (p < up.size() && up[p] == key[i] >> 7) pb = k.back[l - 1][p]; if (i && key[i - 1] >> 7 != key[i] >> 7) prev = 0;
      }
      prev = k.cost[l][i] = cost(k.cost[l][i], {L << 8 | lc, L << 16 | pb << 8 | lc | 1u << 28, L << 16 | prev << 8 | lc | 2u << 28, L << 16 | x << 8 | lc | 3u << 28, L << 24 | (pb / 4) << 16 | (prev / 4) << 8 | lc / 4 | 4u << 28});
      k.back[l][i] = back(k.back[l][i], {L << 8 | lb, L << 16 | prev << 8 | lb | 1u << 28, L << 16 | x << 8 | 2u << 28, L << 16 | x << 8 | lb | 3u << 28, L << 24 | (lc / 4) << 16 | (prev / 4) << 8 | lb / 4 | 4u << 28});
    }
    if (c.over()) return false;
  }
  return true;
}
}  // namespace

// 言葉のつながりの表（src/converter/word_lm.h の WLM1）。印は区画の番号とつなげると小さい順の列になるので、
// 前との差だけを、上の桁は予測しながら、下の桁（ほぼ一様で縮まない）はそのまま書く。値は出方の偏りで詰める
constexpr int kLow = 12;
std::string PackWords(std::string_view raw) {
  u32 h[4]; if (raw.size() < 16) return ""; memcpy(h, raw.data(), 16); const size_t b = size_t{1} << h[1], n = h[2]; if (h[1] > 24 || raw.size() != 16 + 4 * (b + 1) + 3 * n) return "";
  std::vector<u32> start(b + 1); memcpy(start.data(), raw.data() + 16, 4 * (b + 1)); std::vector<u16> tag(n); memcpy(tag.data(), raw.data() + 16 + 4 * (b + 1), 2 * n); const char* val = raw.data() + 16 + 4 * (b + 1) + 2 * n;
  std::string low, high; Coder<true> c(&high); std::vector<Bit> q(64), v(256); u64 last = 0; u32 keep = 0;
  for (size_t k = 0; k < b; ++k) for (u32 i = start[k]; i < start[k + 1]; ++i) {
    const u64 at = static_cast<u64>(k) << 16 | tag[i]; if (at < last) return ""; const u64 d = at - last; last = at;
    const u32 l = d & ((1u << kLow) - 1); if (i & 1) { const u32 x = keep << kLow | l; low.push_back(x >> 16); low.push_back(x >> 8); low.push_back(x); } else keep = l;
    u64 t = d >> kLow; for (int j = 0; ; ++j) { if (!c.One(t > 0, q[std::min(j, 63)], 1023)) break; --t; }
    const u8 y = val[i]; u32 node = 1; for (int j = 7; j >= 0; --j) node = node << 1 | c.One(y >> j & 1, v[node], 1023);
  }
  if (n & 1) { low.push_back(keep >> 8); low.push_back(keep); }
  c.Finish(); return "KP1W" + std::string(raw.substr(0, 16)) + low + high;
}
std::string UnpackWords(std::string_view s) {
  u32 h[4]; if (s.size() < 16) return ""; memcpy(h, s.data(), 16); const size_t b = size_t{1} << h[1], n = h[2], lows = n / 2 * 3 + (n & 1) * 2; if (h[1] > 24 || s.size() < 16 + lows) return "";
  std::string out(16 + 4 * (b + 1) + 3 * n, '\0'); memcpy(out.data(), h, 16); u32* start = reinterpret_cast<u32*>(out.data() + 16); u16* tag = reinterpret_cast<u16*>(start + b + 1); char* val = reinterpret_cast<char*>(tag + n);
  const u8* low = reinterpret_cast<const u8*>(s.data() + 16); Coder<false> c(s.substr(16 + lows)); std::vector<Bit> q(64), v(256); u64 at = 0; size_t k = 0;
  for (size_t i = 0; i < n; ++i) {
    const u8* p = low + i / 2 * 3; const u32 l = i & 1 ? (p[1] & 15u) << 8 | p[2] : i + 1 == n ? p[0] << 8 | p[1] : p[0] << 4 | p[1] >> 4;
    u64 t = 0; while (c.One(0, q[std::min<u64>(t, 63)], 1023)) if (++t > (static_cast<u64>(b) << 16 >> kLow)) return "";
    at += t << kLow | l; if (at >> 16 >= b || c.over()) return "";
    while (k <= at >> 16) start[k++] = i;
    tag[i] = at; u32 node = 1; for (int j = 0; j < 8; ++j) node = node << 1 | c.One(0, v[node], 1023);
    val[i] = static_cast<char>(node);
  }
  while (k <= b) start[k++] = n;
  return out;
}

std::string Pack(std::string_view raw) {
  if (raw.substr(0, 4) == "WLM1") { const std::string o = PackWords(raw); return !o.empty() && Unpack(o) == raw ? o : ""; }
  if (raw.substr(0, 4) != "ENLM") {
    std::string o = "KP1K"; Kana k; if (!ParseKana(raw, &k)) return "";
    Coder<true> c(&o); if (!RunKana(c, k)) return "";
    c.Finish(); return Unpack(o) == raw ? o : "";
  }
  std::string out = "KP1E"; En e; if (!Parse(raw, &e)) return "";
  Coder<true> c(&out); if (!RunEn(c, e)) return ""; c.Finish();
  return Unpack(out) == raw ? out : "";
}
std::string Unpack(std::string_view s, bool aligned) {
  if (s.substr(0, 4) == "KP1K") { Coder<false> c(s.substr(4)); Kana k; return RunKana(c, k) ? aligned ? RowsKana(k) : JoinKana(k) : ""; }
  if (s.substr(0, 4) == "KP1W") return UnpackWords(s.substr(4));
  if (s.substr(0, 4) != "KP1E") return "";
  Coder<false> c(s.substr(4)); En e; return RunEn(c, e) ? Join(e, aligned) : "";
}
bool UnpackFile(const std::string& from, const std::string& to) {
  auto f = std::unique_ptr<FILE, int (*)(FILE*)>(fopen(from.c_str(), "rb"), fclose); if (!f) return false;
  std::string s; char b[1 << 16]; for (size_t n; (n = fread(b, 1, sizeof b, f.get())) > 0;) s.append(b, n);
  s = Unpack(s, true); if (s.empty()) return false;
  FILE* o = fopen(to.c_str(), "wb"); if (!o) return false; const bool ok = fwrite(s.data(), 1, s.size(), o) == s.size(); return fclose(o) == 0 && ok;
}
}  // namespace pack
