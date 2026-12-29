// ブラウザ用の入口。HTML から kbd_init → kbd_eval を呼ぶ。
#include <emscripten.h>
#include <string>
#include "kbd/kbd_bridge.h"
static kbd::Bridge* g;
static std::string out;
extern "C" {
EMSCRIPTEN_KEEPALIVE void kbd_init() { g = new kbd::Bridge("/mozc.data", "/profile"); }
EMSCRIPTEN_KEEPALIVE const char* kbd_eval(const char* s) { out = g->Eval(s); return out.c_str(); }
}
