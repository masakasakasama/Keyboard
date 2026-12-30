// 言葉の芯どうしの相性の表を作る。 build_stem <N-gramのフォルダ（2gm〜4gm の .xz）> <mozcのdictionary_oss> <出力> <下限> <決め手の下限> [<出力> …]…
// 「熱く て 飲め」→ 熱〜飲 のように、間のひらがなの言葉と活用を外して数える。値は log(実際の回数 / たまたま一緒に出るはずの回数)。
// 効き目 = 回数 × |値と、表に無いときの見積もりとの差|。これが下限より小さいものは捨てる。
// 同じ読みの別の芯（熱・暑・厚）がいて、この組が選ぶ決め手になりうるものは、低いほうの「決め手の下限」を使う
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <filesystem>
#include <mutex>
#include <thread>
#include <unordered_map>
#include "word_lm.h"
using namespace mozc::wlm; using std::string; using std::vector;
static bool Hira(std::string_view s) { for (size_t i = 0; i < s.size(); i += 3) { if (i + 2 >= s.size() || (s[i] & 0xF0) != 0xE0) return false; const uint32_t c = (s[i] & 15) << 12 | (s[i + 1] & 63) << 6 | (s[i + 2] & 63); if (c < 0x3041 || c > 0x3096) return false; } return !s.empty(); }
struct P { uint64_t a, b; };
struct H { size_t operator()(const P& p) const { return Key(p.a, p.b); } }; struct Q { bool operator()(const P& x, const P& y) const { return x.a == y.a && x.b == y.b; } };
int main(int argc, char** argv) {
  vector<string> fs; for (auto& p : std::filesystem::directory_iterator(argv[1])) { auto n = p.path().filename().string(); if (n.ends_with(".xz") && n[0] >= '2' && n[0] <= '4') fs.push_back(p.path()); }
  std::unordered_map<P, uint64_t, H, Q> all[4]; std::mutex mu[4];
  std::atomic<size_t> at{0}; vector<std::thread> t;
  for (int k = 0; k < 4; ++k) t.emplace_back([&] { for (size_t i; (i = at++) < fs.size();) {
    char l[4096]; std::unordered_map<P, uint64_t, H, Q> m; FILE* f = popen(("xz -dc " + fs[i]).c_str(), "r");
    while (fgets(l, sizeof l, f)) {
      char* e = strchr(l, '\t'); if (!e) continue; *e = 0; const uint64_t n = atoll(e + 1);
      std::string_view w[4]; int k = 0; for (char* s = l; s && k < 4;) { char* x = strchr(s, ' '); w[k++] = x ? std::string_view(s, x - s) : std::string_view(s); s = x ? x + 1 : nullptr; }
      bool ok = true; for (int j = 1; j + 1 < k; ++j) ok = ok && Hira(w[j]); if (!ok) continue;
      const auto a = LastStem(w[0]), b = FirstStem(w[k - 1]); if (a.empty() || b.empty() || a.size() > 24 || b.size() > 24) continue;
      m[{Mix(kSeed, a), Mix(kSeed, b)}] += n;
    } pclose(f);
    for (int z = 0; z < 4; ++z) { std::lock_guard<std::mutex> g(mu[z]); for (auto& [p, n] : m) if ((p.a >> 7 & 3) == static_cast<uint64_t>(z)) all[z][p] += n; } } });
  for (auto& x : t) x.join();
  std::unordered_map<uint64_t, double> L, R; double T = 0; size_t np = 0; for (auto& m : all) for (auto& [p, n] : m) { L[p.a] += n; R[p.b] += n; T += n; ++np; }
  printf("組 %zu 左 %zu 右 %zu 総数 %.3g\n", np, L.size(), R.size(), T); fflush(stdout);
  // 同じ読みになる芯
  std::unordered_map<uint64_t, vector<uint64_t>> same;
  { std::unordered_map<string, vector<uint64_t>> by; char l[4096];
    for (int i = 0; i < 10; ++i) { FILE* f = fopen((string(argv[2]) + "/dictionary0" + char('0' + i) + ".txt").c_str(), "r"); if (!f) { perror("dictionary"); return 1; }
      while (fgets(l, sizeof l, f)) { char* p[5]; char* s = l; int k = 0; for (; k < 5 && s; ++k) { p[k] = s; s = strpbrk(s, "\t\n"); if (s) *s++ = 0; } if (k < 5 || atoi(p[3]) > 8000) continue; const auto v = FirstStem(p[4]); if (v.empty()) continue; const uint64_t h = Mix(kSeed, v); if (!L.count(h) && !R.count(h)) continue; auto& x = by[p[0]]; if (std::find(x.begin(), x.end(), h) == x.end()) x.push_back(h); } fclose(f); }
    for (auto& [k, v] : by) if (v.size() > 1) for (auto a : v) for (auto b : v) if (a != b) same[a].push_back(b);
    for (auto& [k, v] : same) { std::sort(v.begin(), v.end()); v.erase(std::unique(v.begin(), v.end()), v.end()); } }
  auto num = [&](uint64_t a, uint64_t b) { auto& m = all[a >> 7 & 3]; auto i = m.find({a, b}); return i == m.end() ? 40. : double(i->second); };
  auto get = [](auto& m, uint64_t k) { auto i = m.find(k); return i == m.end() ? 0. : i->second; };
  // もともと多い芯が順当に多いだけなら、組が無くても選べる。そうでないときが決め手
  auto Key2 = [&](uint64_t a, uint64_t b, double n) {
    if (auto i = same.find(b); i != same.end()) for (auto x : i->second) { const double o = get(R, x); if (o < 1) continue; const double m = num(a, x); if ((n > m && R[b] < o * 3) || (n < m && R[b] * 3 > o)) return true; }
    if (auto i = same.find(a); i != same.end()) for (auto x : i->second) { const double o = get(L, x); if (o < 1) continue; const double m = num(x, b); if ((n > m && L[a] < o * 3) || (n < m && L[a] * 3 > o)) return true; }
    return false; };
  auto q = [](double x) { return static_cast<int8_t>(std::clamp<long>(std::lround(x * kStep / 3) * 3, -99, 99)); };
  for (int k = 3; k + 2 < argc; k += 3) {
    struct O { uint64_t key; int8_t v; }; vector<O> out; const double M = atof(argv[k + 1]), M2 = atof(argv[k + 2]); std::unordered_map<uint64_t, char> ul, ur;
    for (auto& m : all) for (auto& [p, n] : m) { const double e = L[p.a] * R[p.b] / T, r = std::log(n / e), no = std::clamp(std::log(50 / e), -3., 0.); const double z = std::fabs(std::min(r, 5.) - no) * n; if (z < M2 || (z < M && !Key2(p.a, p.b, n))) continue; out.push_back({Key(p.a, p.b), q(r)}); }
    const size_t n2 = out.size(); for (auto& [w, n] : L) if (n >= 2000) out.push_back({Key(w, 0), q(std::log(n / T) + 10)}); for (auto& [w, n] : R) if (n >= 2000) out.push_back({Key(0, w), q(std::log(n / T) + 10)});
    uint32_t bits = 10; while ((out.size() >> bits) > 16) ++bits;
    std::sort(out.begin(), out.end(), [&](const O& a, const O& b) { const uint64_t x = a.key >> (64 - bits), y = b.key >> (64 - bits); return x != y ? x < y : (a.key & 0xFFFF) < (b.key & 0xFFFF); });
    vector<uint32_t> st((size_t{1} << bits) + 1); for (auto& o : out) ++st[(o.key >> (64 - bits)) + 1]; for (size_t i = 1; i < st.size(); ++i) st[i] += st[i - 1];
    uint32_t h[4] = {kMagic, bits, static_cast<uint32_t>(out.size()), 0}; const float lt = std::log(T); memcpy(h + 3, &lt, 4);
    FILE* f = fopen(argv[k], "wb"); fwrite(h, 4, 4, f); fwrite(st.data(), 4, st.size(), f); for (auto& o : out) { const uint16_t x = o.key & 0xFFFF; fwrite(&x, 2, 1, f); } for (auto& o : out) fwrite(&o.v, 1, 1, f); fclose(f);
    printf("%s %zu 件（組 %zu） %.1f MB\n", argv[k], out.size(), n2, (16 + st.size() * 4 + out.size() * 3) / 1e6); fflush(stdout);
  }
}
