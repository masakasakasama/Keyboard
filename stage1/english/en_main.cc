#include <iostream>
#include "en_engine.h"
int main(int c, char** v) {
  en::Engine e;
  if (c < 2 || !e.Load(v[1])) { std::cerr << "usage: en_kbd en.lm\n"; return 1; }
  for (std::string l; std::getline(std::cin, l);) std::cout << e.Eval(l) << std::endl;
}
