// pack_main 元 出力 : 縮める（戻して同じになることを確かめてから書く）。 pack_main -d 元 出力 : 戻す
#include <cstdio>
#include <fstream>
#include <iterator>
#include "pack.h"
int main(int c, char** v) {
  if (c == 4) return !pack::UnpackFile(v[2], v[3]);
  std::ifstream f(v[1], std::ios::binary); const std::string s((std::istreambuf_iterator<char>(f)), {}); const std::string o = pack::Pack(s);
  if (o.empty()) { fprintf(stderr, "縮められない\n"); return 1; }
  std::ofstream(v[2], std::ios::binary) << o; printf("%zu -> %zu\n", s.size(), o.size());
}
