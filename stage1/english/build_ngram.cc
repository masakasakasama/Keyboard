// 英語の言葉のつながりを数え直す: build_ngram 元.lm 出力.lm 名前=値,... 文ファイル...
// 語彙・大文字の形・単語だけの出やすさは「元.lm」（build_lm.py + add_words.py）のまま使い、1〜3語前からのつながりだけを作り直す。
// 文ファイルは「種類 TAB 文」。種類ごとに重みを変える（W Wikipedia / M S 予約の会話 / E EWT / T Tatoeba / Q Wikiquote / R Wikipedia の質問コーナー）。
// 数え方は Kneser-Ney（短いほうのつながりは、いくつの違う前の語に続いたかで数える）。
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <iostream>
#include <map>
#include <parallel/algorithm>
#include <sstream>
#include <string>
#include <unordered_map>
#include <vector>
using namespace std;
struct G { uint32_t k[4]; float v, raw; };   // k は古い語から。使わない所は 0
static bool lessk(const G& a, const G& b) { return lexicographical_compare(a.k, a.k + 4, b.k, b.k + 4); }
static void merge(vector<G>& g) { __gnu_parallel::sort(g.begin(), g.end(), lessk); size_t o = 0; for (size_t i = 0; i < g.size(); ++i) if (o && !memcmp(g[o - 1].k, g[i].k, 16)) { g[o - 1].v += g[i].v; g[o - 1].raw += g[i].raw; } else g[o++] = g[i]; g.resize(o); }
int main(int c, char** v) {
  map<string, float> P = {{"W", .3f}, {"M", .2f}, {"S", .1f}, {"E", 6}, {"T", 3}, {"Q", 1}, {"R", 1}, {"kn", 1}, {"comma", 1}, {"m2", 2}, {"m3", 2.5f}, {"m4", 3}, {"d2", .7f}, {"d3", .8f}, {"d4", .9f}, {"n", 4}, {"cut", 0}, {"de", 0}};
  { stringstream ss(v[3]); string kv; while (getline(ss, kv, ',')) { auto i = kv.find('='); P.at(kv.substr(0, i)) = stof(kv.substr(i + 1)); } }
  // de=1: ドイツ語。ä ö ü ß は { | } ~ に置き換えてある（build_de.py）
  const bool de = P["de"] > 0; auto alpha = [&](char x) { return !(x & 0x80) && (isalpha((unsigned char)x) || (de && (strchr("{|}~[\\]^", x) && x))); }; auto lower = [&](char x) { return de && x >= '[' && x <= '^' ? char(x + 32) : (char)tolower((unsigned char)x); };
  ifstream f(v[1], ios::binary); stringstream fs; fs << f.rdbuf(); const string b = fs.str(); const char* q = b.data() + 8;
  auto u32 = [&] { uint32_t x; memcpy(&x, q, 4); q += 4; return x; };
  const uint32_t n = u32(); for (int i = 0; i < 4; ++i) u32(); const uint32_t bl = u32(); const char* blob = q;
  unordered_map<string, uint32_t> id; { const char* e = q + bl; uint32_t i = 0; while (q < e) { string w = q; q += w.size() + 1; q += strlen(q) + 1; id[w] = i++; } }
  const string uni(q, n * 2); const uint32_t S = n, NO = ~0u;
  const int N = P["n"]; vector<G> g[5];
  for (int a = 4; a < c; ++a) { ifstream in(v[a]); for (string l; getline(in, l);) {
    const float w = P.at(l.substr(0, 1)); if (w <= 0) continue; vector<uint32_t> h{S}; size_t i = 2; const size_t m = l.size();
    while (i < m) {
      const char x = l[i];
      if (isspace((unsigned char)x)) { ++i; continue; }
      if (strchr(".!?;:", x)) { h = {S}; ++i; continue; }
      if (strchr(",()\"", x)) { if (!P["comma"] || x != ',') h.clear(); ++i; continue; }
      if (!alpha(x)) { while (i < m && !isspace((unsigned char)l[i])) ++i; h.clear(); continue; }
      string t; while (i < m && (alpha(l[i]) || (l[i] == '\'' && i + 1 < m && alpha(l[i + 1])))) t += lower(l[i++]);
      auto it = id.find(t); if (it == id.end()) { h.clear(); continue; }
      const int top = l[0] == 'W' ? min(N, 3) : N;
      for (int k = 1; k < top && k <= (int)h.size(); ++k) { G e{{0, 0, 0, 0}, w, 1}; for (int j = 0; j < k; ++j) e.k[j] = h[h.size() - k + j]; e.k[k] = it->second; g[k + 1].push_back(e); }
      h.push_back(it->second); if (h.size() > 3) h.erase(h.begin());
    }
  } }
  for (int k = 2; k <= N; ++k) { merge(g[k]); fprintf(stderr, "%d語 %zu\n", k, g[k].size()); }
  // 短いほうは、長いほうの種類の数で数え直す。文の始めから数えたものは、前が無いのでそのまま
  vector<G> cnt[5]; for (int k = 2; k <= N; ++k) cnt[k] = g[k];
  if (P["kn"] > 0) for (int k = N - 1; k >= 2; --k) {
    vector<G> r; r.reserve(g[k + 1].size());
    for (auto& e : g[k + 1]) { G x{{0, 0, 0, 0}, min(e.v, 1.0f), 0}; for (int j = 0; j < k; ++j) x.k[j] = e.k[j + 1]; r.push_back(x); }
    for (auto& e : g[k]) { G x = e; x.v = e.k[0] == S ? e.v : 0; x.raw = e.raw; r.push_back(x); }
    merge(r); for (auto& e : r) if (e.v == 0) e.v = min(e.raw, .3f); cnt[k] = move(r);
  }
  auto cost = [](double x) { return (uint16_t)min(65535.0, max(0.0, round(-500 * log(x)))); };
  ofstream o(v[2], ios::binary); { char h[8] = {'E', 'N', 'L', 'M', N > 3 ? '3' : '2', de ? 'G' : '\0', 0, 0}; o.write(h, 8); } auto w32 = [&](uint32_t x) { o.write((char*)&x, 4); };
  struct H { uint32_t a, b, c, pos; uint16_t n, bo; }; vector<H> hd[5]; vector<uint32_t> ids[5]; vector<uint16_t> cs[5];
  vector<float> low;   // ひとつ短いつながりでの割合（cnt[k-1] と同じ並び）
  for (int k = 2; k <= N; ++k) {
    vector<float> pr(cnt[k].size());
    const float cut = P["cut"], mn = P["m" + to_string(k)], D = P["d" + to_string(k)]; auto& G_ = cnt[k]; auto& R = g[k]; size_t ri = 0;
    for (size_t i = 0; i < G_.size();) {
      size_t j = i; double tot = 0; while (j < G_.size() && !memcmp(G_[j].k, G_[i].k, 4 * (k - 1))) tot += G_[j++].v;
      for (size_t x = i; x < j; ++x) pr[x] = G_[x].v / tot;
      H h{G_[i].k[0], k > 2 ? G_[i].k[1] : 0, k > 3 ? G_[i].k[2] : 0, (uint32_t)ids[k].size(), 0, 0}; double kept = 0;
      for (size_t x = i; x < j; ++x) {
        while (ri < R.size() && lessk(R[ri], G_[x])) ++ri;
        const float seen = ri < R.size() && !memcmp(R[ri].k, G_[x].k, 16) ? R[ri].v : 0;   // 残すかどうかは、本当に出た回数で決める
        if (seen < mn || h.n == 65535) continue;
        const double p = (G_[x].v - D * min(1.f, G_[x].v)) / tot; if (p <= 1e-7) continue;
        // ひとつ短いつながりだけでも当てられるものは捨てる（回数 × 当たりやすさの差）
        if (k > 2 && P["cut"] > 0) {
          G y{{0, 0, 0, 0}, 0, 0}; for (int j_ = 1; j_ < k; ++j_) y.k[j_ - 1] = G_[x].k[j_];
          auto it = lower_bound(cnt[k - 1].begin(), cnt[k - 1].end(), y, lessk);
          const double pl = it != cnt[k - 1].end() && !memcmp(it->k, y.k, 16) ? low[it - cnt[k - 1].begin()] : 1e-6;
          if (seen * log((p + .3 * pl) / pl) < cut) continue;
        }
        kept += p; ids[k].push_back(G_[x].k[k - 1]); cs[k].push_back(cost(p)); ++h.n;
      }
      if (h.n) { h.bo = cost(max(1 - kept, 1e-3)); hd[k].push_back(h); }
      i = j;
    }
    low = move(pr);
  }
  w32(n); for (int k = 2; k <= N; ++k) { w32(hd[k].size()); w32(ids[k].size()); } w32(bl);
  o.write(blob, bl); o.write(uni.data(), uni.size());
  for (int k = 2; k <= N; ++k) {
    for (auto& h : hd[k]) { w32(h.a); w32(h.b); if (k > 3) w32(h.c); w32(h.pos); o.write((char*)&h.n, 2); o.write((char*)&h.bo, 2); }
    o.write((char*)ids[k].data(), ids[k].size() * 4); o.write((char*)cs[k].data(), cs[k].size() * 2);
    printf("%d語 見出し%zu 続き%zu ", k, hd[k].size(), ids[k].size());
  }
  printf("| %.1fMB\n", o.tellp() / 1e6);
}
