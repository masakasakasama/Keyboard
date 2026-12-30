// 英語の予測の測定: en_pred en.lm 文ファイル 開始 間隔 上限 名前=値,...
// 文ファイルは「種類 TAB 文」。開始・間隔で文を選ぶ（調整用と最終評価用を分ける）。打ち間違いは入れない。
// 次の語: 打つ前に、候補の k 番目までに目当ての語があるか。補完: 何字打ったら k 番目までに出るか（語の長さに対する割合）。
#include <algorithm>
#include <chrono>
#include <cstdio>
#include <fstream>
#include <sstream>
#include <string>
#include <thread>
#include <vector>
#include "en_engine.h"
using namespace std;
static string low(string s) { for (char& c : s) c = tolower(c); return s; }
struct Item { string before, word; };
int main(int c, char** v) {
  if (c < 6) return 1;
  en::Engine es[4]; for (auto& e : es) {   // エンジンは作業場所を使い回すので、並行に測る数だけ用意する
    if (!e.Load(v[1])) return 1;
    if (c > 6) { stringstream ss(v[6]); string kv; while (getline(ss, kv, ',')) { auto i = kv.find('='); if (i != string::npos && e.Eval("set\t" + kv.substr(0, i) + "\t" + kv.substr(i + 1)) != "{}") fprintf(stderr, "?%s\n", kv.c_str()); } }
  }
  const long from = atol(v[3]), step = atol(v[4]), cap = atol(v[5]);
  vector<Item> it; long k = 0, n = 0; ifstream in(v[2]);
  for (string l; getline(in, l); ++k) {
    if (k < from || (k - from) % step || n >= cap) continue; ++n;
    string s = l.substr(l.find('\t') + 1); size_t i = 0;
    while (i < s.size()) { while (i < s.size() && !isalpha(s[i])) ++i; size_t b = i; while (i < s.size() && (isalpha(s[i]) || (s[i] == '\'' && i + 1 < s.size() && isalpha(s[i + 1])))) ++i; if (i > b) it.push_back({s.substr(0, b), s.substr(b, i - b)}); }
  }
  const int K[3] = {1, 3, 8};
  struct R { long words = 0, next[3] = {}, letters = 0, need[3] = {}, half[3] = {}, halfn = 0; };
  vector<R> rs(4); vector<thread> th;
  for (int t = 0; t < 4; ++t) th.emplace_back([&, t] { R& r = rs[t]; en::Engine& e = es[t];
    for (size_t i = t; i < it.size(); i += 4) {
      const auto& x = it[i]; const string w = low(x.word); ++r.words; r.letters += w.size();
      auto nx = e.Next(x.before, 8);
      for (int q = 0; q < 3; ++q) for (int j = 0; j < min<int>(K[q], nx.size()); ++j) if (low(nx[j].word) == w) { ++r.next[q]; break; }
      int got[3] = {(int)w.size(), (int)w.size(), (int)w.size()};
      for (size_t m = 1; m <= w.size(); ++m) {
        auto s = e.Suggest(x.before, en::Engine::Centers(x.word.substr(0, m)), 8);
        for (int q = 0; q < 3; ++q) { if (got[q] < (int)m) continue; for (int j = 0; j < min<int>(K[q], s.cands.size()); ++j) if (low(s.cands[j].word) == w) { got[q] = m; break; } }
        if (w.size() >= 4 && m == (w.size() + 1) / 2) { ++r.halfn; for (int q = 0; q < 3; ++q) for (int j = 0; j < min<int>(K[q], s.cands.size()); ++j) if (low(s.cands[j].word) == w) { ++r.half[q]; break; } }
        if (got[2] < (int)m) break;
      }
      // 打ち終えても出ないなら、語の長さぶん全部打つ
      for (int q = 0; q < 3; ++q) r.need[q] += got[q];
    } });
  for (auto& x : th) x.join();
  R s; for (auto& r : rs) { s.words += r.words; s.letters += r.letters; s.halfn += r.halfn; for (int q = 0; q < 3; ++q) { s.next[q] += r.next[q]; s.need[q] += r.need[q]; s.half[q] += r.half[q]; } }
  printf("文%ld 語%ld | 次の語 1:%.1f 3:%.1f 8:%.1f | 半分で 1:%.1f 3:%.1f 8:%.1f | 出るまでの字数 3:%.1f 8:%.1f%%\n", n, s.words,
    100. * s.next[0] / s.words, 100. * s.next[1] / s.words, 100. * s.next[2] / s.words,
    100. * s.half[0] / s.halfn, 100. * s.half[1] / s.halfn, 100. * s.half[2] / s.halfn,
    100. * s.need[1] / s.letters, 100. * s.need[2] / s.letters);
}
