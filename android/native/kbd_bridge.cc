#include "kbd/kbd_bridge.h"

#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <map>
#include <memory>
#include <set>
#include <utility>
#include <vector>

#include "base/system_util.h"
#include "base/util.h"
#include "converter/converter_interface.h"
#include "converter/word_lm.h"
#include "data_manager/data_manager.h"
#include "dictionary/user_dictionary_util.h"
#include "engine/engine.h"
#include "engine/modules.h"
#include "kbd/kana_fix.h"
#include "kbd/rank.h"
#include "prediction/zero_query_dict.h"
#include "prediction/result_filter.h"
#include "protocol/candidate_window.pb.h"
#include "protocol/commands.pb.h"
#include "protocol/config.pb.h"
#include "protocol/user_dictionary_storage.pb.h"
#include "session/session_handler.h"

namespace kbd {
namespace {
using mozc::commands::Command;
using mozc::commands::Input;
using mozc::commands::KeyEvent;
using mozc::commands::Output;
using mozc::commands::Request;
using mozc::commands::SessionCommand;

std::vector<std::string> SplitTab(const std::string& s) {
  std::vector<std::string> out(1);
  for (char c : s) {
    if (c == '\t') out.emplace_back();
    else out.back().push_back(c);
  }
  return out;
}

std::string Q(const std::string& s) {
  std::string r = "\"";
  for (unsigned char c : s) {
    if (c == '"' || c == '\\') { r += '\\'; r += c; }
    else if (c < 0x20) { char b[8]; snprintf(b, sizeof b, "\\u%04x", c); r += b; }
    else r += c;
  }
  return r + "\"";
}

// 半角の ? を含む候補（全角のものが別に出る）。! は Yahoo! のように英字の後なら残す
bool HalfMark(const std::string& s) {
  for (size_t i = 0; i < s.size(); ++i) {
    if (s[i] == '?') return true;
    if (s[i] == '!' && !(i && isalnum(static_cast<unsigned char>(s[i - 1])))) return true;
  }
  return false;
}

// 文の終わりの半角の ? ! を全角に（どこで合う? → どこで合う？）。Yahoo! のような英字の後は変えない
std::string Wide(std::string s) {
  size_t n = s.size(); while (n && (s[n - 1] == '?' || s[n - 1] == '!')) --n;
  if (n == s.size() || !n || static_cast<unsigned char>(s[n - 1]) < 0x80) return s;
  std::string end; for (size_t i = n; i < s.size(); ++i) end += s[i] == '?' ? "？" : "！";
  return s.substr(0, n) + end;
}

bool Closed(const std::string& s) {
  for (const char* x : {"ます", "ました", "です", "でした", "ません", "ください", "下さい"}) if (s.ends_with(x)) return true;
  return false;
}
// 「〜ますが」「〜ですね」の後は話が変わるので、つながない
bool Paused(const std::string& s) {
  for (const char* x : {"が", "と", "ね", "よ", "ので", "から", "けど", "のでご了承"}) if (s.ends_with(x) && Closed(s.substr(0, s.size() - std::string(x).size()))) return true;
  return false;
}
// 言い回しとして、きりのよいところで終わっているか
bool Whole(const std::string& s) {
  for (const char* x : {"何か", "わかりますか", "このへん", "ご了承", "申し訳", "貴重", "何卒", "案件", "場合", "以上", "一方", "予め", "結果", "必要", "可能", "場所", "地域", "部分", "方法"}) if (s.ends_with(x)) return false;
  for (const char* x : {"ます", "ました", "です", "でした", "ません", "ましょう", "ますか", "ですか", "かな", "かなぁ", "ですね", "ますね", "ますよ", "ですよ", "ないよ", "たよ", "ください", "下さい", "ない", "たい", "る", "た", "だ", "なさい"}) if (s.ends_with(x)) return true;
  const size_t n = s.size();
  return n >= 3 && static_cast<unsigned char>(s[n - 3]) >= 0xE4 && static_cast<unsigned char>(s[n - 3]) <= 0xE9;  // 漢字で終わる
}

std::vector<std::string> Chars(const std::string& s) {
  std::vector<std::string> v;
  for (size_t i = 0; i < s.size();) {
    unsigned char c = s[i];
    size_t n = c < 0x80 ? 1 : c < 0xE0 ? 2 : c < 0xF0 ? 3 : 4;
    v.push_back(s.substr(i, n));
    i += n;
  }
  return v;
}
}  // namespace

struct Bridge::Impl {
  std::unique_ptr<mozc::SessionHandler> handler;
  std::shared_ptr<const mozc::ConverterInterface> converter;
  KanaFix* fix = nullptr;  // 持ち主は handler の中の Modules
  const mozc::ZeroQueryDict* next = nullptr;  // 確定後の「次の語」の表。持ち主は同じ
  uint64_t id = 0;
  bool context_set = false;  // preceding_text を渡すか
  std::string context;
  int limit = 40;
  Ranker rank;        // 文脈での並べ替え
  bool ranking = false;
  Output last;

  Output Run(Input input) {
    Command cmd;
    if (id) input.set_id(id);
    *cmd.mutable_input() = std::move(input);
    handler->EvalCommand(&cmd);
    return cmd.output();
  }
  void FillContext(Input* in) {
    if (context_set) in->mutable_context()->set_preceding_text(context);
  }
  Output Key(const std::string& kana, bool suggest) {
    Input in;
    in.set_type(Input::SEND_KEY);
    in.mutable_key()->set_key_string(kana);
    in.mutable_key()->set_mode(mozc::commands::HIRAGANA);
    in.set_request_suggestion(suggest);
    FillContext(&in);
    return Run(in);
  }
  Output Special(KeyEvent::SpecialKey k, bool shift = false) {
    Input in;
    in.set_type(Input::SEND_KEY);
    in.mutable_key()->set_special_key(k);
    if (shift) in.mutable_key()->add_modifier_keys(KeyEvent::SHIFT);
    FillContext(&in);
    return Run(in);
  }
  Output Cmd(SessionCommand::CommandType t, int cand = -1,
             const std::string& text = "") {
    Input in;
    in.set_type(Input::SEND_COMMAND);
    in.mutable_command()->set_type(t);
    if (cand >= 0) in.mutable_command()->set_id(cand);
    if (!text.empty()) in.mutable_command()->set_text(text);
    FillContext(&in);
    return Run(in);
  }
  // 文の末尾 min..12 字に合う、いちばん長い語句の続き。used には合った字数が入る
  std::vector<std::string> Follow(const std::vector<std::string>& t, int min, int* used) {
    for (int n = std::min<int>(12, t.size()); n >= min; --n) {
      std::string key;
      for (size_t i = t.size() - n; i < t.size(); ++i) key += t[i];
      std::vector<std::string> v;
      for (const auto& e : next->equal_range(key)) {
        std::string w(next->value(e)); w = w.substr(0, w.find('|'));
        if (w.empty() || w == "、" || w == "。" || static_cast<unsigned char>(w[0]) >= 0xF0 || static_cast<unsigned char>(w[0]) == 0xE2 || static_cast<unsigned char>(w[0]) < 0x80) continue;  // 絵文字・記号は除く
        if (std::find(v.begin(), v.end(), w) == v.end()) v.push_back(w);
      }
      if (!v.empty()) { *used = n; return v; }
    }
    *used = 0;
    return {};
  }
  // 続きの、そのまた続きまでつないだ言い回し。助詞などで途切れたものは出さない
  std::vector<std::string> Ahead(const std::string& before, int depth) {
    struct B { std::string s, first; double score; };
    std::vector<B> beam = {{"", "", 0}};
    std::map<std::string, B> out;
    for (int d = 0; d < depth; ++d) {
      std::vector<B> nb;
      for (const auto& b : beam) {
        int n = 0; const auto all = Chars(before + b.s);
        const auto c = Follow(all, 2, &n);
        if (d && (n < 3 || Paused(b.s))) continue;
        for (size_t r = 0; r < c.size() && r < 5; ++r) {
          if (d && Closed(b.s) && !(c[r].size() <= 6 && static_cast<unsigned char>(c[r][0]) == 0xE3)) continue;  // 「〜ます」の後は「ね」「か」などだけ
          B x{b.s + c[r], d ? b.first : c[r], b.score - std::log(r + 1.5) + (d ? -.3 + .15 * std::min(n, 8) : 0)};
          nb.push_back(x);
          const auto cs = Chars(x.s);
          if (!d || cs.size() < 4) continue;
          if (!Whole(x.s)) continue;
          auto it = out.find(x.s);
          if (it == out.end() || it->second.score < x.score) out[x.s] = x;
        }
      }
      std::stable_sort(nb.begin(), nb.end(), [](const B& a, const B& b) { return a.score > b.score; });
      if (nb.size() > 12) nb.resize(12);
      beam = std::move(nb);
    }
    std::vector<B> v;
    for (auto& [k, b] : out) v.push_back(b);
    std::stable_sort(v.begin(), v.end(), [](const B& a, const B& b) { return a.score > b.score; });
    std::map<std::string, int> per; std::vector<std::string> r;
    for (const auto& b : v) if (per[b.first]++ < 2 && r.size() < 8) r.push_back(b.s);
    return r;
  }
  void NewSession() {
    if (id) {
      Input del;
      del.set_type(Input::DELETE_SESSION);
      Run(del);
      id = 0;
    }
    Input in;
    in.set_type(Input::CREATE_SESSION);
    in.mutable_capability()->set_text_deletion(mozc::commands::Capability::DELETE_PRECEDING_TEXT);  // 確定の取り消しに要る
    id = Run(in).id();
    // 携帯端末向けの設定。Zinna-IME / Mozc の FillMobileRequest と同じ値。
    Input req;
    req.set_type(Input::SET_REQUEST);
    Request* r = req.mutable_request();
    r->set_zero_query_suggestion(true);
    r->set_mixed_conversion(true);
    r->set_update_input_mode_from_surrounding_text(false);
    r->set_special_romanji_table(Request::TOGGLE_FLICK_TO_HIRAGANA);
    r->set_kana_modifier_insensitive_conversion(true);
    r->set_auto_partial_suggestion(true);
    r->set_candidate_page_size(limit);
    r->set_emoji_rewriter_capability(Request::ALL);  // 打っている途中の候補にも絵文字を出す
    for (auto g : {Request::EMOJI_12_1, Request::EMOJI_13_0, Request::EMOJI_13_1, Request::EMOJI_14_0, Request::EMOJI_15_0, Request::EMOJI_15_1})
      r->add_additional_renderable_character_groups(g);
    Run(req);
    context_set = false;
    context.clear(); mozc::wlm::g.SetContext("");
    last.Clear();
  }
  void SetConfig(bool incognito = false) {
    Input g;
    g.set_type(Input::GET_CONFIG);
    auto config = Run(g).config();
    config.set_use_kana_modifier_insensitive_conversion(true);
    config.set_use_typing_correction(true);
    config.set_incognito_mode(incognito);
    config.clear_character_form_rules();  // 英字と数字は半角を先に出す
    for (const char* g : {"?!", "(){}[]", ":;", "~"}) {  // 記号は全角
      auto* r = config.add_character_form_rules();
      r->set_group(g);
      r->set_preedit_character_form(mozc::config::Config::FULL_WIDTH);
      r->set_conversion_character_form(mozc::config::Config::FULL_WIDTH);
    }
    for (const char* g : {"A", "0"}) {
      auto* r = config.add_character_form_rules();
      r->set_group(g);
      r->set_preedit_character_form(mozc::config::Config::FULL_WIDTH);
      r->set_conversion_character_form(mozc::config::Config::HALF_WIDTH);
    }
    Input s;
    s.set_type(Input::SET_CONFIG);
    *s.mutable_config() = config;
    Run(s);
  }
  void ClearLearning() {
    Input a;
    a.set_type(Input::CLEAR_USER_HISTORY);
    Run(a);
    Input b;
    b.set_type(Input::CLEAR_USER_PREDICTION);
    Run(b);
  }
  // 未確定の入力があるときだけ取り消す。確定直後に REVERT を送ると、Mozc は
  // 直前の確定の学習と履歴まで取り消すため。
  void CancelIfComposing() {
    if (last.preedit().segment_size()) Cmd(SessionCommand::REVERT);
    last.Clear();
  }

  // 予測変換の強さ 1〜10
  void Level(int n) {
    //                        重さの倍率 直す差 隣   向き  抜け・入替 ゛゜小
    static const float kFix[4][6] = {{.8f, 4, 4, 5, 7, 3.5f}, {.8f, 2, 4, 5, 7, 3.5f}, {.8f, 1, 4, 5, 7, 3.5f}, {.8f, 1, 3.5f, 4.5f, 5.5f, 3}};
    const float* k = kFix[n <= 3 ? 0 : n <= 5 ? 1 : n == 6 ? 2 : 3];
    auto& p = fix->p; p.scale = k[0]; p.gate = k[1]; p.side = k[2]; p.flick = k[3]; p.miss = p.swap = k[4]; p.drop = p.miss + 1; p.mod = k[5]; fix->Tune();
    fix->off = n <= 2; ranking = n >= 9; mozc::prediction::filter::g_predictive_max = n >= 10 ? 16 : 8;
    mozc::prediction::filter::g_correction_top = n >= 7 ? 4.5f : 2.5f;  // 広く直すぶん、1番目に出すのは確かなときだけにする
  }
  // 候補を出す順番。打ち間違いの直し案と、本人が前に選んだものは、元の位置から動かさない
  std::vector<int> Places(const Output& o) const {
    std::vector<int> at; const auto& v = o.all_candidate_words();
    for (int i = 0; i < v.candidates_size(); ++i) at.push_back(i);
    if (!ranking || !rank.ready() || at.size() < 2) return at;
    std::string typed; for (const auto& g : o.preedit().segment()) typed += g.key();
    std::vector<int> free; std::vector<std::string> w;
    for (int i = 0; i < v.candidates_size() && i < 60; ++i) {
      bool keep = false;
      for (const int a : v.candidates(i).attributes()) keep |= a == mozc::commands::TYPING_CORRECTION || a == mozc::commands::USER_HISTORY || a == mozc::commands::USER_DICTIONARY;
      if (!keep) { free.push_back(i); w.push_back(v.candidates(i).value()); }
    }
    const auto r = rank.Order(context, typed, w);
    for (size_t i = 0; i < free.size(); ++i) at[free[i]] = free[r[i]];
    return at;
  }

  // 打った読みを、そのまま漢字などにしただけの候補か（続きの予測・打ち間違いの直し・絵文字や記号ではない）
  static bool Plain(const mozc::commands::CandidateWord& c, const std::string& typed) {
    if (c.has_key() && c.key() != typed) return false;
    for (const int a : c.attributes()) if (a == mozc::commands::TYPING_CORRECTION) return false;
    if (HalfMark(Wide(c.value()))) return false;
    const unsigned char x = c.value().empty() ? 0xFF : c.value()[0];
    return x < 0xE2 || (x >= 0xE3 && x < 0xEF) || (x == 0xEF && typed == c.value());
  }

  static bool Latin(const std::string& s) {
    if (s.size() < 2) return false;
    for (const unsigned char c : s) if (!(c >= 'A' && c <= 'Z') && !(c >= 'a' && c <= 'z')) return false;
    return true;
  }

  std::string Json(const Output& o, bool order = false) {
    std::string s = "{\"preedit\":[";
    for (int i = 0; i < o.preedit().segment_size(); ++i) {
      const auto& g = o.preedit().segment(i);
      if (i) s += ",";
      s += "[" + Q(g.key()) + "," + Q(g.value()) + "," +
           (g.annotation() == mozc::commands::Preedit::Segment::HIGHLIGHT ? "1" : "0") + "]";
    }
    s += "],\"cands\":[";
    int n = 0;
    std::vector<int> at, plain, fixes; std::string typed;
    if (order) {
      at = Places(o);
      for (const auto& g : o.preedit().segment()) typed += g.key();
      const auto cand = [&](int i) -> const auto& { return o.all_candidate_words().candidates(i); };
      const auto kana = [&](int i) { for (const auto& x : Chars(cand(i).value())) if (x < "ぁ" || x > "ー") return false; return true; };
      const auto wrong = [&](int i) { for (const int a : cand(i).attributes()) if (a == mozc::commands::TYPING_CORRECTION) return true; return false; };
      // Mozc 自身が、打ったままのかな（ちゃうねん・どゆこと）か英字（PDF）をいちばん自然と見たら、
      // 無理に漢字やかたかなへ置き換えず、そのまま1番目にする
      const bool keep = !at.empty() && (cand(0).value() == typed ? Plain(cand(0), typed) : Latin(cand(0).value()));
      if (keep) {
        const auto first = std::find(at.begin(), at.end(), 0);
        std::rotate(at.begin(), first, first + 1);
      } else {
      // それ以外では、打ったままのかなは前に出さない（8番目へ）
      if (const auto raw = std::find_if(at.begin(), at.end(), [&](int i) { return cand(i).value() == typed; }); raw != at.end() && raw - at.begin() < 7) std::rotate(raw, raw + 1, at.begin() + std::min<size_t>(8, at.size()));
      // 1番目は、打った分だけを漢字などにしたもの。予測や直しは2番目から。
      // かたかなは、もとの順でも1番目のとき（ラーメン）だけ。漢字にならない途中の読み（ありが）は、いちばんの予測を出す
      // 上位3つに入らない変換（ほんと→本と、おはよ→尾羽よ）は、無理に当てた漢字なので上げない
      auto it = std::find_if(at.begin(), at.begin() + std::min<size_t>(3, at.size()), [&](int i) { return cand(i).value() != typed && Plain(cand(i), typed) && (!kana(i) || i == at[0]); });
      if (it == at.begin() + std::min<size_t>(3, at.size())) it = std::find_if(at.begin(), at.end(), [&](int i) { return !wrong(i) && cand(i).value() != typed; });
      if (it != at.end()) std::rotate(at.begin(), it, it + 1);
      }
    }
    std::set<std::string> shown;
    for (int i = 0; i < o.all_candidate_words().candidates_size(); ++i) {
      const auto& c = o.all_candidate_words().candidates(order ? at[i] : i);
      if (n >= limit) break;
      const std::string v = Wide(c.value());
      if (HalfMark(v) || (v != c.value() && !shown.insert(v).second)) continue;
      shown.insert(v);
      if (order) {
        if (c.value() != typed && Plain(c, typed)) plain.push_back(n);
        for (const int a : c.attributes()) if (a == mozc::commands::TYPING_CORRECTION) { fixes.push_back(n); break; }
      }
      if (n++) s += ",";
      s += Q(v);
    }
    s += "]";
    for (const auto& [k, v] : {std::pair{"plain", &plain}, std::pair{"fixes", &fixes}}) if (!v->empty()) {
      s += std::string(",\"") + k + "\":[";
      for (size_t i = 0; i < v->size(); ++i) s += (i ? "," : "") + std::to_string((*v)[i]);
      s += "]";
    }
    // 1番目が打ち間違いの直し案なら、その読み
    if (o.all_candidate_words().candidates_size()) {
      const auto& c = o.all_candidate_words().candidates(order ? at[0] : 0);
      bool fixed = false;
      for (const int a : c.attributes()) fixed |= a == mozc::commands::TYPING_CORRECTION;
      if (fixed) {  // 続きまで予測したものは除く
        std::string typed; float id = 0;
        for (const auto& g : o.preedit().segment()) typed += g.key();
        fixed = false;
        for (const auto& h : fix->Best(typed, &id)) fixed |= h.s == c.key();
      }
      if (fixed) s += ",\"fixed\":" + Q(c.key());
    }
    if (o.has_result()) s += ",\"result\":" + Q(Wide(o.result().value()));
    return s + "}";
  }
};

Bridge::Bridge(const std::string& data_file, const std::string& profile_dir)
    : impl_(std::make_unique<Impl>()) {
  mozc::SystemUtil::SetUserProfileDirectory(profile_dir);
  auto dm = mozc::DataManager::CreateFromFile(data_file);
  if (!dm.ok()) {
    fprintf(stderr, "cannot load %s\n", data_file.c_str());
    abort();
  }
  auto fix = std::make_unique<KanaFix>();
  impl_->fix = fix.get();
  auto modules = mozc::engine::ModulesPresetBuilder().PresetSupplementalModel(std::move(fix)).Build(*std::move(dm));
  if (!modules.ok()) abort();
  impl_->next = &(*modules)->GetZeroQueryDict();
  auto engine = mozc::Engine::CreateEngine(*std::move(modules));
  if (!engine.ok()) abort();
  impl_->converter = (*engine)->GetConverter();
  impl_->handler =
      std::make_unique<mozc::SessionHandler>(*std::move(engine));
  impl_->SetConfig();
  impl_->NewSession();
}
Bridge::~Bridge() = default;

std::string Bridge::Eval(const std::string& line) {
  Impl& m = *impl_;
  const auto f = SplitTab(line);
  const std::string arg = f.size() > 1 ? f[1] : "";
  if (f[0] == "clear") {  // 学習を全消去し、新しい入力欄にする
    m.ClearLearning();
    m.NewSession();
    return "{}";
  }
  if (f[0] == "words") {  // 登録した単語を入れ替える: よみ, 言葉, よみ, 言葉, …
    mozc::user_dictionary::UserDictionaryStorage st;
    auto* d = st.add_dictionaries(); d->set_id(1); d->set_name("kbd");
    for (size_t i = 1; i + 1 < f.size(); i += 2) { auto* e = d->add_entries(); e->set_key(f[i]); e->set_value(f[i + 1]); e->set_pos(mozc::user_dictionary::UserDictionary::NOUN); }
    { std::ofstream o(mozc::user_dictionary::GetUserDictionaryFileName(), std::ios::binary | std::ios::trunc); st.SerializeToOstream(&o); }
    m.CancelIfComposing();
    Input in; in.set_type(Input::RELOAD_AND_WAIT); m.Run(in);
    return "{}";
  }
  if (f[0] == "new") {  // 新しい入力欄（学習は残す）
    m.NewSession();
    return "{}";
  }
  if (f[0] == "context") {  // カーソルの前の文章
    m.context_set = true;
    m.context = arg; mozc::wlm::g.SetContext(arg);
    return "{}";
  }
  if (f[0] == "fixdata") {  // かなの打ち間違いを直すための表を読む
    return m.fix->LoadTable(arg) ? "{}" : "{\"error\":\"load\"}";
  }
  if (f[0] == "worddata" || f[0] == "stemdata") {  // 隣の言葉とのつながりの表、離れた漢字どうしの相性の表。写さずに直接参照する
    const int fd = open(arg.c_str(), O_RDONLY); struct stat st; if (fd < 0) return "{\"error\":\"load\"}";
    void* p = fstat(fd, &st) ? MAP_FAILED : mmap(nullptr, st.st_size, PROT_READ, MAP_PRIVATE, fd, 0); close(fd);
    auto& t = f[0] == "worddata" ? mozc::wlm::g.table : mozc::wlm::g.stem;
    const bool ok = p != MAP_FAILED && t.Attach(static_cast<const char*>(p), st.st_size); mozc::wlm::Reset(); mozc::wlm::g.SetContext(m.context);
    return ok ? "{}" : "{\"error\":\"load\"}";
  }
  if (f[0] == "level") {  // 予測変換の強さ
    m.Level(atoi(arg.c_str()));
    return "{}";
  }
  if (f[0] == "fix") {  // 打ち間違いの直し案を出すか
    m.fix->on = arg == "1";
    m.fix->roman = false;
    return "{}";
  }
  if (f[0] == "roman") {  // ローマ字入力の直し案: かな,重さ をタブ区切りで
    std::vector<std::pair<std::string, float>> v;
    for (size_t i = 1; i + 1 < f.size(); i += 2) v.emplace_back(f[i], atof(f[i + 1].c_str()));
    m.fix->SetRoman(std::move(v));
    m.fix->on = m.fix->roman = true;
    return "{}";
  }
  if (f[0] == "fixp") {  // 調整用
    auto& p = m.fix->p;
    if (f.size() > 6) { p.scale = atof(f[1].c_str()); p.gate = atof(f[2].c_str()); p.side = atof(f[3].c_str()); p.flick = atof(f[4].c_str()); p.miss = p.swap = atof(f[5].c_str()); p.drop = p.miss + 1; p.mod = atof(f[6].c_str()); m.fix->Tune(); }
    return "{}";
  }
  if (f[0] == "fixtest") {  // 直し案だけを見る
    float id = 0; std::string s = "[";
    for (const auto& h : m.fix->Fix(arg, &id)) { char b[64]; snprintf(b, sizeof b, ",%.1f,%.1f,%.1f],", h.lm, h.ch, id); s += "[" + Q(h.s) + b; }
    if (s.size() > 1) s.pop_back();
    return s + "]";
  }
  if (f[0] == "ahead") {  // 先読み: 前の文章, つなぐ数 → {"next":[次の語],"long":[言い回し]}
    auto list = [](const std::vector<std::string>& v) { std::string s = "["; for (const auto& x : v) { if (s.size() > 1) s += ","; s += Q(x); } return s + "]"; };
    int n = 0; const int depth = f.size() > 2 ? atoi(f[2].c_str()) : 2;
    return "{\"next\":" + list(m.Follow(Chars(arg), 2, &n)) + ",\"long\":" + list(depth > 1 ? m.Ahead(arg, depth) : std::vector<std::string>()) + "}";
  }
  if (f[0] == "nocontext") {
    m.context_set = false;
    return "{}";
  }
  if (f[0] == "limit") {
    m.limit = atoi(arg.c_str());
    return "{}";
  }
  if (f[0] == "type") {  // かなを1字ずつ打つ
    m.CancelIfComposing();
    const auto cs = Chars(arg);
    for (size_t i = 0; i < cs.size(); ++i)
      m.last = m.Key(cs[i], i + 1 == cs.size());
    return m.Json(m.last, true);
  }
  if (f[0] == "steps") {  // 1字打つごとの候補を全部返す
    m.CancelIfComposing();
    std::string s = "[";
    for (const auto& c : Chars(arg)) {
      m.last = m.Key(c, true);
      if (s.size() > 1) s += ",";
      s += m.Json(m.last, true);
    }
    return s + "]";
  }
  if (f[0] == "space") {  // 変換キー
    m.last = m.Special(KeyEvent::SPACE);
    return m.Json(m.last);
  }
  if (f[0] == "key") {  // 変換中の文節の移動と伸び縮み
    const bool shift = arg == "shrink" || arg == "expand";
    const bool left = arg == "left" || arg == "shrink";
    m.last = m.Special(left ? KeyEvent::LEFT : KeyEvent::RIGHT, shift);
    return m.Json(m.last);
  }
  if (f[0] == "private") {  // 1 の間は学習しない
    m.SetConfig(arg == "1");
    m.NewSession();
    return "{}";
  }
  if (f[0] == "sync") {  // 学習した内容を端末に書き出す
    Input in;
    in.set_type(Input::SYNC_DATA);
    m.Run(in);
    return "{}";
  }
  if (f[0] == "pick") {  // 候補欄から表記を選んで確定する（学習される）
    for (const auto& c : m.last.all_candidate_words().candidates()) {
      if (c.value() == arg || Wide(c.value()) == arg) {
        m.last = m.Cmd(SessionCommand::SUBMIT_CANDIDATE, c.id());
        return m.Json(m.last);
      }
    }
    return "{\"error\":\"notfound\"}";
  }
  if (f[0] == "forget") {  // 候補に出ているその言葉の学習を消す。この後は打ち直すこと
    bool hit = false;
    for (const auto& c : m.last.all_candidate_words().candidates()) {
      if (c.value() != arg && Wide(c.value()) != arg) continue;
      hit = m.Cmd(SessionCommand::DELETE_CANDIDATE_FROM_HISTORY, c.id()).consumed();   // 消すものが無ければ false（mozc.patch）
      break;
    }
    // ほかの読み・ほかの文脈で覚えた分も、その言葉を含む文のつながりごと消す
    for (const std::string& w : std::set<std::string>{arg, Wide(arg)}) hit |= m.converter->ForgetWord(w);
    return hit ? "{}" : "{\"error\":\"notfound\"}";
  }
  if (f[0] == "submit") {
    m.last = m.Cmd(SessionCommand::SUBMIT);
    return m.Json(m.last);
  }
  if (f[0] == "undo") {  // 直前の確定の学習を取り消す。画面の文字は呼び出し側で戻す
    m.last = m.Cmd(SessionCommand::UNDO);
    return m.Json(m.last);
  }
  if (f[0] == "cancel") {
    m.CancelIfComposing();
    return "{}";
  }
  if (f[0] == "reverse") {  // Mozc の再変換機能で、確定済みの文を読みに戻す
    m.last = m.Cmd(SessionCommand::CONVERT_REVERSE, -1, arg);
    return m.Json(m.last);
  }
  return "{\"error\":\"unknown\"}";
}

}  // namespace kbd
