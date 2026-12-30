// 英語の測定: en_eval en.lm oov.txt 名前=値,... 文ファイル...
// 指のばらつきは計算で作った模擬（本物の指ではない）。乱数の種は固定。
#include <algorithm>
#include <chrono>
#include <cmath>
#include <fstream>
#include <iostream>
#include <random>
#include <sstream>
#include <thread>
#include "en_engine.h"
using namespace std;
static string low(string s) { for (char& c : s) c = tolower(c); return s; }
static string strip(string s) { s.erase(remove(s.begin(), s.end(), '\''), s.end()); return s; }
struct R { long n = 0, raw = 0, fixed = 0, broke = 0, repaired = 0, bad = 0, top3 = 0, slip = 0; };
struct Item { string before, word; };
int main(int c, char** v) {
  // エンジンは作業場所を使い回すので、同時に使えるのは1か所だけ。並行に測る数だけ用意する
  en::Engine es[4]; for (auto& e : es) {
    if (!e.Load(v[1])) return 1;
    { stringstream ss(v[3]); string kv; while (getline(ss, kv, ',')) { auto i = kv.find('='); if (i != string::npos) { auto r = e.Eval("set\t" + kv.substr(0, i) + "\t" + kv.substr(i + 1)); if (r != "{}") cerr << kv << r << endl; } } }
  }
  vector<Item> it; int sent = 0;
  for (int f = 4; f < c; ++f) { ifstream in(v[f]); for (string l; getline(in, l);) {
    ++sent; string s = l.substr(l.find('\t') + 1); size_t i = 0;
    while (i < s.size()) { while (i < s.size() && !isalpha(s[i])) ++i; size_t b = i; while (i < s.size() && (isalpha(s[i]) || (s[i] == '\'' && i + 1 < s.size() && isalpha(s[i + 1])))) ++i; if (i > b) it.push_back({s.substr(0, b), s.substr(b, i - b)}); }
  } }
  auto type = [&](const Item& x, float sig, float slip, unsigned seed, string* intended) {
    mt19937 g(seed); normal_distribution<float> n(0, 1); uniform_real_distribution<float> u(0, 1);
    string w = strip(x.word); string t;
    for (size_t i = 0; i < w.size(); ++i) { float r = u(g); if (w.size() > 3 && r < slip) continue; if (w.size() > 3 && r < 2 * slip && i + 1 < w.size()) { t += w[i + 1]; t += w[i]; ++i; continue; } if (r < 3 * slip) t += w[i]; t += w[i]; }
    *intended = t; auto p = en::Engine::Centers(t);
    for (size_t i = 0; i < p.size(); ++i) { p[i].x += n(g) * sig; p[i].y += n(g) * sig * 1.4f; char k = en::Engine::KeyAt(p[i].x, p[i].y); p[i].c = isupper(t[i]) ? toupper(k) : k; }
    return p; };
  auto par = [&](auto fn) { vector<thread> th; vector<R> rs(4); for (int k = 0; k < 4; ++k) th.emplace_back([&, k] { for (size_t i = k; i < it.size(); i += 4) fn(es[k], it[i], i, rs[k]); }); for (auto& t : th) t.join(); R s; for (auto& r : rs) { s.n += r.n; s.raw += r.raw; s.fixed += r.fixed; s.broke += r.broke; s.repaired += r.repaired; s.bad += r.bad; s.top3 += r.top3; } return s; };
  printf("文 %d 語 %zu\n", sent, it.size());
  struct M { const char* name; float sig, slip; };
  for (M m : {M{"完璧に打つ", 0, 0}, M{"ふつうの指", .24f, .003f}, M{"ばらつく指", .32f, .006f}}) {
    R s = par([&](en::Engine& e, const Item& x, size_t i, R& r) {
      if (x.word.find('\'') != string::npos) return;
      string in; auto p = type(x, m.sig, m.slip, 1000 + i, &in); auto q = e.Suggest(x.before, p, 3); string want = low(x.word), lit = low(q.literal), out = low(q.autocorrect.empty() ? q.literal : q.autocorrect);
      ++r.n; bool ok0 = lit == want, ok1 = out == want; r.raw += !ok0; r.fixed += !ok1; r.broke += ok0 && !ok1; r.repaired += !ok0 && ok1; r.bad += !ok0 && !ok1 && out != lit;
      bool t3 = ok1; for (auto& cd : q.cands) t3 |= low(cd.word) == want; r.top3 += t3; if (getenv("SHOW") && ok0 && !ok1) fprintf(stderr, "%s| %s → %s\n", x.before.substr(max(0, (int)x.before.size() - 25)).c_str(), q.literal.c_str(), q.autocorrect.c_str()); });
    printf("%-14s 語%ld 誤り 直す前%.2f%% → 後%.2f%% | 正しい語を壊した%.2f%% | 間違いの%.0f%%を直せた・別の語にした%.0f%% | 候補3つまでに正解%.1f%%\n", m.name, s.n, 100. * s.raw / s.n, 100. * s.fixed / s.n, 100. * s.broke / max(1L, s.n - s.raw), 100. * s.repaired / max(1L, s.raw), 100. * s.bad / max(1L, s.raw), 100. * s.top3 / s.n);
  }
  R a = par([&](en::Engine& e, const Item& x, size_t, R& r) { if (x.word.find('\'') == string::npos) return; auto q = e.Suggest(x.before, en::Engine::Centers(strip(x.word)), 3); ++r.n; r.fixed += low(q.autocorrect) == low(x.word); if (getenv("SHOW") && low(q.autocorrect) != low(x.word)) fprintf(stderr, "'  %s| %s → %s (%s)\n", x.before.substr(max(0, (int)x.before.size() - 25)).c_str(), x.word.c_str(), q.autocorrect.c_str(), q.cands[0].word.c_str()); for (auto& cd : q.cands) if (low(cd.word) == low(x.word)) { ++r.top3; break; } });
  printf("' を省いた語 %ld: 自動で補えた%.0f%% 候補にある%.0f%%\n", a.n, 100. * a.fixed / max(1L, a.n), 100. * a.top3 / max(1L, a.n));
  R h = par([&](en::Engine& e, const Item& x, size_t, R& r) { string w = strip(x.word); if (w.size() < 4) return; auto q = e.Suggest(x.before, en::Engine::Centers(w.substr(0, (w.size() + 1) / 2)), 3); ++r.n; for (auto& cd : q.cands) if (low(cd.word) == low(x.word)) { ++r.top3; break; } });
  printf("補完: 4字以上の%ld語を半分打って3つまでに正解%.1f%%\n", h.n, 100. * h.top3 / h.n);
  R nx = par([&](en::Engine& e, const Item& x, size_t, R& r) { ++r.n; for (auto& cd : e.Next(x.before, 3)) if (low(cd.word) == low(x.word)) { ++r.top3; break; } });
  printf("次の語: 3つまでに正解%.1f%%\n", 100. * nx.top3 / nx.n);
  en::Engine& e = es[0]; ifstream o(v[2]); int n = 0, ch = 0; string bad; for (string l; getline(o, l);) { if (l.empty()) continue; for (string w : {l, low(l)}) { auto q = e.Suggest("I talked about ", en::Engine::Centers(w), 3); ++n; if (!q.autocorrect.empty() && low(q.autocorrect) != low(w)) { ++ch; bad += w + "→" + q.autocorrect + " "; } } }
  printf("辞書にない語など %d通り: 勝手に変えた%d %s\n", n, ch, bad.substr(0, 700).c_str());
  vector<double> ts; for (size_t i = 0; i < it.size() && i < 400; ++i) { string w = strip(it[i].word); for (size_t k = 1; k <= w.size(); ++k) { auto t0 = chrono::steady_clock::now(); e.Suggest(it[i].before, en::Engine::Centers(w.substr(0, k)), 5); ts.push_back(chrono::duration<double, milli>(chrono::steady_clock::now() - t0).count()); } }
  sort(ts.begin(), ts.end()); printf("1字ごとの時間 中央%.1fms 95%%%.1fms 最大%.1fms\n", ts[ts.size() / 2], ts[ts.size() * 95 / 100], ts.back());
}
