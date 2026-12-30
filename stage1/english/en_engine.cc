#include "en_engine.h"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <sstream>
#include <unordered_map>

namespace en {
namespace {
constexpr float kInf = 1e9f, kUnit = 1.0f / 500;
constexpr float kRow = 1.4f;  // 行の高さ（キー幅=1）
// ドイツ語では ä ö ü ß を、並びで z の次に来る { | } ~ に置き換えて扱う（大文字は [ \\ ] ^）。置き換えは English.kt と build_de.py
constexpr int kMax = 30, kQuote = 30;   // 文字の数の上限と、' の場所
thread_local bool gDe = false;          // いま扱っている辞書がドイツ語か
int Letters() { return gDe ? 30 : 26; }
struct Keys {
  float x[kMax], y[kMax];
  explicit Keys(bool de) {
    const char* kRows[3] = {de ? "qwertzuiop}" : "qwertyuiop", de ? "asdfghjkl|{" : "asdfghjkl", de ? "yxcvbnm~" : "zxcvbnm"};
    const float kOff[3] = {0.f, de ? 0.f : 0.5f, 1.5f};
    for (int r = 0; r < 3; ++r)
      for (int i = 0; kRows[r][i]; ++i) {
        x[kRows[r][i] - 'a'] = kOff[r] + i + 0.5f;
        y[kRows[r][i] - 'a'] = (r + 0.5f) * kRow;
      }
  }
};
const Keys& K() { static const Keys en(false), de(true); return gDe ? de : en; }
bool Small(char c) { return c >= 'a' && c < 'a' + Letters(); }
bool Big(char c) { return c >= 'A' && c < 'A' + Letters(); }
bool Alpha(char c) { return Small(c) || Big(c); }
char Low(char c) { return Big(c) ? c + 32 : c; }
char Up(char c) { return Small(c) ? c - 32 : c; }
// つづりを取り違えやすい字の組
bool Alike(char a, char b) {
  static const char* kSets[] = {"aeiouy", "csz", "ckq", "dt", "bp", "fpv", "gj", "mn", "vw", "lr"};
  static const char* kDe[] = {"ei{y", "aou", "csz~", "ckqg", "dt", "bp", "fvw", "gj", "mn", "lr", "yi}"};
  if (gDe) { for (const char* k : kDe) if (strchr(k, a) && strchr(k, b)) return true; return false; }
  for (const char* k : kSets) if (strchr(k, a) && strchr(k, b)) return true;
  return false;
}
// ' を省いただけの形（dont・wasnt・hes・lets）。省いた形がふつうの語でもあるもの（its・were・well など）は入れない
bool Contraction(const std::string& w) {
  if (gDe) return false;
  const size_t i = w.find('\''); if (i == std::string::npos) return false;
  const std::string h = w.substr(0, i), t = w.substr(i + 1); std::string a = h + t;
  for (const char* x : {"its", "were", "well", "ill", "id", "wed", "hell", "shell", "shed", "hed"}) if (a == x) return false;
  if (t == "t") { for (const char* x : {"don", "doesn", "didn", "can", "won", "isn", "aren", "wasn", "weren", "haven", "hasn", "hadn", "wouldn", "couldn", "shouldn", "mustn", "ain", "mightn", "needn"}) if (h == x) return true; return false; }
  if (t == "m") return h == "i";
  if (t == "re" || t == "ve" || t == "ll" || t == "d") { for (const char* x : {"i", "you", "he", "she", "it", "we", "they", "that", "there", "what", "who", "would", "could", "should"}) if (h == x) return true; return false; }
  if (t == "s") for (const char* x : {"that", "what", "he", "she", "there", "here", "who", "where", "how", "let"}) if (h == x) return true;
  return false;
}
bool Vowel(char c) { return c && (strchr("aeiou", c) || (gDe && strchr("{|}", c))); }
// 同じ語の、語尾の変化だけの違いか（harmlosem と harmlosen）
bool Ending(const std::string& a, const std::string& b) {
  if (!gDe) return false;
  size_t i = 0; while (i < a.size() && i < b.size() && a[i] == b[i]) ++i;
  for (; i >= 4; --i) {
    int ok = 0; const std::string x = a.substr(i), y = b.substr(i);
    for (const char* e : {"", "e", "en", "er", "es", "em", "s", "n", "t", "te", "ten", "st", "et", "ere", "eren", "ste", "sten", "r", "m"}) ok |= (x == e) | (y == e) << 1;
    if (ok == 3) return true;
  }
  return false;
}
// 点を省いた字（fur → für）
bool Dots(char typed, char want) { return gDe && ((typed == 'a' && want == '{') || (typed == 'o' && want == '|') || (typed == 'u' && want == '}') || (typed == 's' && want == '~')); }
struct Lang { bool was; explicit Lang(bool de) : was(gDe) { gDe = de; } ~Lang() { gDe = was; } };
std::string Lower(std::string s) { for (char& c : s) c = Low(c); return s; }
}  // namespace

char Engine::KeyAt(float x, float y) {
  char best = 'a'; float bd = kInf;
  for (int i = 0; i < Letters(); ++i) {
    // 行を先に決め、行の中でいちばん近いキーにする（長方形のキーと同じ）
    float dy = std::fabs(y - K().y[i]) , dx = std::fabs(x - K().x[i]);
    float d = std::max(0.f, dy - kRow / 2) * 100 + dx;
    if (d < bd) { bd = d; best = 'a' + i; }
  }
  return best;
}
std::vector<Touch> Engine::Centers(const std::string& s) {
  std::vector<Touch> t;
  for (char c : s) {
    char l = Low(c);
    if (Small(l)) t.push_back({K().x[l - 'a'], K().y[l - 'a'], c});
    else t.push_back({-1, -1, c});
  }
  return t;
}

bool Engine::Load(const std::string& path) {
  std::ifstream f(path, std::ios::binary);
  if (!f) return false;
  std::stringstream ss; ss << f.rdbuf();
  return LoadBytes(ss.str());
}
bool Engine::LoadBytes(std::string s) {
  const char* q = s.data();
  if (s.size() < 40 || memcmp(q, "ENLM", 4) || (q[4] != '2' && q[4] != '3')) return false;
  const bool four = q[4] == '3'; de_ = q[5] == 'G';
  const Lang lang(de_);
  q += 8;
  auto u32 = [&] { uint32_t v; memcpy(&v, q, 4); q += 4; return v; };
  n_ = u32(); uint32_t nb = u32(), eb = u32(), nt = u32(), et = u32(), nq = four ? u32() : 0, eq = four ? u32() : 0, bl = u32();
  const char* e = q + bl;
  while (q < e) {
    words_.emplace_back(q); q += words_.back().size() + 1;
    disp_.emplace_back(q); q += disp_.back().size() + 1;
  }
  auto arr = [&](auto& v, size_t n) { v.resize(n); memcpy(v.data(), q, n * sizeof(v[0])); q += n * sizeof(v[0]); };
  arr(uni_, n_); arr(bh_, nb); arr(bid_, eb); arr(bc_, eb); arr(th_, nt); arr(tid_, et); arr(tc_, et); arr(qh_, nq); arr(qid_, eq); arr(qc_, eq);
  // ドイツ語で、大文字と小文字の両方がある語（essen・Essen）は「+Essen」。前が冠詞などのときだけ大文字にする
  alt_.resize(n_); det_.assign(n_ + 1, false);
  if (de_) {
    for (int i = 0; i < n_; ++i) if (disp_[i][0] == '+') { alt_[i] = disp_[i].substr(1); disp_[i].clear(); }
    for (const char* x : {"der", "die", "das", "des", "dem", "den", "ein", "eine", "einen", "einem", "einer", "eines", "kein", "keine", "keinen", "mein", "meine", "meinen", "meinem", "meiner", "dein", "deine", "sein", "seine", "seinen", "unser", "unsere", "beim", "zum", "zur", "im", "am", "vom", "ins", "f}rs", "viel", "vielen", "herzlichen", "besten", "lieben", "guten", "gute", "gutes", "sch|nen", "sch|nes", "n{chsten", "n{chste", "letzten", "ganzen", "ersten", "dieses", "diese", "dieser", "jeden"})
      if (const int k = Find(x); k >= 0) det_[k] = true;
  }
  Build();
  return true;
}
const std::string& Engine::Show(int w, const Ctx& c) const {
  return !disp_[w].empty() ? disp_[w] : c.h1 >= 0 && !alt_[w].empty() && det_[c.h1] ? alt_[w] : words_[w];
}
void Engine::Build() {
  trie_.push_back({0, (uint32_t)n_, 0, 0, 0, false});
  std::vector<int> depth{0};
  for (size_t i = 0; i < trie_.size(); ++i) {
    uint32_t lo = trie_[i].lo, hi = trie_[i].hi; int d = depth[i];
    trie_[i].child = trie_.size();
    if (lo < hi && (int)words_[lo].size() == d) { trie_[i].end = true; ++lo; }
    uint32_t cnt = 0;
    while (lo < hi) {
      char c = words_[lo][d]; uint32_t j = lo;
      while (j < hi && words_[j][d] == c) ++j;
      trie_.push_back({lo, j, 0, 0, c, false}); depth.push_back(d + 1); ++cnt; lo = j;
    }
    trie_[i].nchild = cnt;
  }
  for (int i = 0; i < n_; ++i) if (Contraction(words_[i])) { std::string a = words_[i]; a.erase(std::remove(a.begin(), a.end(), '\''), a.end()); short_[a] = i; }
  top_.resize(n_);
  for (int i = 0; i < n_; ++i) top_[i] = i;
  std::sort(top_.begin(), top_.end(), [&](int a, int b) { return uni_[a] < uni_[b]; });
  top_.resize(std::min(n_, 60));
}
int Engine::Find(const std::string& w) const {
  auto it = std::lower_bound(words_.begin(), words_.end(), w);
  return it != words_.end() && *it == w ? it - words_.begin() : -1;
}

Engine::Ctx Engine::Context(const std::string& b) const {
  // カーソルの前から直前の3語までを取り出す。文の始めは特別な語 <s>（番号 n_）
  Ctx c; std::vector<int> h; size_t i = b.size(); bool start = false, stop = false, comma = false;
  while (h.size() < 3 && !start && !stop) {
    while (i > 0 && b[i - 1] == ' ') --i;
    if (i == 0 || strchr(".!?\n:;", b[i - 1])) { start = true; break; }
    size_t e = i;
    while (i > 0 && (Alpha(b[i - 1]) || b[i - 1] == '\'')) --i;
    if (e == i && h.empty() && !comma && b[i - 1] == ',') { --i; comma = true; continue; }   // コンマの後も、前の語を手がかりにする
    if (e == i) { stop = true; break; }  // 日本語や記号の後ろ
    int w = Find(Lower(b.substr(i, e - i)));
    if (w < 0) { stop = true; break; }
    h.push_back(w);
  }
  if (start && h.size() < 3) h.push_back(n_);
  if (h.size() > 0) c.h1 = h[0];
  if (h.size() > 1) c.h2 = h[1];
  if (h.size() > 2) c.h3 = h[2];
  return c;
}
const Engine::Head* Engine::FindHead(const std::vector<Head>& v, uint32_t a, uint32_t b) const {
  auto it = std::lower_bound(v.begin(), v.end(), std::make_pair(a, b), [](const Head& h, const std::pair<uint32_t, uint32_t>& k) { return h.a != k.first ? h.a < k.first : h.b < k.second; });
  return it != v.end() && it->a == a && it->b == b ? &*it : nullptr;
}
const Engine::Head3* Engine::FindQuad(const Ctx& c) const {
  if (c.h3 < 0 || c.h2 < 0 || c.h1 < 0 || qh_.empty()) return nullptr;
  const std::array<uint32_t, 3> k{(uint32_t)c.h3, (uint32_t)c.h2, (uint32_t)c.h1};
  auto it = std::lower_bound(qh_.begin(), qh_.end(), k, [](const Head3& h, const std::array<uint32_t, 3>& k) { return std::array<uint32_t, 3>{h.a, h.b, h.c} < k; });
  return it != qh_.end() && it->a == k[0] && it->b == k[1] && it->c == k[2] ? &*it : nullptr;
}
bool Engine::Lookup(const Head& h, int base, uint32_t w, float* cost) const {
  const auto& ids = base == 2 ? tid_ : bid_; const auto& cs = base == 2 ? tc_ : bc_;
  auto b = ids.begin() + h.pos, e = b + h.n, it = std::lower_bound(b, e, w);
  if (it == e || *it != w) return false;
  *cost = cs[it - ids.begin()] * kUnit; return true;
}
float Engine::Lm(const Ctx& c, int w) const {
  // 3語前まで見て、なければ2語前、1語前、それもなければ単語だけの出やすさに戻る。
  // 各段の確率は足し合わせる（引いておいた分を下の段に配る）。
  double p = std::exp(-uni_[w] * kUnit); float x;
  if (c.h1 >= 0)
    if (auto* h = FindHead(bh_, c.h1, 0)) p = std::exp(-h->bo * kUnit) * p + (Lookup(*h, 1, w, &x) ? std::exp(-x) : 0);
  if (c.h1 >= 0 && c.h2 >= 0)
    if (auto* h = FindHead(th_, c.h2, c.h1)) p = std::exp(-h->bo * kUnit) * p + (Lookup(*h, 2, w, &x) ? std::exp(-x) : 0);
  if (auto* h = FindQuad(c)) {
    auto b = qid_.begin() + h->pos, e = b + h->n, it = std::lower_bound(b, e, (uint32_t)w);
    p = std::exp(-h->bo * kUnit) * p + (it != e && *it == (uint32_t)w ? std::exp(-qc_[it - qid_.begin()] * kUnit) : 0);
  }
  return -std::log(p);
}

float Engine::Backoff(const Ctx& c) const {
  // 前の語の後で一度も見たことがない語が来るときの、つながりの点数。辞書にない語にも同じだけ足す
  float s = 0;
  if (c.h1 >= 0) if (auto* h = FindHead(bh_, c.h1, 0)) s += h->bo * kUnit;
  if (c.h1 >= 0 && c.h2 >= 0) if (auto* h = FindHead(th_, c.h2, c.h1)) s += h->bo * kUnit;
  if (auto* h = FindQuad(c)) s += h->bo * kUnit;
  return s;
}

std::vector<Cand> Engine::Next(const std::string& before, int n) const {
  const Lang lang(de_);
  Ctx c = Context(before); std::vector<uint32_t> ids(top_);
  if (c.h1 >= 0) if (auto* h = FindHead(bh_, c.h1, 0)) ids.insert(ids.end(), bid_.begin() + h->pos, bid_.begin() + h->pos + h->n);
  if (c.h1 >= 0 && c.h2 >= 0) if (auto* h = FindHead(th_, c.h2, c.h1)) ids.insert(ids.end(), tid_.begin() + h->pos, tid_.begin() + h->pos + h->n);
  if (auto* h = FindQuad(c)) ids.insert(ids.end(), qid_.begin() + h->pos, qid_.begin() + h->pos + h->n);
  std::sort(ids.begin(), ids.end()); ids.erase(std::unique(ids.begin(), ids.end()), ids.end());
  std::vector<Cand> v; const bool start = c.h1 == n_;
  for (uint32_t w : ids) {
    float s = Lm(c, w), u = uni_[w] * kUnit;
    v.push_back({Show(w, c), s, u, s - u, 0, false});
  }
  size_t k = std::min<size_t>(n, v.size());
  std::partial_sort(v.begin(), v.begin() + k, v.end(), [](const Cand& a, const Cand& b) { return a.score < b.score; });
  v.resize(k);
  if (start) for (auto& x : v) x.word[0] = Up(x.word[0]);
  return v;
}

// 空白を入れずに続けて打ったもの・空白の代わりに下の段の字を押したものを、何語でも分ける（whatareyoudoing・howbare）。
// 位置 i から始まる語を木でたどり、打ち間違いの点数と、前の語とのつながりの合計がいちばん小さい分け方を選ぶ。
std::string Engine::Split(const Ctx& c, const std::vector<Touch>& t, const std::string& low, const std::vector<std::array<float, 31>>& cost, bool names, float* score, int* parts) const {
  const int m = low.size(); *score = kInf; *parts = 0;
  struct State { float s; int h2, h1, from, back, n; };  // back: 前の状態の番号
  struct Arc { int w, end; float d; };
  std::vector<State> all; std::vector<std::vector<int>> at(m + 1);
  all.push_back({0, c.h2, c.h1, 0, -1, 0}); at[0].push_back(0);
  std::vector<Arc> arcs; std::string path;
  auto gap = [&](int i, bool slip) {   // i の字を、空白の打ち間違いとみなす
    if (!slip) return p.gap;
    const float d = t[i].y < 0 ? 1.4f : 3.5f * kRow - t[i].y; return std::min(p.sub_cap, d * d / (2 * p.sigma * p.sigma * kRow * kRow)) + p.slip;
  };
  for (int i = 0; i < m; ++i) {
    auto& q = at[i]; if (q.empty()) continue;
    std::sort(q.begin(), q.end(), [&](int a, int b) { return all[a].s < all[b].s; });
    if (q.size() > 10) q.resize(10);
    arcs.clear(); path.clear();
    auto walk = [&](auto&& self, int node, int k, float d, int edits) -> void {
      const Node& nd = trie_[node]; const int len = path.size();
      if (len && nd.end) {
        const float u = uni_[nd.lo] * kUnit;
        if (len == 1 ? (path[0] == 'a' || path[0] == 'i') && d < 1.5f : u < (len < 3 ? 8.0f : len < 5 ? 14.0f : 15.5f) && (len > 2 || d < 4.0f)) arcs.push_back({(int)nd.lo, k, d});
      }
      if (len >= 20) return;
      for (uint32_t x = 0; x < nd.nchild; ++x) {
        const int ch = nd.child + x; const char a = trie_[ch].c; path.push_back(a);
        const float lim = 5.5f + 0.75f * (len + 1);
        if (a == '\'' && k < m && low[k] == '\'') self(self, ch, k + 1, d, edits);   // 打った '
        else if (a == '\'') { if (d + p.quote < lim) self(self, ch, k, d + p.quote, edits); }
        else {
          if (k < m && low[k] != '\'') { const float e = d + cost[k][a - 'a']; if (e < lim) self(self, ch, k + 1, e, edits); }
          if (!edits && len) {
            if (path[len - 1] == a && d + p.twin < lim) self(self, ch, k, d + p.twin, 1);                 // 重なる字の抜け
            if (k + 1 < m && low[k] != low[k + 1] && low[k + 1] == a) for (uint32_t y = 0; y < trie_[ch].nchild; ++y) {  // 入れ替え
              const int c2 = trie_[ch].child + y; if (trie_[c2].c != low[k]) continue;
              const float e = d + p.swap; if (e < lim + 1) { path.push_back(low[k]); self(self, c2, k + 2, e, 1); path.pop_back(); }
            }
            if (k + 1 < m && low[k] == low[k - 1] && low[k + 1] == a) { const float e = d + p.twin + cost[k + 1][a - 'a']; if (e < lim) self(self, ch, k + 2, e, 1); }  // 重なる字の余分
          }
        }
        path.pop_back();
      }
    };
    walk(walk, 0, i, 0, 0);
    // 同じ終わりの語は、よさそうなものだけ残す
    std::sort(arcs.begin(), arcs.end(), [&](const Arc& a, const Arc& b) { return a.end != b.end ? a.end < b.end : a.d + uni_[a.w] * kUnit < b.d + uni_[b.w] * kUnit; });
    const std::vector<int> from = q;
    for (size_t x = 0, n = 0; x < arcs.size(); ++x) {
      n = x && arcs[x].end == arcs[x - 1].end ? n + 1 : 0; if (n >= 12) continue;
      const Arc& a = arcs[x];
      for (int b : from) {
        const State g = all[b]; if (names && g.n == 1 && !(g.from == 0 && words_[g.h1][0] == 'i')) continue;   // 文中の大文字始まりは名前かもしれないので、I・I'm などだけを分ける
        Ctx h; h.h2 = g.h2; h.h1 = g.h1;
        const float s = g.s + a.d + p.lm * Lm(h, a.w);
        for (int slip = 0; slip < 2; ++slip) {
          const int e = a.end + slip; if (a.end == m) { if (slip) continue; } else if (slip && (e >= m || !strchr("cvbnm'", low[a.end]))) continue;
          const float v = s + (a.end == m ? 0 : gap(a.end, slip) * (g.n && !slip ? p.more : 1.0f));   // 続けて打つ人は、次も続けて打つ
          bool worse = false; for (int o : at[e]) if (all[o].h1 == a.w && all[o].h2 == g.h1 && all[o].s <= v) { worse = true; break; }
          if (worse) continue;
          at[e].push_back(all.size()); all.push_back({v, g.h1, a.w, i, b, g.n + 1});
        }
      }
    }
  }
  int best = -1; for (int o : at[m]) if (all[o].n > 1 && all[o].s < *score) { *score = all[o].s; best = o; }
  if (best < 0) return "";
  *parts = all[best].n; std::string r;
  for (int o = best; all[o].back >= 0; o = all[o].back) { const int w = all[o].h1; r = (disp_[w].empty() ? words_[w] : disp_[w]) + (r.empty() ? "" : " ") + r; }
  return r;
}
std::string Engine::Join(const std::string& before, const std::string& x, const std::string& y) const {
  const Lang lang(de_);
  const Ctx c = Context(before); const std::string a = Lower(x), b = Lower(y); const int ia = Find(a), ib = Find(b);
  Ctx n; n.h2 = c.h1; n.h1 = ia;
  const float apart = p.lm * ((ia >= 0 ? Lm(c, ia) : Unknown(c, a.size())) + (ib >= 0 ? Lm(n, ib) : Unknown(n, b.size())));
  float best = kInf; int w = -1;
  for (const char* k = gDe ? "\001xcvbnm" : "\001cvbnm"; *k; ++k) {
    const int i = Find(*k == 1 ? a + b : a + *k + b); if (i < 0) continue;
    const float s = p.lm * Lm(c, i) + p.gap; if (s < best) { best = s; w = i; }
  }
  if (w < 0 || words_[w].size() < 3 || best + (ia >= 0 && ib >= 0 ? 4.0f : 2.0f) > apart) return "";
  std::string r = disp_[w].empty() ? words_[w] : disp_[w]; if (Big(x[0])) r[0] = Up(r[0]);
  return r;
}

// 辞書にある語をつないだドイツ語の複合語か（Haustürschlüssel・Geburtstagsgeschenk）。つなぎの s・es・n・en も認める。
// 0 ちがう / 1 そう / 2 そうで、最後が名詞（大文字で始める）
int Engine::Compound(const std::string& w) const {
  const int m = w.size(); if (!de_ || m < 8) return 0;
  std::vector<int> n(m + 1, 99); n[0] = 0; int last = 0;
  for (int i = 0; i < m; ++i) {
    if (n[i] >= 3) continue;
    for (int len = 3; i + len <= m; ++len) {
      const int k = Find(w.substr(i, len)); if (k < 0) continue;
      const float u = uni_[k] * kUnit; const int e = i + len; const bool noun = !disp_[k].empty();
      if (u > (len < 4 ? 9.0f : len < 6 ? 11.5f : 14.0f)) continue;
      if (e == m) { if ((len >= 4 || noun) && n[i] > 0) { n[m] = std::min(n[m], n[i] + 1); if (noun) last = 1; } continue; }
      if (len == 3 && !noun && i) continue;
      n[e] = std::min(n[e], n[i] + 1);
      if (noun) for (const char* g : {"s", "es", "n", "en"}) { const int z = strlen(g); if (e + z < m && !w.compare(e, z, g)) n[e + z] = std::min(n[e + z], n[i] + 1); }
    }
  }
  return n[m] > 3 ? 0 : last ? 2 : 1;
}

Result Engine::Suggest(const std::string& before, const std::vector<Touch>& t, int n) const {
  const Lang lang(de_);
  Result r; for (auto& x : t) r.literal += x.c;
  const int m = t.size(); if (!m) return r;
  const std::string low = Lower(r.literal);
  bool letters = true, camel = false, mixed = false;
  for (int i = 0; i < m; ++i) {
    if (!Alpha(r.literal[i]) && r.literal[i] != '\'') letters = false;
    if (i && Big(r.literal[i])) { camel = true; if (r.literal[i] != 'I') mixed = true; }
  }
  const int lit = Find(low); r.literal_known = lit >= 0;
  if (!letters || m > 80) return r;
  const Ctx ctx = Context(before);

  // タッチ i がキー c だったとしたときの点数
  std::vector<std::array<float, 31>> cost(m);
  for (int i = 0; i < m; ++i) {
    for (int k = 0; k < Letters(); ++k) {
      float dx = t[i].x - K().x[k], dy = (t[i].y - K().y[k]) / kRow * 1.0f;
      cost[i][k] = t[i].x < 0 ? p.sub_cap : std::min(p.sub_cap, (dx * dx + dy * dy) / (2 * p.sigma * p.sigma)) ;
      if (t[i].c != '\'' && Alpha(t[i].c) && Alike(Low(t[i].c), 'a' + k)) cost[i][k] = std::min(cost[i][k], p.alike);
      if (Dots(Low(t[i].c), 'a' + k)) cost[i][k] = std::min(cost[i][k], p.dots);
    }
    cost[i][kQuote] = t[i].c == '\'' ? 0 : p.sub_cap;
  }
  auto C = [&](int i, char c) { return c == '\'' ? cost[i][kQuote] : cost[i][c - 'a']; };

  const int comp = lit < 0 ? Compound(low) : 0;
  if (comp) r.literal_known = true;
  if (m > 30 && gDe) { if (comp == 2 && !camel) { r.autocorrect = r.literal; r.autocorrect[0] = Up(r.autocorrect[0]); if (r.autocorrect == r.literal) r.autocorrect.clear(); } return r; }
  if (m > 30) {  // 1語ではありえない長さ
    float ss; int k; r.autocorrect = Split(ctx, t, low, cost, false, &ss, &k); r.split = k > 1;
    if (ss > 8.0f * k + p.gap) { r.autocorrect.clear(); r.split = false; }
    if (r.split && low[0] != 'i' && r.literal[0] < 'a') r.autocorrect[0] = Up(r.autocorrect[0]);
    return r;
  }

  // 単語の木をたどりながら、打った列との食い違いを動的計画法で測る
  struct Hit { int w; float d; int ahead; };
  std::unordered_map<int, std::pair<float, int>> best;
  std::unordered_map<int, float> whole;  // 補完ではなく、打ち終えた語とみなしたときの距離
  const float limit = 14.0f + 0.3f * m;
  std::vector<std::vector<float>> rows(40, std::vector<float>(m + 1));
  std::string path;
  auto add = [&](int w, float d, int ahead) {
    if (d > 8 && words_[w].find('\'') != std::string::npos) d += 5;  // つづりが大きく違うのに、続きだけで I'm や we're にしない（wierd → we're）
    if (!ahead) { auto h = whole.emplace(w, d).first; h->second = std::min(h->second, d); }
    auto it = best.find(w);
    if (it == best.end() || d + ahead * p.ahead < it->second.first + it->second.second * p.ahead) best[w] = {d, ahead};
  };
  // 余分な字は、前後の字の隣のキーならありそうな打ち間違い。遠いキーなら、続けて打った別の語の字かもしれない
  std::vector<float> extra(m + 1, p.extra);
  for (int j = 2; j <= m; ++j) {
    auto near = [&](int a, int b) { return t[a].x < 0 || t[b].x < 0 || (std::fabs(t[a].x - t[b].x) < 1.8f && std::fabs(t[a].y - t[b].y) < 2.0f); };
    extra[j] = Low(t[j - 2].c) == Low(t[j - 1].c) ? p.twin : near(j - 1, j - 2) || (j < m && near(j - 1, j)) ? p.extra : p.extra + p.far;
  }
  for (int j = 0; j <= m; ++j) rows[0][j] = j * p.extra + (j ? p.first : 0);
  auto dfs = [&](auto&& self, int node, int d) -> void {
    const Node& nd = trie_[node];
    const auto& R = rows[d];
    if (d > 0) {
      if (nd.end && R[m] < limit) add(nd.lo, R[m], 0);
      // すべて打ち終わっているなら、この先の語はすべて補完の候補
      if (R[m] < 9.0f && path.back() != '\'') {
        for (uint32_t w = nd.lo + (nd.end ? 1 : 0); w < nd.hi; ++w) add(w, R[m], (int)words_[w].size() - d);
      }
    }
    if (d + 1 >= 40) return;
    for (uint32_t k = 0; k < nd.nchild; ++k) {
      const int ch = nd.child + k; const char c = trie_[ch].c; auto& Q = rows[d + 1];
      const float sk = c == '\'' ? p.quote : (d && path.back() == c) ? p.twin : (Vowel(c) ? p.skip_vowel : p.skip) + (d == 0 ? p.first : 0);
      Q[0] = R[0] + sk; float mn = Q[0];
      for (int j = 1; j <= m; ++j) {
        float cc = C(j - 1, c);
        if (j == 1 && d == 0 && cc > 2.5f) cc += p.first;
        float v = R[j - 1] + cc;
        v = std::min(v, R[j] + sk);
        float ex = extra[j];
        v = std::min(v, Q[j - 1] + ex);
        if (j > 1 && d > 0 && c != '\'') v = std::min(v, rows[d - 1][j - 2] + C(j - 2, c) + C(j - 1, path.back()) + p.swap + (d == 1 ? p.first : 0));
        if (gDe && j > 1) {   // ss → ß、ae・oe・ue → ä・ö・ü
          const char a = low[j - 2], b = low[j - 1];
          if ((c == '~' && a == 's' && b == 's') || (b == 'e' && ((c == '{' && a == 'a') || (c == '|' && a == 'o') || (c == '}' && a == 'u')))) v = std::min(v, R[j - 2] + p.dots);
        }
        Q[j] = v; mn = std::min(mn, v);
      }
      if (mn < limit) { path.push_back(c); self(self, ch, d + 1); path.pop_back(); }
    }
  };
  dfs(dfs, 0, 0);
  if (lit >= 0) { float d = 0; for (int i = 0; i < m; ++i) d += C(i, low[i]); add(lit, d, 0); }

  std::vector<std::pair<Cand, int>> v; v.reserve(best.size());
  const float dl = [&] { float d = 0; for (int i = 0; i < m; ++i) d += C(i, low[i]); return d; }();
  // 先に「出やすさ＋距離」で粗く絞り、つながりは残った分だけ調べる
  std::vector<std::pair<float, int>> rough;
  for (auto& [w, x] : best) rough.push_back({x.first + x.second * p.ahead + p.lm * uni_[w] * kUnit, w});
  // つながりの強い語は、単独では珍しくても残す
  size_t keep = std::min<size_t>(400, rough.size());
  std::nth_element(rough.begin(), rough.begin() + keep, rough.end());
  std::vector<int> pool; for (size_t i = 0; i < keep; ++i) pool.push_back(rough[i].second);
  if (ctx.h1 >= 0) if (auto* h = FindHead(bh_, ctx.h1, 0)) for (int i = 0; i < h->n; ++i) if (best.count(bid_[h->pos + i])) pool.push_back(bid_[h->pos + i]);
  if (lit >= 0) pool.push_back(lit);
  std::sort(pool.begin(), pool.end()); pool.erase(std::unique(pool.begin(), pool.end()), pool.end());
  for (int w : pool) {
    auto x = best[w]; float s = Lm(ctx, w), u = uni_[w] * kUnit;
    v.push_back({{Show(w, ctx), x.first + x.second * p.ahead + p.lm * s, u, s - u, x.first, x.second == 0}, w});
  }
  // ' を省いただけの形は、ほかのどの直し方よりも優先する
  int quote = -1;
  for (int w : pool) if (Contraction(words_[w])) {
    std::string a = words_[w]; a.erase(std::remove(a.begin(), a.end(), '\''), a.end());
    if (a == low) { quote = w; for (auto& x : v) if (x.second == w) x.first.score = -1; }
  }
  // 打った字で始まる語があるなら、それを先に並べる（wo で two、din で in を前に出さない）
  auto begins = [&](int w) { return words_[w].size() > low.size() && words_[w].compare(0, low.size(), low) == 0; };
  bool any = false; for (auto& x : v) if (begins(x.second) && uni_[x.second] * kUnit < 12.5f) any = true;
  if (any) for (auto& x : v) if (!begins(x.second) && x.second != quote) x.first.score += p.other;
  std::sort(v.begin(), v.end(), [](auto& a, auto& b) { return a.first.score < b.first.score; });

  // 自動修正: 打ったままの語より十分に良いときだけ直す
  const bool upper = Big(r.literal[0]);
  const bool midcap = upper && ctx.h1 != n_;
  std::vector<std::pair<float, int>> full;
  for (int w : pool) if (auto h = whole.find(w); h != whole.end()) full.push_back({h->second + p.lm * Lm(ctx, w), w});
  if (!camel && quote >= 0 && !(midcap && low[0] != 'i')) r.autocorrect = words_[quote][0] == 'i' ? disp_[quote] : words_[quote];
  else if (!camel && !full.empty()) do {
    const auto [score, w] = *std::min_element(full.begin(), full.end());
    if (w == lit) break;
    float own = dl + (lit >= 0 ? p.lm * Lm(ctx, lit) : Unknown(ctx, m));
    float mg = (lit >= 0 ? p.margin_known : p.margin_unknown) + (midcap ? (gDe ? p.margin_noun : p.margin_cap) : 0);   // ドイツ語は名詞がいつも大文字なので、名前とは限らない
    if (disp_[w].size() > 1 && Big(disp_[w][1])) mg += 5;  // NATO のような略語には、めったに直さない
    std::string a = words_[w]; a.erase(std::remove(a.begin(), a.end(), '\''), a.end());
    if (a == low) {  // ' を補うだけ。dont → don't は直すが、its・well・games のようにそれ自体よく使う語は触らない
      const bool rare = lit < 0 || (uni_[lit] - uni_[w]) * kUnit > p.apos;
      mg = rare ? 0.5f : 99.f;
      if (upper && low[0] != 'i' && midcap) mg += p.margin_cap;
    }
    else if (lit < 0 && m < 4) mg += p.brief * (4 - m);
    if (m == 1) mg = 99;
    if (comp || (lit < 0 && Ending(low, words_[w]))) mg = 99;   // 複合語と、語尾の変化は直さない
    if (own - score > mg) r.autocorrect = Show(w, ctx);
  } while (false);
  // 1字だけの語は a と I しかないので、隣のキーなら直す（U think → I think）
  if (!gDe && m == 1 && !strchr("aik", low[0])) for (const char* o : {"i", "a"}) {
    const int w = Find(o); if (w < 0 || C(0, *o) > 8.0f || std::fabs(t[0].x - K().x[*o - 'a']) > 1.6f || std::fabs(t[0].y - K().y[*o - 'a']) > 1.5f) continue;
    const float own = lit >= 0 ? p.lm * Lm(ctx, lit) : 12.0f;
    if (t[0].x >= 0 && own - std::min(C(0, *o), 4.0f) - p.lm * Lm(ctx, w) > 3.0f && !(midcap && *o == 'a')) { r.autocorrect = *o == 'i' ? "I" : "a"; break; }
  }
  // 打っている途中の普通の語（tomor → tomorrow）は分けない
  bool half = false; for (auto& x : v) if (begins(x.second) && uni_[x.second] * kUnit < 11.5f) half = true;
  // 辞書に混じっている inthe・onthe や、珍しい語（tome）も、分けたほうがずっと自然なら分ける
  const bool odd = lit >= 0 && uni_[lit] * kUnit > 13.0f && r.autocorrect.empty() && disp_[lit].empty();
  if (!gDe && (lit < 0 && !half || odd) && !mixed && quote < 0 && m >= 4) {
    float ss; int k; float single = odd ? p.lm * Lm(ctx, lit) + dl - 3.0f : Unknown(ctx, m) + dl - p.margin_unknown;
    for (auto& x : full) single = std::min(single, x.first);
    std::string sp = Split(ctx, t, low, cost, midcap, &ss, &k);
    if (!sp.empty() && ss + p.cut < single) { r.autocorrect = sp; r.split = true; }
  }
  if (lit >= 0 && r.autocorrect.empty() && !disp_[lit].empty() && !camel) r.autocorrect = disp_[lit];
  if (lit >= 0 && r.autocorrect.empty() && gDe && !upper && Show(lit, ctx) != low) r.autocorrect = Show(lit, ctx);
  if (comp == 2 && r.autocorrect.empty() && !upper) { r.autocorrect = low; r.autocorrect[0] = Up(low[0]); }
  if (upper && !r.autocorrect.empty()) r.autocorrect[0] = Up(r.autocorrect[0]);
  if (r.autocorrect == r.literal) r.autocorrect.clear();
  for (auto& [c, w] : v) {
    if ((int)r.cands.size() >= n) break;
    if (upper) c.word[0] = Up(c.word[0]);
    r.cands.push_back(c);
  }
  return r;
}

std::string Engine::Eval(const std::string& line) {
  const Lang lang(de_);
  std::vector<std::string> f(1);
  for (char c : line) if (c == '\t') f.emplace_back(); else f.back() += c;
  auto q = [](const std::string& s) { std::string r = "\""; for (char c : s) { if (c == '"' || c == '\\') r += '\\'; r += c; } return r + "\""; };
  auto list = [&](const std::vector<Cand>& v) {
    std::string s = "["; char b[96];
    for (auto& c : v) { if (s.size() > 1) s += ","; snprintf(b, sizeof b, ",%.2f,%.2f,%.2f,%.2f,%d]", c.score, c.freq, c.link, c.dist, c.complete); s += "[" + q(c.word) + b; }
    return s + "]";
  };
  if (f[0] == "set" && f.size() > 2) {
    std::map<std::string, float*> m = {{"sigma", &p.sigma}, {"sub_cap", &p.sub_cap}, {"skip", &p.skip}, {"extra", &p.extra}, {"swap", &p.swap}, {"first", &p.first}, {"ahead", &p.ahead}, {"lm", &p.lm}, {"oov", &p.oov}, {"oov_len", &p.oov_len}, {"margin_known", &p.margin_known}, {"margin_unknown", &p.margin_unknown}, {"margin_cap", &p.margin_cap}, {"apos", &p.apos}, {"brief", &p.brief}, {"other", &p.other}, {"gap", &p.gap}, {"cut", &p.cut}, {"dots", &p.dots}, {"margin_noun", &p.margin_noun}, {"far", &p.far}, {"slip", &p.slip}, {"more", &p.more}, {"alike", &p.alike}, {"skip_vowel", &p.skip_vowel}, {"twin", &p.twin}, {"quote", &p.quote}, {"oov_long", &p.oov_long}};
    if (!m.count(f[1])) return "{\"error\":\"param\"}";
    *m[f[1]] = strtof(f[2].c_str(), nullptr); return "{}";
  }
  if (f[0] == "next") return "{\"next\":" + list(Next(f.size() > 1 ? f[1] : "", 16)) + "}";
  if (f[0] == "tap" && f.size() > 3) {  // tap 前の文章 打った字 位置の列（x y をキー幅の単位で。位置のない字は -1 -1）
    std::vector<Touch> t; std::stringstream ss(f[3]);
    for (char c : f[2]) { float x = -1, y = -1; ss >> x >> y; t.push_back({x, y, c}); }
    Result r = Suggest(f[1], t, 12);
    return "{\"known\":" + std::string(r.literal_known ? "true" : "false") + ",\"auto\":" + q(r.autocorrect) + ",\"cands\":" + list(r.cands) + "}";
  }
  if ((f[0] == "word" || f[0] == "touch") && f.size() > 2) {
    std::vector<Touch> t;
    if (f[0] == "word") t = Centers(f[2]);
    else {  // x,y の列。先頭の字を大文字にするときは 4 列目に 1
      std::stringstream ss(f[2]); float x, y; char k;
      while (ss >> x >> k >> y) { t.push_back({x, y, KeyAt(x, y)}); ss >> k; }
      if (f.size() > 3 && f[3] == "1" && !t.empty()) t[0].c = Up(t[0].c);
    }
    Result r = Suggest(f[1], t, 12);
    return "{\"literal\":" + q(r.literal) + ",\"known\":" + (r.literal_known ? "true" : "false") + ",\"auto\":" + q(r.autocorrect) + ",\"cands\":" + list(r.cands) + "}";
  }
  if (f[0] == "join" && f.size() > 3) return "{\"join\":" + q(Join(f[1], f[2], f[3])) + "}";
  if (f[0] == "lm" && f.size() > 2) {  // 前の文章の後に、その語が来る出にくさ
    const int w = Find(Lower(f[2])); char b[32]; snprintf(b, sizeof b, "{\"lm\":%.2f}", w < 0 ? 99.f : Lm(Context(f[1]), w)); return b;
  }
  if (f[0] == "known" && f.size() > 1) return Known(f[1]) ? "true" : "false";
  return "{\"error\":\"unknown\"}";
}
}  // namespace en
