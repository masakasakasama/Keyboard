// 日本語ウェブコーパス2010 の形態素 N-gram（頻度99以上。1gm・2gm・3gm の .xz）から、「直前の1〜2語の後に来やすい語」の表を作る。
//   build_rank <N-gramのフォルダ> <出力> <2語の回数の下限> <3語の回数の下限> <つながりの強さの下限>
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <filesystem>
#include <string>
#include <thread>
#include <unordered_map>
#include <vector>
#include "kbd/rank.h"
using namespace kbd;
struct E { uint64_t a, b, key; uint64_t n; };
static bool Ja(std::string_view s) {
  for (size_t i = 0; i < s.size(); i += 3) {
    if ((s[i] & 0xF0) != 0xE0 || i + 2 >= s.size()) return false;
    const uint32_t c = (s[i] & 15) << 12 | (s[i + 1] & 63) << 6 | (s[i + 2] & 63);
    if (!((c >= 0x3041 && c <= 0x3096) || (c >= 0x30A1 && c <= 0x30FC) || (c >= 0x4E00 && c <= 0x9FFF) || c == 0x3005)) return false;
  }
  return !s.empty();
}
int main(int argc, char** argv) {
  const std::string dir = argv[1]; const uint64_t min2 = atoll(argv[3]), min3 = atoll(argv[4]); const double minp = atof(argv[5]);
  std::vector<std::string> fs;
  for (auto& p : std::filesystem::directory_iterator(dir)) { auto n = p.path().filename().string(); if (n.ends_with(".xz") && (n[0] == '2' || n[0] == '3')) fs.push_back(p.path()); }
  std::sort(fs.begin(), fs.end());
  std::unordered_map<uint64_t, uint64_t> uni; double total = 0; std::vector<std::pair<uint64_t, uint64_t>> words;
  char buf[4096];
  { FILE* f = popen(("xz -dc " + dir + "/1gm-0000.xz").c_str(), "r");
    while (fgets(buf, sizeof buf, f)) { char* t = strchr(buf, '\t'); if (!t) continue; *t = 0; const uint64_t n = atoll(t + 1); total += n; if (Ja(buf) && strlen(buf) <= 24) { uni[Mix(0, buf)] = n; words.push_back({PairKey("", buf), n}); } }
    pclose(f); }
  std::vector<std::vector<E>> part(fs.size()); std::atomic<size_t> next{0};
  auto work = [&] { for (size_t i; (i = next++) < fs.size();) {
    char l[4096]; FILE* f = popen(("xz -dc " + fs[i]).c_str(), "r");
    while (fgets(l, sizeof l, f)) {
      char* t = strchr(l, '\t'); if (!t) continue; *t = 0; const uint64_t n = atoll(t + 1);
      char* s = strrchr(l, ' '); if (!s) continue; *s = 0; std::string_view b(s + 1); std::string a; bool two = false;
      for (char* p = l; *p; ++p) if (*p == ' ') two = true; else a += *p;
      if (a.size() > 30 || b.size() > 24 || !Ja(b) || !Ja(a)) continue;
      part[i].push_back({Mix(two ? 2 : 1, a), Mix(0, b), PairKey(a, b), n});
    }
    pclose(f); } };
  std::vector<std::thread> th; for (int i = 0; i < 4; ++i) th.emplace_back(work); for (auto& t : th) t.join();
  std::vector<E> all; for (auto& p : part) { all.insert(all.end(), p.begin(), p.end()); std::vector<E>().swap(p); }
  std::unordered_map<uint64_t, uint64_t> ca; for (auto& e : all) ca[e.a] += e.n;
  std::unordered_map<uint64_t, bool> two;  // 直前が2語か
  struct O { uint64_t key; uint8_t v; }; std::vector<O> out;
  size_t n2 = 0, n3 = 0;
  for (auto& e : all) {
    auto u = uni.find(e.b); if (u == uni.end()) continue;
    const double p = std::log(double(e.n) / ca[e.a]) - std::log(u->second / total);
    if (e.n < min2 || p < minp) continue;
    out.push_back({e.key, uint8_t(std::clamp<int>(std::lround(p * 2), 0, 15))});
  }
  (void)min3; (void)n2; (void)n3;
  for (auto& [k, n] : words) if (n >= 1500) out.push_back({k, uint8_t(std::clamp<int>(std::lround(std::log(double(n)) - 7), 0, 15))});
  std::sort(out.begin(), out.end(), [](const O& a, const O& b) { return a.key != b.key ? a.key < b.key : a.v > b.v; });
  out.erase(std::unique(out.begin(), out.end(), [](const O& a, const O& b) { return a.key == b.key; }), out.end());
  int bits = 10; while ((out.size() >> bits) > 24) ++bits;
  std::vector<uint8_t> cnt(1u << bits), val((out.size() + 1) / 2); std::vector<uint16_t> tag; std::vector<uint32_t> ix;
  for (size_t i = 0; i < out.size(); ++i) { if (++cnt[out[i].key >> (64 - bits)] == 255) { fprintf(stderr, "あふれ\n"); return 1; } tag.push_back(out[i].key & 0xFFFF); val[i / 2] |= out[i].v << (i % 2 * 4); }
  const uint32_t h[3] = {0x314B4E52, uint32_t(bits), uint32_t(out.size())};
  FILE* f = fopen(argv[2], "wb"); fwrite(h, 4, 3, f); fwrite(cnt.data(), 1, cnt.size(), f); fwrite(tag.data(), 2, tag.size(), f); fwrite(val.data(), 1, val.size(), f); fclose(f);
  printf("%zu 件 / 元 %zu\n", out.size(), all.size());
}
