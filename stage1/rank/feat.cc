// 標準入力: 前の文章 TAB 打った読み TAB 候補... → 候補ごとの手がかりを float で出す
#include <cstdio>
#include <iostream>
#include "kbd/rank.h"
int main(int, char** v) { kbd::Ranker r; if (!r.Load(v[1])) return 1; std::string l;
  while (std::getline(std::cin, l)) { std::vector<std::string> f(1); for (char c : l) if (c == '\t') f.emplace_back(); else f.back() += c;
    std::vector<std::string> c(f.begin() + 2, f.end()); for (auto& x : r.Features(f[0], f[1], c)) fwrite(x.data(), 4, x.size(), stdout); } }
