// 言葉のつながりの表を作る。 build_wlm <N-gramのフォルダ（1gm・2gm・3gm の .xz）> <mozcのdictionary_oss> <出力> <下限2> <下限3> <同音語の下限2> <同音語の下限3> [<出力> …]…
// 効き目 = 回数 × |短い並びからの見積もりとの差（自然対数）|。小さいものは捨てる。
// 同じ読みの別の言葉がいて、この組の有無で選ばれる言葉が変わる（変わりそうな）ものは、低いほうの下限（同音語の下限）を使う
// 値は log( 前の1〜2語の後に来る割合 / ふだんの割合 )。表に無い組のために、前の語ごとの補正（残りの割合）も持つ。
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <filesystem>
#include <thread>
#include <unordered_map>
#include "word_lm.h"
using namespace mozc::wlm; using std::string; using std::vector;
struct E { uint64_t c, l, w; uint32_t n; };   // 前の1〜2語（つないだ字）、直前の1語、次の語、回数
template <class F> void Par(size_t n, F f) { std::atomic<size_t> at{0}; vector<std::thread> t; for (int k = 0; k < 4; ++k) t.emplace_back([&] { for (size_t i; (i = at++) < n;) f(i); }); for (auto& x : t) x.join(); }
static bool Ok(std::string_view s) {   // かな・漢字・句読点・？！だけの言葉
  for (size_t i = 0; i < s.size(); i += 3) {
    if ((s[i] & 0xF0) != 0xE0 || i + 2 >= s.size()) return false;
    const uint32_t c = (s[i] & 15) << 12 | (s[i + 1] & 63) << 6 | (s[i + 2] & 63);
    if (!((c >= 0x3041 && c <= 0x3096) || (c >= 0x30A1 && c <= 0x30FC) || (c >= 0x4E00 && c <= 0x9FFF) || c == 0x3005 || c == 0x3001 || c == 0x3002 || c == 0xFF1F || c == 0xFF01)) return false;
  }
  return !s.empty();
}
int main(int argc, char** argv) {
  const string dir = argv[1];
  std::unordered_map<uint64_t, uint64_t> uni; double N = 0; char buf[4096];
  { FILE* f = popen(("xz -dc " + dir + "/1gm-0000.xz").c_str(), "r");
    while (fgets(buf, sizeof buf, f)) { char* t = strchr(buf, '\t'); if (!t) continue; *t = 0; const uint64_t n = atoll(t + 1); if (!strcmp(buf, "<S>")) { uni[Mix(kSeed, "\x02")] = n; continue; } N += n; if (Ok(buf) && strlen(buf) <= 36) uni[Mix(kSeed, buf)] += n; } pclose(f); }
  vector<string> fs; for (auto& p : std::filesystem::directory_iterator(dir)) { auto n = p.path().filename().string(); if (n.ends_with(".xz") && (n[0] == '2' || n[0] == '3')) fs.push_back(p.path()); }
  vector<vector<E>> p2(fs.size()), p3(fs.size());
  Par(fs.size(), [&](size_t i) {
    char l[4096]; FILE* f = popen(("xz -dc " + fs[i]).c_str(), "r");
    while (fgets(l, sizeof l, f)) {
      char* t = strchr(l, '\t'); if (!t) continue; *t = 0; const uint32_t n = std::min<uint64_t>(atoll(t + 1), 4000000000u);
      std::string_view w[3]; int k = 0; for (char* s = l; s && k < 3;) { char* e = strchr(s, ' '); w[k++] = e ? std::string_view(s, e - s) : std::string_view(s); s = e ? e + 1 : nullptr; }
      bool ok = Ok(w[k - 1]); for (int j = 0; j + 1 < k; ++j) { if (j == 0 && w[j] == "<S>") w[j] = "\x02"; else ok &= Ok(w[j]); }
      if (!ok) continue;
      const uint64_t b = Mix(kSeed, w[k - 1]), a = Mix(kSeed, w[k - 2]);
      if (k == 2) p2[i].push_back({a, a, b, n}); else p3[i].push_back({Mix(Mix(kSeed, w[0]), w[1]), a, b, n});
    } pclose(f); });
  vector<E> b2, b3; for (auto& p : p2) { b2.insert(b2.end(), p.begin(), p.end()); vector<E>().swap(p); } for (auto& p : p3) { b3.insert(b3.end(), p.begin(), p.end()); vector<E>().swap(p); }
  printf("2語 %zu 3語 %zu 語 %zu\n", b2.size(), b3.size(), uni.size()); fflush(stdout);
  // 切れ目だけが違う同じ並び（なっ｜て｜いる と な｜って｜いる）は1つに合わせる。直前の1語は、多いほうのもの
  { std::sort(b3.begin(), b3.end(), [](const E& x, const E& y) { return x.c != y.c ? x.c < y.c : x.w != y.w ? x.w < y.w : x.n > y.n; });
    size_t k = 0; for (size_t i = 0; i < b3.size(); ++i) { if (k && b3[k - 1].c == b3[i].c && b3[k - 1].w == b3[i].w) b3[k - 1].n = std::min<uint64_t>(uint64_t{b3[k - 1].n} + b3[i].n, 4000000000u); else b3[k++] = b3[i]; }
    printf("合わせた並び %zu\n", b3.size() - k); b3.resize(k); }
  // 読みが同じ言葉
  std::unordered_map<uint64_t, vector<int>> group; vector<vector<uint64_t>> member;
  { std::unordered_map<string, vector<std::pair<int, uint64_t>>> by; std::unordered_map<uint64_t, int> best;
    for (int i = 0; i < 10; ++i) { FILE* f = fopen((string(argv[2]) + "/dictionary0" + char('0' + i) + ".txt").c_str(), "r"); if (!f) { perror("dictionary"); return 1; }
      while (fgets(buf, sizeof buf, f)) { char* p[5]; char* s = buf; int k = 0; for (; k < 5 && s; ++k) { p[k] = s; s = strpbrk(s, "\t\n"); if (s) *s++ = 0; } if (k < 5) continue; const uint64_t w = Mix(kSeed, p[4]); if (!uni.count(w)) continue; const int c = atoi(p[3]); by[p[0]].push_back({c, w}); auto [it, in] = best.try_emplace(w, c); if (!in) it->second = std::min(it->second, c); } fclose(f); }
    for (auto& [k, v] : by) { vector<uint64_t> m; for (auto& [c, w] : v) if (c <= best[w] + 2500 && std::find(m.begin(), m.end(), w) == m.end()) m.push_back(w); if (m.size() < 2) continue; std::sort(m.begin(), m.end(), [&](uint64_t a, uint64_t b) { return uni[a] > uni[b]; }); if (m.size() > 16) m.resize(16); for (auto w : m) group[w].push_back(member.size()); member.push_back(m); } }
  auto lU = [&](uint64_t w) { return std::log(uni[w] / N); };
  std::unordered_map<uint64_t, uint64_t> c2; for (auto& e : b3) c2[e.c] += e.n;   // 前の2語の回数。続きがある分の合計なので、実際より少なめ
  std::unordered_map<uint64_t, float> all2, all3; all2.reserve(b2.size()); all3.reserve(b3.size());
  { const double D = 40; for (auto& e : b2) { auto u = uni.find(e.w), c = uni.find(e.c); if (u != uni.end() && c != uni.end()) all2[Key(e.c, e.w)] = std::log((e.n - D) / std::max<double>(c->second, e.n) / (u->second / N)); }
    for (auto& e : b3) { auto u = uni.find(e.w); if (u != uni.end()) all3[Key(e.c, e.w)] = std::log((e.n - D) / (c2[e.c] * 1.15) / (u->second / N)); } }
  // この組があるかないかで、同じ読みの言葉の順番が変わりそうか。r＝この組の値、lo＝無いときの値
  auto Critical = [&](const E& e, double r, double lo, double none, bool three) {
    auto g = group.find(e.w); if (g == group.end()) return false; const double u = lU(e.w);
    for (int i : g->second) for (uint64_t x : member[i]) { if (x == e.w) continue; double v = none; if (three) { auto f = all3.find(Key(e.c, x)); if (f != all3.end()) v = f->second; else { f = all2.find(Key(e.l, x)); v += f != all2.end() ? f->second : -1; } } else { auto f = all2.find(Key(e.c, x)); if (f != all2.end()) v = f->second; }
      v += lU(x); const double d0 = u + lo - v, d1 = u + r - v; if ((d0 < 1.5) != (d1 < 1.5) || (d0 < -.5) != (d1 < -.5)) return true; }
    return false; };
  for (int a = 3; a + 4 < argc; a += 5) {
  const double T2 = atof(argv[a + 1]), T3 = atof(argv[a + 2]), H2 = atof(argv[a + 3]), H3 = atof(argv[a + 4]);
  struct O { uint64_t key; int8_t v; }; vector<O> out; auto q = [](double x) { return static_cast<int8_t>(std::clamp<long>(std::lround(x * kStep / 3) * 3, -99, 99)); };   // 3/8 刻み
  struct S { double p = 0, low = 0; }; const double D = 40;
  std::unordered_map<uint64_t, float> r2; r2.reserve(b2.size() * 1.3); std::unordered_map<uint64_t, S> s1, s2; std::unordered_map<uint64_t, float> w1;
  // 2語。残した組だけで割合を計算し、捨てた分は補正に回す
  auto U = [&](uint64_t w) { auto i = uni.find(w); return i == uni.end() ? 0. : i->second / N; };
  for (auto& e : b2) { const double u = U(e.w); auto c = uni.find(e.c); if (u <= 0 || c == uni.end()) continue; const double p = (e.n - D) / std::max<double>(c->second, e.n), r = std::log(p / u); { const double k = std::fabs(r) * e.n; if (k < H2 || (k < T2 && !Critical(e, r, -1, -1, false))) continue; } auto& s = s1[e.c]; s.p += p; s.low += u; r2[Key(e.c, e.w)] = r; out.push_back({Key(e.c, e.w), q(r)}); }
  for (auto& [c, s] : s1) { const double b = std::log(std::max(.02, 1 - s.p) / std::max(.02, 1 - s.low)); w1[c] = b; out.push_back({Key(c, 0), q(b)}); }
  const size_t n2 = out.size();
  for (auto& e : b3) {
    const double u = U(e.w); if (u <= 0) continue; const double p = (e.n - D) / (c2[e.c] * 1.15); const double r = std::log(p / u);
    auto i = r2.find(Key(e.l, e.w)); auto b = w1.find(e.l); const double lo = i != r2.end() ? i->second : b != w1.end() ? b->second : 0;
    auto& s = s2[e.c]; { const double k = std::fabs(r - lo) * e.n; if (k < H3 || (k < T3 && !Critical(e, r, lo, -.3, true))) continue; }
    s.p += p; s.low += u * std::exp(lo); out.push_back({Key(e.c, e.w), q(r)});
  }
  size_t nb = 0; for (auto& [c, s] : s2) if (s.p > 0) { const double b = std::log(std::clamp(1 - s.p, .02, 1.) / std::clamp(1 - s.low, .02, 1.)); out.push_back({Key(c, 0), q(b)}); ++nb; }
  for (auto& [w, n] : uni) if (n >= 2000) out.push_back({Key(0, w), q(std::log(double(n)) - 14)});
  std::stable_sort(out.begin(), out.end(), [](const O& a, const O& b) { return a.key < b.key; }); out.erase(std::unique(out.begin(), out.end(), [](const O& a, const O& b) { return a.key == b.key; }), out.end());
  uint32_t bits = 10; while ((out.size() >> bits) > 16) ++bits;
  std::stable_sort(out.begin(), out.end(), [&](const O& a, const O& b) { const uint64_t x = a.key >> (64 - bits), y = b.key >> (64 - bits); return x != y ? x < y : (a.key & 0xFFFF) < (b.key & 0xFFFF); });   // 縮めやすい並び
  vector<uint32_t> st((size_t{1} << bits) + 1); for (auto& o : out) ++st[(o.key >> (64 - bits)) + 1]; for (size_t i = 1; i < st.size(); ++i) st[i] += st[i - 1];
  const uint32_t h[4] = {kMagic, bits, static_cast<uint32_t>(out.size()), 0}; FILE* f = fopen(argv[a], "wb"); fwrite(h, 4, 4, f); fwrite(st.data(), 4, st.size(), f); for (auto& o : out) { const uint16_t t = o.key & 0xFFFF; fwrite(&t, 2, 1, f); } for (auto& o : out) fwrite(&o.v, 1, 1, f); fclose(f);
  printf("%zu 件（2語 %zu・3語の前 %zu） %.1f MB\n", out.size(), n2, nb, (16 + st.size() * 4 + out.size() * 3) / 1e6); fflush(stdout);
  }
}
